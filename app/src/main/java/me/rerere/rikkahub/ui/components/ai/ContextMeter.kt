package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.supportsQuota
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ToolDefinitionEstimate
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.lastContextTokens
import me.rerere.rikkahub.ui.components.ui.AutoAIIcon
import me.rerere.rikkahub.ui.theme.AppShapes
import me.rerere.rikkahub.utils.estimateTokens
import me.rerere.rikkahub.utils.formatNumber
import kotlin.math.roundToInt

/** Token categories used by the Taixu-style context card. */
data class ContextBreakdown(
    /** 用户设的系统提示词（助手级 / 会话级覆盖）；没设就是 0 */
    val systemPrompt: Int = 0,
    val toolDefinitions: Int = 0,
    /** 估算的工具数量，只用于 UI 说明，不参与 token 求和。 */
    val toolCount: Int = 0,
    /** 工具自带的 systemPrompt（root_shell / update_plan / goal / subagent…） */
    val toolPrompts: Int = 0,
    val rules: Int = 0,
    val skills: Int = 0,
    val mcp: Int = 0,
    /** 估算的 MCP 工具个数，只用于 UI 说明 */
    val mcpCount: Int = 0,
    /** 记忆提示（buildMemoryPrompt） */
    val memory: Int = 0,
    val subAgents: Int = 0,
    val summary: Int = 0,
    val conversation: Int = 0,
    /** 实际 usage 与估算之间的差额：消息格式开销、tokenizer 差异等未单项归因的部分。 */
    val other: Int = 0,
) {
    val total: Int
        get() = systemPrompt + toolDefinitions + toolPrompts + rules + skills + mcp +
            memory + subAgents + summary + conversation + other
}

data class ContextUsage(
    val used: Int,
    val total: Int,
    val threshold: Int,
    val breakdown: ContextBreakdown,
    val actualUsed: Int,
    val cached: Int,
    val input: Int,
    val output: Int,
    val reserved: Int,
) {
    val available: Int get() = (total - used - reserved).coerceAtLeast(0)
    val fractionUsed: Float get() = if (total <= 0) 0f else (used.toFloat() / total).coerceIn(0f, 1f)
    val fractionThreshold: Float get() =
        if (total <= 0) 0f else (threshold.toFloat() / total).coerceIn(0f, 1f)

    val usedPercent: Int get() = if (total <= 0) 0 else
        ((used * 100f / total).roundToInt()).coerceIn(0, 100)

    val thresholdPercent: Int get() = if (total <= 0) 0 else
        ((threshold * 100f / total).roundToInt()).coerceIn(0, 100)
}

