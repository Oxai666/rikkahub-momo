package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.tools.local.ASK_USER_TOOL_NAME
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.workspace.WorkspaceShellStatus
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatToolFactory"
private const val MAX_TOOL_OUTPUT_CHARS = 32 * 1024
private const val TOOL_OUTPUT_PREVIEW_CHARS = 4 * 1024

// 搜索结果的体积由用户设置的结果数决定，且结果列表 UI 与引用跳转都依赖完整的 JSON 结构，不参与截断
private val TOOLS_WITHOUT_OUTPUT_TRUNCATION = setOf("search_web")

/** 纯净模式只保留这三类工具：记忆、网络搜索、网页抓取 */
private val PURE_MODE_ALLOWED_TOOLS = buildSet {
    addAll(
        listOf(
            me.rerere.rikkahub.data.ai.tools.MemoryToolNames.READ,
            me.rerere.rikkahub.data.ai.tools.MemoryToolNames.WRITE,
            me.rerere.rikkahub.data.ai.tools.MemoryToolNames.STR_REPLACE,
            me.rerere.rikkahub.data.ai.tools.MemoryToolNames.APPEND,
            me.rerere.rikkahub.data.ai.tools.MemoryToolNames.DELETE,
            me.rerere.rikkahub.data.ai.tools.MemoryToolNames.LIST,
        )
    )
    addAll(listOf("search_web", "scrape_web", "web_fetch", "web_extract"))
}

internal fun shouldUseExternalWebSearch(assistant: Assistant, model: Model): Boolean {
    return assistant.enableWebSearch && BuiltInTools.Search !in model.tools
}

/** 网页抓取类工具名 */
private val WEB_FETCH_TOOL_NAMES = setOf("web_fetch", "web_extract")

class InvalidMcpServerNamesException(val names: List<String>) :
    IllegalStateException("Invalid MCP server names: ${names.joinToString(", ")}")

/**
 * 硬底线闸门（hardline floor）的中央化。
 *
 * 之前硬底线靠每个工具自己记得调 `HardlineCommandGuard`，实际只有 shizuku_exec、
 * termux 会话、root_pty 的写入和工作流动作四处调了；workspace_shell / root_shell /
 * termux_run_command 这三条最常用的入口谁都没调 —— 文档里写的「任何白名单都绕不过」
 * 在聊天链路上是不成立的。
 *
 * 现在在装配工具表时统一包一层，[HardlineCommandGuard.checkToolParsed] 命中就直接返回
 * `hardline_blocked` 信封，原 [Tool.execute] 不会被调用。各工具内部的既有检查保留（幂等），
 * 以后新加的 shell 类工具只要登记进 `SHELL_COMMAND_TOOLS` 就自动被覆盖。
 */
internal fun guardHardline(tool: Tool): Tool {
    val execute = tool.execute
    return tool.copy(
        execute = { args ->
            val reason = HardlineCommandGuard.checkToolParsed(
                toolName = tool.name,
                input = args as? JsonObject ?: JsonObject(emptyMap()),
            )
            if (reason != null) {
                listOf(
                    UIMessagePart.Text(
                        ToolErrors.envelopeFor(
                            error = ToolErrors.HARDLINE_BLOCKED,
                            message = reason,
                        ).toString()
                    )
                )
            } else {
                execute(args)
            }
        }
    )
}

