package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.Tools
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.subagent.SubAgentPresets
import me.rerere.rikkahub.subagent.SubAgentProfile
import me.rerere.rikkahub.ui.components.ai.ModelSelector
import me.rerere.rikkahub.ui.components.ai.WorkspaceSelectSheet
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AccessHeroCard
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.useEditState
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/**
 * 工具白名单的快捷芯片（顺序即展示顺序）：只读 → 工作区写 → 继承全部。
 * 手打工具名容易拼错，拼错的名字在分发时会被静默丢弃，所以给常用集合点选。
 */
private val SUB_AGENT_TOOL_PRESETS = listOf(
    "workspace_read_file",
    "workspace_write_file",
    "workspace_edit_file",
    "workspace_shell",
    "workspace_shell_output",
    "read_file",
    "list_files",
    "find_files",
    "file_info",
    "web_search",
    "web_fetch",
    "memory_tool",
    "conversation_search",
    "recent_chats",
    "use_skill",
    "text_to_speech",
    "ask_user",
    "*",
)

/**
 * 设置 → 子代理配置。
 *
 * 三块内容：
 * 1. 默认工作区：派发的子代理在哪个工作区跑，避免和主对话写同一份文件；
 * 2. 前台回执：前台派发完成后是否也往会话里贴一条结果；
 * 3. 命名 profile 列表：`subagent_dispatch` 按名字分发到某个 profile，profile 自带模型、
 *    系统提示、工作区和工具白名单。
 *
 * profile 的新增/编辑/删除直接写回 [Settings.subAgents]，和 Lorebook、模式注入的编辑方式一致。
 */
