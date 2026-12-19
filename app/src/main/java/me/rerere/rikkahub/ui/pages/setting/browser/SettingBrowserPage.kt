package me.rerere.rikkahub.ui.pages.setting.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.browser.BrowserActivity
import me.rerere.rikkahub.browser.BrowserSearchEngines
import me.rerere.rikkahub.browser.BrowserToolDefaults
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AccessHeroCard
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.StatusDotBox
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel

/**
 * Settings → Browser. Three sections:
 *
 *  1. Browser — "Open browser" (launches BrowserActivity at about:blank for one-time
 *     manual use like signing into a site before the AI takes over) + "Clear browsing
 *     data" (wipes WebView profile dir + cookies; does NOT clear per-tool toggles —
 *     those are user config, not browsing data).
 *  2. Tools enabled — individually-togglable browser tools (count = BrowserToolDefaults.ALL_TOOLS). Read tools default ON,
 *     write tools default OFF, loop-control ON. Per the spec, the per-tool granularity
 *     is intentional — the AI controlling a real browser is the highest-trust surface
 *     in the app, so the user must be able to grant only what they trust.
 *  3. Defaults & limits — search engine (forward-compat dropdown, no-op in v1),
 *     per-tool timeout, single-task timeout. The two timeouts are editable (GitHub issue
 *     #4): values are clamped into a generous-but-bounded range in BrowserPreferences.
 */
