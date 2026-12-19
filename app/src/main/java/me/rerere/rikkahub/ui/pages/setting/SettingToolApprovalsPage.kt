package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Shield01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.preferences.ToolApprovalPreferences
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.setting.ConfirmDialogState
import me.rerere.rikkahub.ui.components.setting.request
import me.rerere.rikkahub.ui.components.ui.AccessHeroCard
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.SettingsGroup
import me.rerere.rikkahub.ui.components.ui.StatusDotBox
import me.rerere.rikkahub.ui.components.ui.StatusPill
import me.rerere.rikkahub.ui.components.ui.tint
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.RikkaConfirmDialog
import org.koin.compose.koinInject

/**
 * 工具授权页。
 *
 * 两块内容：
 * 1. 「我很蠢 —— 自动批准一切」开关（YOLO）：打开后所有工具调用不再询问，
 *    HARDLINE 硬拦截仍然生效。打开前必须过一道确认弹窗。
 * 2. 「永久允许」名单：聊天里对单个工具点过「永久允许」的会出现在这里，
 *    可逐条撤销或全部撤销。工作区工具的允许是按工作区存的（不进这张全局表）。
 */
@Composable
fun SettingToolApprovalsPage() {
    val prefs: ToolApprovalPreferences = koinInject()
    val granted by prefs.alwaysAllowFlow.collectAsStateWithLifecycle(initialValue = emptySet())
    val yolo by prefs.globalYoloFlow.collectAsStateWithLifecycle(initialValue = false)
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scope = rememberCoroutineScope()

    var pendingYoloEnable by remember { mutableStateOf(false) }
    val pendingRevoke = remember { ConfirmDialogState<String>() }
    val pendingRevokeAll = remember { ConfirmDialogState<Unit>() }

    if (pendingYoloEnable) {
        AlertDialog(
            onDismissRequest = { pendingYoloEnable = false },
            title = {
                Text(
                    text = stringResource(R.string.setting_page_tool_approvals_yolo_dialog_title),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = { Text(stringResource(R.string.setting_page_tool_approvals_yolo_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingYoloEnable = false
                        scope.launch { prefs.setYolo(true) }
                    },
                ) {
                    Text(
                        text = stringResource(R.string.setting_page_tool_approvals_yolo_dialog_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingYoloEnable = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    RikkaConfirmDialog(
        show = pendingRevoke.isShowing,
        title = stringResource(R.string.setting_page_tool_approvals_revoke_confirm_title),
        confirmText = stringResource(R.string.setting_page_tool_approvals_revoke),
        dismissText = stringResource(R.string.common_cancel),
        onConfirm = {
            val target = pendingRevoke.confirm()
            if (target != null) scope.launch { prefs.revoke(target) }
        },
        onDismiss = { pendingRevoke.dismiss() },
    ) {
        Text(stringResource(R.string.setting_page_tool_approvals_revoke_confirm_message, pendingRevoke.pending.orEmpty()))
    }

    RikkaConfirmDialog(
        show = pendingRevokeAll.isShowing,
        title = stringResource(R.string.setting_page_tool_approvals_revoke_all_confirm_title),
        confirmText = stringResource(R.string.setting_page_tool_approvals_revoke_all),
        dismissText = stringResource(R.string.common_cancel),
        onConfirm = {
            pendingRevokeAll.confirm()
            scope.launch { prefs.revokeAll() }
        },
        onDismiss = { pendingRevokeAll.dismiss() },
    ) {
        Text(stringResource(R.string.setting_page_tool_approvals_revoke_all_confirm_message, granted.size))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_page_tool_approvals)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                AccessHeroCard(
                    icon = HugeIcons.Shield01,
                    title = stringResource(R.string.setting_page_tool_approvals),
                    status = if (yolo) "自动批准中" else "逐项询问",
                    tone = if (yolo) AccessTone.ERROR else AccessTone.OK,
                    subtitle = "永久允许的工具不再弹审批；HARDLINE 硬拦截始终生效",
                    content = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            InfoChip("自动批准", if (yolo) "开" else "关", Modifier.weight(1f))
                            InfoChip("永久允许", granted.size.toString(), Modifier.weight(1f))
                            InfoChip(
                                "硬拦截",
                                "始终开",
                                Modifier.weight(1f),
                            )
                        }
                    },
                )
            }

            item {
                YoloCard(
                    yolo = yolo,
                    onToggle = { wantOn ->
                        if (wantOn) pendingYoloEnable = true
                        else scope.launch { prefs.setYolo(false) }
                    },
                )
            }

            item {
                SettingsGroup(title = stringResource(R.string.setting_page_tool_approvals_header)) {
                    if (granted.isEmpty()) {
                        EmptyGrantCard()
                    } else {
                        granted.sorted().forEach { toolName ->
                            GrantRow(toolName = toolName, onRevoke = { pendingRevoke.request(toolName) })
                        }
                        OutlinedButton(
                            onClick = { pendingRevokeAll.request() },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_page_tool_approvals_revoke_all),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** YOLO 卡：开着是红底警示卡，关着是普通灰卡。 */
@Composable
private fun YoloCard(
    yolo: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    val container = if (yolo) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val onContainer = if (yolo) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val tint = if (yolo) AccessTone.ERROR else AccessTone.OK
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(container)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(tint.tint().copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = HugeIcons.Alert01,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = tint.tint(),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.setting_page_tool_approvals_yolo_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = onContainer,
            )
            Text(
                text = stringResource(
                    if (yolo) R.string.setting_page_tool_approvals_yolo_on else R.string.setting_page_tool_approvals_yolo_off,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = onContainer,
            )
        }
        Switch(
            checked = yolo,
            onCheckedChange = onToggle,
            colors = if (yolo) {
                SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.error,
                    checkedTrackColor = MaterialTheme.colorScheme.error.copy(alpha = 0.3f),
                )
            } else {
                SwitchDefaults.colors()
            },
        )
    }
}

/** 空名单：圆形大图标 + 一行说明。 */
@Composable
private fun EmptyGrantCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(vertical = 28.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = HugeIcons.Shield01,
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                tint = MaterialTheme.colorScheme.outline,
            )
        }
        Text(
            text = stringResource(R.string.setting_page_tool_approvals_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 一条永久允许：圆点 + 工具名（等宽）+ 撤销按钮。 */
@Composable
private fun GrantRow(
    toolName: String,
    onRevoke: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StatusDotBox(tone = AccessTone.OK)
            Text(
                text = toolName,
                style = MaterialTheme.typography.bodyLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusPill(text = "已允许", tone = AccessTone.OK)
            IconButton(onClick = onRevoke) {
                Icon(
                    imageVector = HugeIcons.Cancel01,
                    contentDescription = stringResource(R.string.setting_page_tool_approvals_revoke),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