@Composable
fun SettingSubAgentsPage(vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val profiles = settings.subAgents
    val workspaceRepository: WorkspaceRepository = koinInject()
    val workspaces by workspaceRepository.listFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var showDefaultWorkspaceSheet by remember { mutableStateOf(false) }
    var presetWorkspaceTarget by remember { mutableStateOf<SubAgentProfile?>(null) }

    val editState = useEditState<SubAgentProfile> { edited ->
        vm.updateSettings { current ->
            // 内置预设不可改（explore / plan / coder）：UI 没给入口，这里再兜一道
            if (SubAgentPresets.rejectIfBuiltin(edited) != null) return@updateSettings current
            val index = current.subAgents.indexOfFirst { it.id == edited.id }
            val updated = if (index >= 0) {
                current.subAgents.toMutableList().apply { set(index, edited) }
            } else {
                current.subAgents + edited
            }
            current.copy(subAgents = updated)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_sub_agents_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AccessHeroCard(
                icon = Icons.Rounded.Hub,
                title = "子代理",
                status = if (profiles.isEmpty()) "只用内置预设" else "${profiles.size} 个自建",
                tone = if (profiles.isEmpty()) AccessTone.OFF else AccessTone.OK,
                subtitle = "把独立任务派给独立上下文的代理跑，结果回一段摘要",
                content = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoChip("内置预设", SubAgentPresets.all().size.toString(), Modifier.weight(1f))
                        InfoChip("自建 profile", profiles.size.toString(), Modifier.weight(1f))
                        val defaultWs = workspaces
                            .find { it.id == settings.subAgentDefaultWorkspaceId?.toString() }
                            ?.name
                        InfoChip("默认工作区", defaultWs ?: "未绑定", Modifier.weight(1f))
                    }
                },
            )

            CardGroup {
                item(
                    onClick = { showDefaultWorkspaceSheet = true },
                    headlineContent = {
                        Text(stringResource(R.string.setting_sub_agents_page_default_workspace))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.setting_sub_agents_page_default_workspace_desc))
                    },
                    trailingContent = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val selectedName = workspaces
                                .find { it.id == settings.subAgentDefaultWorkspaceId?.toString() }
                                ?.name
                            Text(
                                text = selectedName ?: stringResource(R.string.workspace_no_binding),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(HugeIcons.ArrowDown01, contentDescription = null)
                        }
                    },
                )

                formItem(
                    headlineContent = {
                        Text(stringResource(R.string.setting_sub_agents_page_foreground_receipt))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.setting_sub_agents_page_foreground_receipt_desc))
                    },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Switch(
                            checked = settings.subAgentForegroundReceipt,
                            onCheckedChange = { checked ->
                                vm.updateSettings { current ->
                                    current.copy(subAgentForegroundReceipt = checked)
                                }
                            },
                        )
                    }
                }
            }

            // 内置预设：永远可用、不可删改；只有「绑哪个工作区」可以点开选
            CardGroup {
                SubAgentPresets.all().forEach { preset ->
                    val boundWorkspace = workspaces
                        .find { it.id == settings.subAgentPresetWorkspaces[preset.name]?.toString() }
                        ?.name
                    item(
                        onClick = { presetWorkspaceTarget = preset },
                        headlineContent = { Text(preset.name) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(preset.description)
                                preset.whenToUse?.let { whenToUse ->
                                    Text(
                                        text = whenToUse,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.setting_sub_agents_page_workspace) + "：" +
                                        (boundWorkspace ?: stringResource(R.string.workspace_no_binding)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        trailingContent = {
                            Tag(type = TagType.SUCCESS) {
                                Text(stringResource(R.string.setting_sub_agents_page_builtin))
                            }
                        },
                    )
                }
            }

            if (profiles.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            } else {
                profiles.forEach { profile ->
                    SubAgentProfileCard(
                        profile = profile,
                        onEdit = { editState.open(profile) },
                        onDelete = {
                            vm.updateSettings { current ->
                                current.copy(subAgents = current.subAgents.filterNot { it.id == profile.id })
                            }
                        },
                    )
                }
            }

            Button(
                onClick = { editState.open(SubAgentProfile()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(HugeIcons.Add01, contentDescription = null)
                Text(
                    text = stringResource(R.string.setting_sub_agents_page_add),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }

    if (showDefaultWorkspaceSheet) {
        WorkspaceSelectSheet(
            assistant = Assistant(workspaceId = settings.subAgentDefaultWorkspaceId),
            workspaces = workspaces,
            onSelect = { id ->
                vm.updateSettings { current ->
                    current.copy(
                        subAgentDefaultWorkspaceId = id?.let { runCatching { Uuid.parse(it) }.getOrNull() },
                    )
                }
                showDefaultWorkspaceSheet = false
            },
            onManage = {
                showDefaultWorkspaceSheet = false
                navController.navigate(Screen.Workspaces)
            },
            onDismiss = { showDefaultWorkspaceSheet = false },
        )
    }

    presetWorkspaceTarget?.let { preset ->
        WorkspaceSelectSheet(
            assistant = Assistant(workspaceId = settings.subAgentPresetWorkspaces[preset.name]),
            workspaces = workspaces,
            onSelect = { id ->
                vm.updateSettings { current ->
                    val map = current.subAgentPresetWorkspaces.toMutableMap()
                    val ws = id?.let { runCatching { Uuid.parse(it) }.getOrNull() }
                    if (ws == null) map.remove(preset.name) else map[preset.name] = ws
                    current.copy(subAgentPresetWorkspaces = map)
                }
                presetWorkspaceTarget = null
            },
            onManage = {
                presetWorkspaceTarget = null
                navController.navigate(Screen.Workspaces)
            },
            onDismiss = { presetWorkspaceTarget = null },
        )
    }

    if (editState.isEditing) {
        editState.currentState?.let { state ->
            SubAgentProfileEditSheet(
                profile = state,
                providers = settings.providers,
                existingProfiles = profiles + SubAgentPresets.all(),
                workspaces = workspaces,
                onManageWorkspaces = { navController.navigate(Screen.Workspaces) },
                onDismiss = { editState.dismiss() },
                onConfirm = { editState.confirm() },
                onEdit = { editState.currentState = it },
            )
        }
    }
}

@Composable
private fun SubAgentProfileCard(
    profile: SubAgentProfile,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = cardGroupItemShape(0, 1),
        color = CustomColors.listItemColors.containerColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = profile.name.ifEmpty {
                        stringResource(R.string.setting_sub_agents_page_unnamed)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (profile.description.isNotEmpty()) {
                    Text(
                        text = profile.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val toolSummary = profile.toolScope?.takeIf { it.isNotEmpty() }?.joinToString(", ")
                if (toolSummary != null) {
                    Text(
                        text = toolSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!profile.enabled) {
                    Tag(type = TagType.WARNING) {
                        Text(stringResource(R.string.setting_sub_agents_page_disabled))
                    }
                }
            }
            IconButton(onClick = onEdit) {
                Icon(HugeIcons.Tools, contentDescription = stringResource(R.string.setting_sub_agents_page_edit))
            }
            IconButton(onClick = onDelete) {
                Icon(HugeIcons.Delete01, contentDescription = stringResource(R.string.setting_sub_agents_page_delete))
            }
        }
    }
}

@Composable
private fun SubAgentProfileEditSheet(
    profile: SubAgentProfile,
    providers: List<ProviderSetting>,
    existingProfiles: List<SubAgentProfile>,
    workspaces: List<WorkspaceEntity>,
    onManageWorkspaces: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onEdit: (SubAgentProfile) -> Unit,
) {
    var showWorkspaceSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 分发时按名字匹配 profile（忽略大小写），重名会让分发有歧义，这里直接拦下
    val nameDuplicate = existingProfiles.any {
        it.id != profile.id && it.name.isNotBlank() && it.name.equals(profile.name, ignoreCase = true)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_sub_agents_page_edit_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = profile.name,
                    onValueChange = { onEdit(profile.copy(name = it)) },
                    label = { Text(stringResource(R.string.setting_sub_agents_page_name)) },
                    singleLine = true,
                    isError = nameDuplicate,
                    supportingText = if (nameDuplicate) {
                        { Text(stringResource(R.string.setting_sub_agents_page_name_duplicate)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = profile.description,
                    onValueChange = { onEdit(profile.copy(description = it)) },
                    label = { Text(stringResource(R.string.setting_sub_agents_page_description)) },
                    supportingText = {
                        Text(stringResource(R.string.setting_sub_agents_page_description_hint))
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_enabled),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Switch(
                        checked = profile.enabled,
                        onCheckedChange = { onEdit(profile.copy(enabled = it)) },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_model),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_model_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ModelSelector(
                        modelId = profile.modelId,
                        providers = providers,
                        type = ModelType.CHAT,
                        allowClear = true,
                        onSelect = { model ->
                            // ModelSelector 的清除按钮回调 Model()，其 modelId 为空串；
                            // 真实模型不会有空 modelId，用它表示“跟随父助手”
                            onEdit(profile.copy(modelId = model.id.takeIf { model.modelId.isNotBlank() }))
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_workspace),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_workspace_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .clickable { showWorkspaceSheet = true }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val selectedName = workspaces.find { it.id == profile.workspaceId?.toString() }?.name
                        Text(
                            text = selectedName ?: stringResource(R.string.workspace_no_binding),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Icon(HugeIcons.ArrowDown01, contentDescription = null)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_tools),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.setting_sub_agents_page_tools_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = profile.toolScope?.joinToString(", ") ?: "",
                        onValueChange = { raw ->
                            val parsed = raw.split(',', '\n')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                            onEdit(profile.copy(toolScope = parsed.takeIf { it.isNotEmpty() }))
                        },
                        minLines = 2,
                        supportingText = {
                            Text(stringResource(R.string.setting_sub_agents_page_tools_hint))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SUB_AGENT_TOOL_PRESETS.forEach { preset ->
                            val selected = profile.toolScope?.contains(preset) == true
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val current = profile.toolScope.orEmpty().toMutableList()
                                    if (selected) current.remove(preset) else current.add(preset)
                                    onEdit(profile.copy(toolScope = current.takeIf { it.isNotEmpty() }))
                                },
                                label = { Text(preset) },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = profile.systemPrompt,
                    onValueChange = { onEdit(profile.copy(systemPrompt = it)) },
                    label = { Text(stringResource(R.string.setting_sub_agents_page_system_prompt)) },
                    supportingText = {
                        Text(stringResource(R.string.setting_sub_agents_page_system_prompt_hint))
                    },
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.setting_sub_agents_page_cancel))
                }
                TextButton(
                    onClick = onConfirm,
                    enabled = profile.name.isNotBlank() && !nameDuplicate,
                ) {
                    Text(stringResource(R.string.setting_sub_agents_page_confirm))
                }
            }
        }
    }

    if (showWorkspaceSheet) {
        WorkspaceSelectSheet(
            assistant = Assistant(workspaceId = profile.workspaceId),
            workspaces = workspaces,
            onSelect = { id ->
                onEdit(profile.copy(workspaceId = id?.let { runCatching { Uuid.parse(it) }.getOrNull() }))
                showWorkspaceSheet = false
            },
            onManage = {
                showWorkspaceSheet = false
                onManageWorkspaces()
            },
            onDismiss = { showWorkspaceSheet = false },
        )
    }
}