@Composable
fun SettingBrowserPage(
    vm: SettingBrowserViewModel = koinViewModel(),
) {
    val ctx = LocalContext.current
    val toaster = LocalToaster.current
    val toolStates by vm.toolStates.collectAsStateWithLifecycle()
    val perToolTimeoutMs by vm.perToolTimeoutMs.collectAsStateWithLifecycle()
    val singleTaskTimeoutMs by vm.singleTaskTimeoutMs.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var showClearConfirm by remember { mutableStateOf(false) }
    var showEnginePicker by remember { mutableStateOf(false) }
    val searchEngineId by vm.searchEngineId.collectAsStateWithLifecycle()
    val cleared = stringResource(R.string.setting_browser_clear_data_done)

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.setting_browser_clear_data_confirm_title)) },
            text = { Text(stringResource(R.string.setting_browser_clear_data_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    vm.clearBrowsingData(ctx) {
                        toaster.show(cleared, type = ToastType.Success)
                    }
                }) {
                    Text(stringResource(R.string.setting_browser_clear_data_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    if (showEnginePicker) {
        AlertDialog(
            onDismissRequest = { showEnginePicker = false },
            title = { Text(stringResource(R.string.setting_browser_search_engine)) },
            text = {
                Column {
                    BrowserSearchEngines.engines.forEach { engine ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.setSearchEngine(engine.id)
                                    showEnginePicker = false
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            RadioButton(
                                selected = engine.id == searchEngineId,
                                onClick = null,
                            )
                            Text(
                                text = engine.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEnginePicker = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_browser_title)) },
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
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val enabledCount = BrowserToolDefaults.ALL_TOOLS.count { name ->
                toolStates[name] ?: BrowserToolDefaults.DEFAULT_ENABLED[name] ?: false
            }
            AccessHeroCard(
                icon = Icons.Rounded.TravelExplore,
                title = stringResource(R.string.setting_browser_title),
                status = if (enabledCount == 0) "工具全关" else "已开 $enabledCount 个工具",
                tone = if (enabledCount == 0) AccessTone.OFF else AccessTone.OK,
                subtitle = "内置多标签浏览器 + 页面读取 / 操作工具，模型能自己开网页",
                content = {
                    val allTools = BrowserToolDefaults.ALL_TOOLS
                    val readCount = BrowserToolDefaults.READ_TOOLS.count { it in allTools }
                    val writeCount = BrowserToolDefaults.WRITE_TOOLS.count { it in allTools }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoChip("读", readCount.toString(), Modifier.weight(1f))
                        InfoChip("写", writeCount.toString(), Modifier.weight(1f))
                        InfoChip("已开", "$enabledCount / ${allTools.size}", Modifier.weight(1f))
                    }
                },
            )

            // Section: Browser
            CardGroup(
                title = { Text(stringResource(R.string.setting_browser_section_browser)) },
            ) {
                item(
                    onClick = {
                        // 不传 url：走 BrowserActivity 的默认起始页（本地 newtab.html）。
                        // 之前这里显式传 "about:blank"，把默认起始页覆盖成白屏了。
                        ctx.startActivity(BrowserActivity.intent(ctx))
                    },
                    headlineContent = { Text(stringResource(R.string.setting_browser_open)) },
                    supportingContent = { Text(stringResource(R.string.setting_browser_open_desc)) },
                )
                item(
                    onClick = { showClearConfirm = true },
                    headlineContent = { Text(stringResource(R.string.setting_browser_clear_data)) },
                    supportingContent = { Text(stringResource(R.string.setting_browser_clear_data_desc)) },
                )
            }

            // Section: Tools enabled — three sub-CardGroups grouped by category, each with
            // a small heading above. Mirrors AssistantLocalToolPage's category-divider pattern.
            Text(
                text = stringResource(R.string.setting_browser_tools_enabled_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            )

            ToolCategorySection(
                heading = stringResource(R.string.setting_browser_category_read),
                tools = BrowserToolDefaults.READ_TOOLS.toList()
                    .filter { it in BrowserToolDefaults.ALL_TOOLS }
                    // Stable display order — preserves the spec's table sequence.
                    .sortedBy { BrowserToolDefaults.ALL_TOOLS.indexOf(it) },
                toolStates = toolStates,
                onToggle = vm::setToolEnabled,
            )
            ToolCategorySection(
                heading = stringResource(R.string.setting_browser_category_write),
                tools = BrowserToolDefaults.WRITE_TOOLS.toList()
                    .sortedBy { BrowserToolDefaults.ALL_TOOLS.indexOf(it) },
                toolStates = toolStates,
                onToggle = vm::setToolEnabled,
            )
            ToolCategorySection(
                heading = stringResource(R.string.setting_browser_category_loop_control),
                tools = BrowserToolDefaults.LOOP_CONTROL_TOOLS.toList()
                    .sortedBy { BrowserToolDefaults.ALL_TOOLS.indexOf(it) },
                toolStates = toolStates,
                onToggle = vm::setToolEnabled,
            )

            // Section: Defaults & limits
            CardGroup(
                title = { Text(stringResource(R.string.setting_browser_section_defaults)) },
            ) {
                // 之前这里只有一行静态文案（写着 DuckDuckGo，切换"将在发布后生效"），
                // 实际引擎是硬编码的。现在点开可选，值存 BrowserPreferences，
                // 地址栏与起始页共用同一份 BrowserSearchEngines。
                item(
                    headlineContent = { Text(stringResource(R.string.setting_browser_search_engine)) },
                    supportingContent = {
                        Text(BrowserSearchEngines.byId(searchEngineId).name)
                    },
                    modifier = Modifier.clickable { showEnginePicker = true },
                )
                // Per-tool timeout — editable, expressed in seconds. Clamped to 10 s..10 min
                // in BrowserPreferences before persist (GitHub issue #4).
                item(
                    headlineContent = { Text(stringResource(R.string.setting_browser_per_tool_timeout)) },
                    supportingContent = { Text(stringResource(R.string.setting_browser_per_tool_timeout_desc)) },
                    trailingContent = {
                        TimeoutInput(
                            currentValue = perToolTimeoutMs / 1_000L,
                            unitLabel = stringResource(R.string.setting_browser_per_tool_timeout_unit),
                            onCommit = vm::setPerToolTimeoutSeconds,
                        )
                    },
                )
                // Single-task timeout — editable, expressed in minutes. Clamped to
                // 1 min..60 min in BrowserPreferences before persist.
                item(
                    headlineContent = { Text(stringResource(R.string.setting_browser_single_task_timeout)) },
                    supportingContent = { Text(stringResource(R.string.setting_browser_single_task_timeout_desc)) },
                    trailingContent = {
                        TimeoutInput(
                            currentValue = singleTaskTimeoutMs / 60_000L,
                            unitLabel = stringResource(R.string.setting_browser_single_task_timeout_unit),
                            onCommit = vm::setSingleTaskTimeoutMinutes,
                        )
                    },
                )
            }
        }
    }
}

/**
 * Compact numeric input for a timeout row's trailing slot. [currentValue] is the persisted
 * value in display units (seconds or minutes); editing is buffered in local state and
 * committed on focus loss. The persisted value is clamped in [BrowserPreferences], so an
 * out-of-range entry snaps back to the nearest bound — the StateFlow round-trip refreshes
 * [currentValue] and the buffer follows it.
 */
@Composable
private fun TimeoutInput(
    currentValue: Long,
    unitLabel: String,
    onCommit: (Long) -> Unit,
) {
    // Local edit buffer. Re-seeds whenever the persisted value changes (including the
    // clamp-corrected value flowing back after a commit), so the field never goes stale.
    var text by remember(currentValue) { mutableStateOf(currentValue.toString()) }

    OutlinedTextField(
        value = text,
        onValueChange = { new -> text = new.filter { it.isDigit() }.take(4) },
        singleLine = true,
        suffix = { Text(unitLabel, style = MaterialTheme.typography.bodySmall) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier
            .width(132.dp)
            .onFocusChanged { focus ->
                if (!focus.isFocused) {
                    val parsed = text.toLongOrNull()
                    if (parsed != null && parsed != currentValue) {
                        onCommit(parsed)
                    } else {
                        // Empty / unchanged — restore the canonical display value.
                        text = currentValue.toString()
                    }
                }
            },
    )
}

@Composable
private fun ToolCategorySection(
    heading: String,
    tools: List<String>,
    toolStates: Map<String, Boolean>,
    onToggle: (String, Boolean) -> Unit,
) {
    Text(
        text = heading,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp),
    )
    CardGroup {
        tools.forEach { toolName ->
            val checked = toolStates[toolName] ?: BrowserToolDefaults.DEFAULT_ENABLED[toolName] ?: false
            item(
                headlineContent = { Text(toolDisplayTitle(toolName)) },
                supportingContent = { Text(toolDisplayDesc(toolName)) },
                leadingContent = {
                    StatusDotBox(tone = if (checked) AccessTone.OK else AccessTone.OFF)
                },
                trailingContent = {
                    Switch(
                        checked = checked,
                        onCheckedChange = { onToggle(toolName, it) },
                    )
                },
            )
        }
    }
}

@Composable
private fun toolDisplayTitle(toolName: String): String = when (toolName) {
    BrowserToolDefaults.OPEN -> stringResource(R.string.setting_browser_tool_open_title)
    BrowserToolDefaults.CURRENT_URL -> stringResource(R.string.setting_browser_tool_current_url_title)
    BrowserToolDefaults.SCREENSHOT -> stringResource(R.string.setting_browser_tool_screenshot_title)
    BrowserToolDefaults.GET_TEXT -> stringResource(R.string.setting_browser_tool_get_text_title)
    BrowserToolDefaults.GET_DOM -> stringResource(R.string.setting_browser_tool_get_dom_title)
    BrowserToolDefaults.GET_LINKS -> stringResource(R.string.setting_browser_tool_get_links_title)
    BrowserToolDefaults.BACK -> stringResource(R.string.setting_browser_tool_back_title)
    BrowserToolDefaults.FORWARD -> stringResource(R.string.setting_browser_tool_forward_title)
    BrowserToolDefaults.WAIT_FOR -> stringResource(R.string.setting_browser_tool_wait_for_title)
    BrowserToolDefaults.CLICK -> stringResource(R.string.setting_browser_tool_click_title)
    BrowserToolDefaults.TYPE -> stringResource(R.string.setting_browser_tool_type_title)
    BrowserToolDefaults.SCROLL -> stringResource(R.string.setting_browser_tool_scroll_title)
    BrowserToolDefaults.SUBMIT -> stringResource(R.string.setting_browser_tool_submit_title)
    BrowserToolDefaults.SELECT -> stringResource(R.string.setting_browser_tool_select_title)
    BrowserToolDefaults.PRESS_KEY -> stringResource(R.string.setting_browser_tool_press_key_title)
    BrowserToolDefaults.EVAL_JS -> stringResource(R.string.setting_browser_tool_eval_js_title)
    BrowserToolDefaults.SNAPSHOT -> stringResource(R.string.setting_browser_tool_snapshot_title)
    BrowserToolDefaults.EVIDENCE_LIST -> stringResource(R.string.setting_browser_tool_evidence_list_title)
    BrowserToolDefaults.EVIDENCE_CLEAR -> stringResource(R.string.setting_browser_tool_evidence_clear_title)
    BrowserToolDefaults.DEBUG_TARGETS -> stringResource(R.string.setting_browser_tool_debug_targets_title)
    BrowserToolDefaults.DEBUG_STATUS -> stringResource(R.string.setting_browser_tool_debug_status_title)
    BrowserToolDefaults.DEBUG_LIST_BREAKPOINTS -> stringResource(R.string.setting_browser_tool_debug_list_breakpoints_title)
    BrowserToolDefaults.DEBUG_STATE -> stringResource(R.string.setting_browser_tool_debug_state_title)
    BrowserToolDefaults.DEBUG_ATTACH -> stringResource(R.string.setting_browser_tool_debug_attach_title)
    BrowserToolDefaults.DEBUG_SET_BREAKPOINT -> stringResource(R.string.setting_browser_tool_debug_set_breakpoint_title)
    BrowserToolDefaults.DEBUG_REMOVE_BREAKPOINT -> stringResource(R.string.setting_browser_tool_debug_remove_breakpoint_title)
    BrowserToolDefaults.DEBUG_RESUME -> stringResource(R.string.setting_browser_tool_debug_resume_title)
    BrowserToolDefaults.DEBUG_STEP -> stringResource(R.string.setting_browser_tool_debug_step_title)
    BrowserToolDefaults.DEBUG_DETACH -> stringResource(R.string.setting_browser_tool_debug_detach_title)
    BrowserToolDefaults.DEBUG_EVAL -> stringResource(R.string.setting_browser_tool_debug_eval_title)
    BrowserToolDefaults.HOOK_LIST -> stringResource(R.string.setting_browser_tool_hook_list_title)
    BrowserToolDefaults.HOOK_HITS -> stringResource(R.string.setting_browser_tool_hook_hits_title)
    BrowserToolDefaults.HOOK_CREATE -> stringResource(R.string.setting_browser_tool_hook_create_title)
    BrowserToolDefaults.HOOK_REMOVE -> stringResource(R.string.setting_browser_tool_hook_remove_title)
    BrowserToolDefaults.NETWORK_LIST -> stringResource(R.string.setting_browser_tool_network_list_title)
    BrowserToolDefaults.CONSOLE_LIST -> stringResource(R.string.setting_browser_tool_console_list_title)
    BrowserToolDefaults.CLICK_AND_READ -> stringResource(R.string.setting_browser_tool_click_and_read_title)
    BrowserToolDefaults.DONE -> stringResource(R.string.setting_browser_tool_done_title)
    else -> toolName
}

@Composable
private fun toolDisplayDesc(toolName: String): String = when (toolName) {
    BrowserToolDefaults.OPEN -> stringResource(R.string.setting_browser_tool_open_desc)
    BrowserToolDefaults.CURRENT_URL -> stringResource(R.string.setting_browser_tool_current_url_desc)
    BrowserToolDefaults.SCREENSHOT -> stringResource(R.string.setting_browser_tool_screenshot_desc)
    BrowserToolDefaults.GET_TEXT -> stringResource(R.string.setting_browser_tool_get_text_desc)
    BrowserToolDefaults.GET_DOM -> stringResource(R.string.setting_browser_tool_get_dom_desc)
    BrowserToolDefaults.GET_LINKS -> stringResource(R.string.setting_browser_tool_get_links_desc)
    BrowserToolDefaults.BACK -> stringResource(R.string.setting_browser_tool_back_desc)
    BrowserToolDefaults.FORWARD -> stringResource(R.string.setting_browser_tool_forward_desc)
    BrowserToolDefaults.WAIT_FOR -> stringResource(R.string.setting_browser_tool_wait_for_desc)
    BrowserToolDefaults.CLICK -> stringResource(R.string.setting_browser_tool_click_desc)
    BrowserToolDefaults.TYPE -> stringResource(R.string.setting_browser_tool_type_desc)
    BrowserToolDefaults.SCROLL -> stringResource(R.string.setting_browser_tool_scroll_desc)
    BrowserToolDefaults.SUBMIT -> stringResource(R.string.setting_browser_tool_submit_desc)
    BrowserToolDefaults.SELECT -> stringResource(R.string.setting_browser_tool_select_desc)
    BrowserToolDefaults.PRESS_KEY -> stringResource(R.string.setting_browser_tool_press_key_desc)
    BrowserToolDefaults.EVAL_JS -> stringResource(R.string.setting_browser_tool_eval_js_desc)
    BrowserToolDefaults.SNAPSHOT -> stringResource(R.string.setting_browser_tool_snapshot_desc)
    BrowserToolDefaults.EVIDENCE_LIST -> stringResource(R.string.setting_browser_tool_evidence_list_desc)
    BrowserToolDefaults.EVIDENCE_CLEAR -> stringResource(R.string.setting_browser_tool_evidence_clear_desc)
    BrowserToolDefaults.DEBUG_TARGETS -> stringResource(R.string.setting_browser_tool_debug_targets_desc)
    BrowserToolDefaults.DEBUG_STATUS -> stringResource(R.string.setting_browser_tool_debug_status_desc)
    BrowserToolDefaults.DEBUG_LIST_BREAKPOINTS -> stringResource(R.string.setting_browser_tool_debug_list_breakpoints_desc)
    BrowserToolDefaults.DEBUG_STATE -> stringResource(R.string.setting_browser_tool_debug_state_desc)
    BrowserToolDefaults.DEBUG_ATTACH -> stringResource(R.string.setting_browser_tool_debug_attach_desc)
    BrowserToolDefaults.DEBUG_SET_BREAKPOINT -> stringResource(R.string.setting_browser_tool_debug_set_breakpoint_desc)
    BrowserToolDefaults.DEBUG_REMOVE_BREAKPOINT -> stringResource(R.string.setting_browser_tool_debug_remove_breakpoint_desc)
    BrowserToolDefaults.DEBUG_RESUME -> stringResource(R.string.setting_browser_tool_debug_resume_desc)
    BrowserToolDefaults.DEBUG_STEP -> stringResource(R.string.setting_browser_tool_debug_step_desc)
    BrowserToolDefaults.DEBUG_DETACH -> stringResource(R.string.setting_browser_tool_debug_detach_desc)
    BrowserToolDefaults.DEBUG_EVAL -> stringResource(R.string.setting_browser_tool_debug_eval_desc)
    BrowserToolDefaults.HOOK_LIST -> stringResource(R.string.setting_browser_tool_hook_list_desc)
    BrowserToolDefaults.HOOK_HITS -> stringResource(R.string.setting_browser_tool_hook_hits_desc)
    BrowserToolDefaults.HOOK_CREATE -> stringResource(R.string.setting_browser_tool_hook_create_desc)
    BrowserToolDefaults.HOOK_REMOVE -> stringResource(R.string.setting_browser_tool_hook_remove_desc)
    BrowserToolDefaults.NETWORK_LIST -> stringResource(R.string.setting_browser_tool_network_list_desc)
    BrowserToolDefaults.CONSOLE_LIST -> stringResource(R.string.setting_browser_tool_console_list_desc)
    BrowserToolDefaults.CLICK_AND_READ -> stringResource(R.string.setting_browser_tool_click_and_read_desc)
    BrowserToolDefaults.DONE -> stringResource(R.string.setting_browser_tool_done_desc)
    else -> ""
}