/** Creates the complete tool set for one generation run, including approval resumption. */
class ChatToolFactory(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val conversationRepository: ConversationRepository,
    private val localTools: LocalTools,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val toolApprovalPreferences: me.rerere.rikkahub.data.preferences.ToolApprovalPreferences,
) {
    /**
     * 装配本轮工具表。
     *
     * [toolScopeOverride] 与 [workspaceIdOverride] 是**会话级覆盖**，来源有两个：
     * 子代理派发（SubAgentEngine 把生效作用域与工作区写进 Conversation）和
     * 单会话自定义。两者都为 null 时行为与之前完全一致。
     *
     * 之前这两个字段只写不读：SubAgentEngine 认真算出了 toolScope 与 workspaceId，
     * 一路写进 Conversation，但装配工具表时根本没人看 —— 结果子代理既拿不到
     * 白名单收敛，也拿不到 profile 里绑的工作区，只能吃到父助手的工具集。
     */
    suspend fun createTools(
        settings: Settings,
        assistant: Assistant,
        model: Model,
        conversationId: Uuid,
        workspaceCwd: String? = null,
        toolScopeOverride: List<String>? = null,
        workspaceIdOverride: String? = null,
    ): List<Tool> {
        // 会话级工作区优先：子代理 profile 绑了工作区，就该在它自己的沙箱里干活，
        // 而不是继承父助手的。父助手没绑时这里会是 null，createWorkspaceToolsIfReady
        // 直接返回空集（子代理也就没有 workspace_* 工具，这正是之前「绑了工作区没用」）。
        val effectiveWorkspaceId = workspaceIdOverride ?: assistant.workspaceId?.toString()
        val workspaceTools =
            createWorkspaceToolsIfReady(effectiveWorkspaceId, workspaceCwd, conversationId)
        val scopeNames = toolScopeOverride?.toSet().orEmpty()
        // 会话级白名单（子代理预设）点名要网页抓取时不看父助手的开关：
        // 只读探索子代理抓不到页面就只能瞎猜。全局 enableWebFetchTools 仍然尊重。
        val includeWebFetch = settings.enableWebFetchTools &&
            (LocalToolOption.WebFetch in assistant.localTools || scopeNames.any { it in WEB_FETCH_TOOL_NAMES })
        val tools = buildList {
            if (assistant.enableMemory) {
                addAll(buildMemoryTools(memoryRepository, assistant.memoryId))
            }
            if (shouldUseExternalWebSearch(assistant, model)) {
                addAll(createSearchTools(settings))
            }
            addAll(
                localTools.getTools(
                    assistant.localTools,
                    me.rerere.rikkahub.data.ai.tools.ToolInvocationContext(
                        callerAssistantId = assistant.id.toString(),
                        callerConversationId = conversationId.toString(),
                    ),
                    enabledSkills = assistant.enabledSkills,
                )
            )
            if (assistant.enableRecentChatsReference) {
                addAll(createConversationTools(conversationRepository, assistant.id))
            }
            // 父助手没开 WebFetch、但白名单点名要 → 这里补上（已经装过就不重复）
            if (includeWebFetch && none { it.name == "web_fetch" }) {
                addAll(localTools.webFetchTools())
            }
            addAll(workspaceTools)
            if (assistant.enabledSkills.isNotEmpty()) {
                addAll(
                    createSkillTools(
                        enabledSkills = assistant.enabledSkills,
                        allSkills = skillManager.listSkills(),
                    )
                )
            }

            val mcpTools = mcpManager.getAllAvailableTools(assistant)
            val invalidNames = mcpTools
                .map { it.second }
                .distinct()
                .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
            if (invalidNames.isNotEmpty()) {
                throw InvalidMcpServerNamesException(invalidNames)
            }
            mcpTools.forEach { (serverId, serverName, tool) ->
                add(
                    Tool(
                        name = "mcp__${serverName}__${tool.name}",
                        description = tool.description ?: "",
                        parameters = { tool.inputSchema },
                        needsApproval = { true },
                        execute = { mcpManager.callTool(serverId, tool.name, it.jsonObject) },
                    )
                )
            }
        }
        // 过长的输出存成文件让模型用 shell 按需读取；没有 shell 时模型读不到文件，只能原样返回。
        // 文件放在本机, 只有本地 Rootfs 挂载了 /tool_outputs, 远程工作区同样读不到
        val canReadToolOutputs = workspaceTools.isNotEmpty() &&
            effectiveWorkspaceId?.let { workspaceRepository.getById(it) }?.capabilities()?.rootfs == true
        // 纯净模式：不是只隐藏提示词，而是从工具表里直接裁掉，模型也无法调用
        val pureFiltered = if (assistant.pureMode) {
            tools.filter { it.name in PURE_MODE_ALLOWED_TOOLS }
        } else {
            tools
        }
        // Plan 模式在这里统一掐一次工具表。
        // 只过滤发给模型的 tools 不够：本地执行用的也是这份列表，
        // 模型被诱导着硬调写工具时 toolsInternal.find 找得到就真执行了。
        val projected = me.rerere.rikkahub.data.plan.PlanModePolicy.project(
            pureFiltered,
            me.rerere.rikkahub.data.plan.PlanModePolicy.modeOf(assistant),
        )
        // 会话级工具白名单：**只减不增**——先按正常流程装配出全集，再按名单取交集。
        // 名单里的名字是工具真实注册名，精确匹配，没有通配；写错/失效的名字静默丢弃，
        // 不会凭空造出工具来。空或 null 表示不裁剪。
        val scoped = if (toolScopeOverride.isNullOrEmpty()) {
            projected
        } else {
            val allow = toolScopeOverride.toSet()
            projected.filter { it.name in allow }
        }
        // 子代理的禁止名单（硬黑名单 + 本次派发的 disallowedTools）：
        // 黑名单对 ["*"] 继承全量同样生效，所以不能只在白名单那一步过滤，这里再减一次。
        val subAgentDenied = me.rerere.rikkahub.subagent.SubAgentToolDenies.deniedFor(conversationId)
        val scopedAllowed = if (subAgentDenied.isEmpty()) {
            scoped
        } else {
            scoped.filterNot { it.name in subAgentDenied }
        }
        // 审批闸门：命中任一「已授权」来源就不再询问 ——
        //   1. 全局自动批准（YOLO）
        //   2. 永久允许名单（DataStore，设置页可撤销）
        // HARDLINE 拦截在工具内部，不受这里影响。
        val autoApprove = toolApprovalPreferences.currentYolo()
        val granted = toolApprovalPreferences.current()
        // headless 会话（子代理 / 定时任务等）**没有任何审批通道** —— 没有界面可点，
        // 工具一旦进入 Pending 就只能一直挂着直到超时。HeadlessConversations 里
        // 早就写好了 shouldAutoApprove，但之前零调用者，等于子代理一碰
        // needsApproval = true 的工具（工作区写文件就是）就卡死。
        // 注意只认 mark() 标记的会话：Telegram 那种「浏览器 headless 但有审批渠道」
        // 走的是 markBrowserHeadless()，不会进这个集合。
        val headlessAutoApprove =
            me.rerere.rikkahub.data.ai.tools.HeadlessConversations.shouldAutoApprove(conversationId)
        // ask_user 需要活人回答，不能被 YOLO、永久允许或 headless 自动审批绕过。
        // headless 没有 UI，直接不提供这个工具，避免它变成一条永远等不到回答的 Pending。
        val effectiveTools = if (headlessAutoApprove) {
            scopedAllowed.filterNot { it.name == ASK_USER_TOOL_NAME }
        } else {
            scopedAllowed
        }
        val gated = effectiveTools.map { tool ->
            val base = tool.needsApproval
            val alwaysRequiresUser = tool.name == ASK_USER_TOOL_NAME
            tool.copy(
                needsApproval = { input ->
                    ToolApprovalDefaults.decideNeedsApproval(
                        toolName = tool.name,
                        baseRequired = base(input),
                        alwaysRequiresUser = alwaysRequiresUser,
                        yoloEnabled = autoApprove,
                        headlessAutoApprove = headlessAutoApprove,
                        alwaysAllowGrants = granted,
                    )
                }
            )
        }
        // 硬底线统一兜在这里：不管哪个工具、不管走 YOLO / 永久允许 / headless 自动批准，
        // 参数先过 HardlineCommandGuard，命中就只回一个 hardline_blocked 信封，原 execute 根本不跑。
        val hardlineGuarded = gated.map(::guardHardline)
        return if (canReadToolOutputs) hardlineGuarded.map(::withOutputTruncation) else hardlineGuarded
    }

    private fun withOutputTruncation(tool: Tool): Tool {
        if (tool.name in TOOLS_WITHOUT_OUTPUT_TRUNCATION) return tool
        val execute = tool.execute
        return tool.copy(execute = { truncateOutput(execute(it)) })
    }

    private fun truncateOutput(output: List<UIMessagePart>): List<UIMessagePart> {
        val textParts = output.filterIsInstance<UIMessagePart.Text>()
        val totalChars = textParts.sumOf { it.text.length }
        if (totalChars <= MAX_TOOL_OUTPUT_CHARS) return output

        val fileName = "${Uuid.random()}.txt"
        Log.i(TAG, "truncateOutput: saving $totalChars chars to $fileName")
        val fullText = textParts.joinToString("\n") { it.text }
        val outputDir = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() }
        File(outputDir, fileName).writeText(fullText)

        return listOf(
            UIMessagePart.Text(
                buildString {
                    appendLine("[Tool output truncated: $totalChars characters total]")
                    appendLine("Full output saved to: /tool_outputs/$fileName")
                    appendLine("Use shell to read: `cat /tool_outputs/$fileName`")
                    appendLine("Use shell to search: `grep \"pattern\" /tool_outputs/$fileName`")
                    appendLine()
                    append(fullText.take(TOOL_OUTPUT_PREVIEW_CHARS))
                }
            )
        ) + output.filter { it !is UIMessagePart.Text }
    }

    private suspend fun createWorkspaceToolsIfReady(
        workspaceId: String?,
        cwd: String?,
        conversationId: Uuid,
    ): List<Tool> {
        if (workspaceId.isNullOrBlank()) return emptyList()
        val workspace = workspaceRepository.getById(workspaceId) ?: return emptyList()
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) {
            Log.d(
                TAG,
                "createWorkspaceToolsIfReady: skip workspace tools, workspace=$workspaceId, status=${workspace.shellStatus}"
            )
            return emptyList()
        }
        return createWorkspaceTools(workspaceId, workspaceRepository, cwd, conversationId, backgroundShellManager)
    }
}