fun buildContextUsage(
    conversation: Conversation,
    model: Model?,
    assistant: Assistant?,
    settings: Settings,
    autoCompressThreshold: Float,
    /** 真实工具表的估算（ChatService.estimateContextTools）；拿不到就退回下面的静态粗估 */
    toolEstimate: ToolDefinitionEstimate? = null,
): ContextUsage? {
    val total = model?.contextLength?.takeIf { it > 0 } ?: return null
    val lastAssistant = conversation.currentMessages
        .lastOrNull { it.role == me.rerere.ai.core.MessageRole.ASSISTANT }
    // 压缩检查点之后还没发过新请求时，最后那条助手消息的 usage 是压缩前的旧值
    // （[Conversation.lastContextTokens] 同样把这种情况当过期返回 null），别拿它当「已用」
    val lastUsage = if (conversation.lastContextTokens() != null) lastAssistant?.lastRequestUsage() else null
    val actualUsed = lastUsage?.let { it.promptTokens + it.completionTokens } ?: 0
    val cached = lastUsage?.let { it.cachedTokens.coerceIn(0, it.promptTokens) } ?: 0
    val input = (lastUsage?.promptTokens?.minus(cached) ?: 0).coerceAtLeast(0)
    val output = lastUsage?.completionTokens?.coerceAtLeast(0) ?: 0

    val pureMode = assistant?.pureMode == true
    val systemText = buildString {
        append(assistant?.systemPrompt.orEmpty())
        append(conversation.customSystemPrompt.orEmpty())
    }
    // 系统提示词只算用户设的那段（助手级 / 会话级覆盖）；工具提示词、记忆、规则各自单列
    var systemTokens = estimateTokens(systemText)
    var toolPromptTokens = 0
    var memoryTokens = 0

    // 世界书 + 模式注入的粗估（只在拿不到真实估算时用；真实值见 toolEstimate.rulesTokens）
    var rulesTokens = estimateTokens(buildString {
        assistant?.presetMessages?.forEach { message ->
            message.parts.filterIsInstance<UIMessagePart.Text>().forEach { append(it.text) }
        }
        settings.modeInjections
            .filter { it.enabled && assistant?.modeInjectionIds?.contains(it.id) == true }
            .forEach { append(it.content) }
        settings.lorebooks
            .filter { it.enabled && assistant?.lorebookIds?.contains(it.id) == true }
            .flatMap { it.entries }
            .filter { it.enabled }
            .forEach { append(it.content) }
    })

    // 工具定义不能只按“4 个内置 + 本地开关数量 × 120”估算：
    // plan/goal、记忆、搜索、工作区、技能和 MCP 都是实际会进入请求的工具。
    // 这里按工具数量和粗略 schema 体积估算，工作区工具的描述/schema 更长，单独给更高权重。
    var toolCount = 0
    var toolDefinitionTokens = 0
    fun addToolDefinitions(count: Int, tokensEach: Int) {
        if (count <= 0) return
        toolCount += count
        toolDefinitionTokens += count * tokensEach
    }
    if (toolEstimate != null) {
        // 有真实估算就用真实的：系统提示词（用户设的）、工具定义、工具提示词、技能、
        // MCP、记忆、世界书/模式注入
        systemTokens = toolEstimate.systemPromptTokens
        toolPromptTokens = toolEstimate.toolPromptTokens
        memoryTokens = toolEstimate.memoryTokens
        toolCount = toolEstimate.count
        toolDefinitionTokens = toolEstimate.definitionTokens
        rulesTokens = toolEstimate.rulesTokens
    } else if (!pureMode) {
        // update_plan + get_goal / create_goal / update_goal 常驻
        addToolDefinitions(4, 180)
        if (assistant?.enableMemory == true) addToolDefinitions(6, 180)
        if (model != null && assistant != null &&
            me.rerere.rikkahub.data.ai.tools.shouldUseExternalWebSearch(assistant, model)
        ) {
            addToolDefinitions(2, 180)
        }
        if (assistant?.localTools?.contains(LocalToolOption.WebFetch) == true &&
            settings.enableWebFetchTools
        ) {
            addToolDefinitions(2, 180)
        }
        val hasWorkspace = conversation.workspaceIdOverride != null || assistant?.workspaceId != null
        if (hasWorkspace) addToolDefinitions(6, 240)
        val localTools = assistant?.localTools.orEmpty()
        addToolDefinitions(localTools.size, 180)
        if (localTools.contains(LocalToolOption.SubAgents)) addToolDefinitions(3, 180)
        if (localTools.contains(LocalToolOption.SkillAuthoring)) addToolDefinitions(3, 180)
        addToolDefinitions(assistant?.mcpServers?.size ?: 0, 120)
        if (assistant?.enabledSkills?.isNotEmpty() == true) addToolDefinitions(1, 180)
    }
    val mcpTokens = when {
        toolEstimate != null -> toolEstimate.mcpTokens
        pureMode -> 0
        else -> (assistant?.mcpServers?.size ?: 0) * 80
    }
    val skillTokens = when {
        toolEstimate != null -> toolEstimate.skillsTokens
        pureMode -> 0
        else -> assistant?.enabledSkills.orEmpty().sumOf { it.length + 160 }
    }
    // 子智能体没有单独的那段系统提示词：子代理的预设/工具范围都在 subagent_dispatch 的
    // 描述里，已经算进工具定义了；这里只在粗估模式保留旧算法
    val subAgentTokens = if (toolEstimate == null && !pureMode &&
        assistant?.localTools?.contains(LocalToolOption.SubAgents) == true
    ) {
        estimateTokens(
            me.rerere.rikkahub.subagent.SubAgentDefaults.DEFAULT_SYSTEM_PROMPT +
                assistant.subAgentSystemPrompt
        )
    } else {
        0
    }

    val summaryText = conversation.currentMessages
        .lastOrNull { it.isContextCheckpoint }
        ?.parts
        ?.filterIsInstance<UIMessagePart.Text>()
        ?.joinToString("\n") { it.text }
        .orEmpty()
    val summaryTokens = estimateTokens(summaryText)

    // 只算最后一个压缩检查点之后的消息：检查点之前的旧消息还在 currentMessages 里
    // （给界面看历史用），但发请求时被 limitContext 丢掉，算进来会显示「对话 998.9K」
    // 而实际已用只有 355K —— 压缩完对话才出现的那个显示 bug 就是它
    val messages = conversation.currentMessages
    val checkpointIndex = messages.indexOfLast { it.isContextCheckpoint }
    val activeMessages = if (checkpointIndex >= 0) messages.drop(checkpointIndex + 1) else messages

    var conversationTokens = 0
    activeMessages.forEach { message ->
        message.parts.forEach { part ->
            conversationTokens += when (part) {
                is UIMessagePart.Text -> estimateTokens(part.text)
                is UIMessagePart.Reasoning -> estimateTokens(part.reasoning)
                is UIMessagePart.Tool -> {
                    estimateTokens(part.toolName) + estimateTokens(part.input) +
                        part.output.sumOf { outputPart ->
                            if (outputPart is UIMessagePart.Text) estimateTokens(outputPart.text) else 0
                        }
                }
                is UIMessagePart.ServerTool -> {
                    estimateTokens(part.toolName) +
                        estimateTokens(part.input?.toString().orEmpty()) +
                        estimateTokens(part.output?.toString().orEmpty())
                }
                is UIMessagePart.Image, is UIMessagePart.Video, is UIMessagePart.Audio -> 1_600
                is UIMessagePart.Document -> 800
                else -> 0
            }
        }
    }

    val estimatedBreakdown = ContextBreakdown(
        systemPrompt = systemTokens,
        toolDefinitions = toolDefinitionTokens,
        toolCount = toolCount,
        toolPrompts = toolPromptTokens,
        rules = rulesTokens,
        skills = skillTokens,
        mcp = mcpTokens,
        mcpCount = toolEstimate?.mcpCount ?: 0,
        memory = memoryTokens,
        subAgents = subAgentTokens,
        summary = summaryTokens,
        conversation = conversationTokens,
    )
    // 分类是字符估算，和实际 usage 会有差额；把差额明确归类，保证卡片分类加起来等于实际已用。
    val otherTokens = (actualUsed - estimatedBreakdown.total).coerceAtLeast(0)
    val breakdown = estimatedBreakdown.copy(other = otherTokens)
    // 顶栏优先显示最后一次请求的真实 usage；只有还没拿到真实值时才退回字符估算。
    // 分类明细仍然是估算，用户能看到底部“估算”标记。
    val used = if (actualUsed > 0) actualUsed else breakdown.total
    val reserved = (assistant?.maxTokens ?: 0)
        .coerceAtLeast(0)
        .coerceAtMost((total - used).coerceAtLeast(0))
    return ContextUsage(
        used = used,
        total = total,
        threshold = (total * autoCompressThreshold.coerceIn(0.1f, 1f)).roundToInt(),
        breakdown = breakdown,
        actualUsed = actualUsed,
        cached = cached,
        input = input,
        output = output,
        reserved = reserved,
    )
}

@Composable
fun ContextMeterButton(
    usage: ContextUsage,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = MaterialTheme.colorScheme.surfaceContainer
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val progressColor = when {
        usage.fractionUsed >= 0.8f -> MaterialTheme.colorScheme.error
        usage.fractionUsed >= 0.4f -> Color(0xFFFFC857)
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = container,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(24.dp)) {
                val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                drawArc(
                    color = trackColor,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = stroke,
                )
                if (usage.fractionUsed > 0f) {
                    drawArc(
                        color = progressColor,
                        startAngle = -90f,
                        sweepAngle = usage.fractionUsed * 360f,
                        useCenter = false,
                        style = stroke,
                    )
                }
            }
        }
    }
}

private data class Category(
    val label: String,
    val tokens: Int,
    val color: Color,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContextUsageOverlay(
    usage: ContextUsage,
    provider: ProviderSetting?,
    onDismiss: () -> Unit,
) {
    val palette = listOf(
        Color(0xFF8AB4F8),
        Color(0xFFFFD166),
        Color(0xFFC69AF7),
        Color(0xFF4DD0E1),
        Color(0xFF7ED99B),
        Color(0xFFB39DDB),
        Color(0xFFFF8A80),
        Color(0xFF90A4AE),
        Color(0xFFFFAB91),
        Color(0xFFA5D6A7),
        Color(0xFFF48FB1),
        Color(0xFF80CBC4),
    )
    val categories = listOf(
        Category(stringResource(R.string.context_meter_system_prompt), usage.breakdown.systemPrompt, palette[0]),
        Category(
            stringResource(
                if (usage.breakdown.toolCount > 0) R.string.context_meter_tool_definitions_count
                else R.string.context_meter_tool_definitions,
                usage.breakdown.toolCount,
            ),
            usage.breakdown.toolDefinitions,
            palette[1],
        ),
        Category(
            stringResource(R.string.context_meter_tool_prompts),
            usage.breakdown.toolPrompts,
            palette[10],
        ),
        Category(stringResource(R.string.context_meter_rules), usage.breakdown.rules, palette[2]),
        Category(stringResource(R.string.context_meter_skills), usage.breakdown.skills, palette[3]),
        Category(
            stringResource(
                if (usage.breakdown.mcpCount > 0) R.string.context_meter_mcp_count
                else R.string.context_meter_mcp,
                usage.breakdown.mcpCount,
            ),
            usage.breakdown.mcp,
            palette[4],
        ),
        Category(stringResource(R.string.context_meter_memory), usage.breakdown.memory, palette[11]),
        Category(stringResource(R.string.context_meter_subagents), usage.breakdown.subAgents, palette[5]),
        Category(stringResource(R.string.context_meter_summary), usage.breakdown.summary, palette[6]),
        Category(stringResource(R.string.context_meter_conversation), usage.breakdown.conversation, palette[7]),
        Category(stringResource(R.string.context_meter_other), usage.breakdown.other, palette[8]),
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.18f))
            .clickable(onClick = onDismiss),
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 56.dp, start = 16.dp, end = 16.dp)
                .fillMaxWidth(),
            shape = AppShapes.CardMedium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            onClick = {},
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.context_meter_used,
                            usage.used.formatNumber(),
                            usage.total.formatNumber(),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(
                            R.string.context_meter_used_percent,
                            usage.usedPercent,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(trackColor),
                ) {
                    categories.forEach { category ->
                        if (category.tokens > 0) {
                            Spacer(
                                Modifier
                                    .weight(category.tokens.toFloat())
                                    .fillMaxHeight()
                                    .background(category.color),
                            )
                        }
                    }
                    val free = (usage.total - usage.used).coerceAtLeast(0)
                    if (free > 0) {
                        Spacer(Modifier.weight(free.toFloat()).fillMaxHeight())
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    categories.forEach { category ->
                        if (category.tokens > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(category.color)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "${category.label} ${category.tokens.formatNumber()}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }

                if (usage.actualUsed > 0) {
                    Text(
                        text = stringResource(
                            R.string.context_meter_actual_usage,
                            usage.actualUsed.formatNumber(),
                            usage.cached.formatNumber(),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (provider != null) {
                    HorizontalDivider(
                        modifier = Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AutoAIIcon(
                            name = provider.name,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (provider.supportsQuota) {
                            ProviderQuotaText(
                                providerSetting = provider,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.context_meter_estimated),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
