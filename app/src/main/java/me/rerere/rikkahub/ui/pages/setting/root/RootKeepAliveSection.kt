package me.rerere.rikkahub.ui.pages.setting.root

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.pty.RootPtySessionRegistry
import me.rerere.rikkahub.data.root.RootDiagnostics
import me.rerere.rikkahub.data.root.RootDiagnostics.PhantomLimitState
import me.rerere.rikkahub.data.root.RootDiagnostics.PhantomLimitStatus
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.SettingsGroup
import me.rerere.rikkahub.ui.components.ui.StatusDotBox
import me.rerere.rikkahub.ui.components.ui.StatusPill
import me.rerere.rikkahub.ui.components.ui.tint
import org.koin.compose.koinInject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Root 页的保活与诊断区。
 *
 * 真正的保活是 RootPtyForegroundService + WakeLock；这里只提供服务状态之外的系统配置入口：
 * 电池优化豁免、OEM 自启动页、Android 12 Phantom Process 限制，以及最近 5 条 root 审计。
 */
@Composable
fun RootKeepAliveSection(rootAvailable: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var batteryExempt by remember { mutableStateOf(RootDiagnostics.isIgnoringBatteryOptimizations(context)) }
    var phantom by remember { mutableStateOf(PhantomLimitCache.status) }
    var phantomBusy by remember { mutableStateOf(false) }
    var phantomMessage by remember { mutableStateOf<String?>(null) }
    val romLabel = remember { RootDiagnostics.romLabel() }
    val registry: RootPtySessionRegistry = koinInject()
    val auditEntries by registry.auditLog.entries.collectAsStateWithLifecycle()
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        batteryExempt = RootDiagnostics.isIgnoringBatteryOptimizations(context)
    }

    // 同 Root 探测：第一次进页面查一次，之后直接用缓存；点「查询」/「解除」会刷新缓存
    LaunchedEffect(rootAvailable) {
        if (rootAvailable && !PhantomLimitCache.queried) {
            phantomBusy = true
            val status = withContext(Dispatchers.IO) { RootDiagnostics.queryPhantomLimit() }
            PhantomLimitCache.status = status
            PhantomLimitCache.queried = true
            phantom = status
            phantomBusy = false
        }
    }

    SettingsGroup(title = stringResource(R.string.setting_root_keepalive_title)) {
        // ── 电池优化 ──
        KeepAliveRow(
            title = if (batteryExempt) {
                stringResource(R.string.setting_root_battery_exempt)
            } else {
                stringResource(R.string.setting_root_battery_not_exempt)
            },
            subtitle = null,
            tone = if (batteryExempt) AccessTone.OK else AccessTone.WARN,
            pill = if (batteryExempt) "已豁免" else "未豁免",
            onClick = {
                if (!batteryExempt) {
                    RootDiagnostics.requestIgnoreBatteryOptimizations(context)
                } else {
                    RootDiagnostics.openAppDetails(context)
                }
            },
        )

        // ── OEM 自启动页 ──
        if (romLabel != null) {
            KeepAliveRow(
                title = stringResource(R.string.setting_root_oem_autostart, romLabel),
                subtitle = "被杀后台后让服务能自己起来",
                tone = AccessTone.BUSY,
                pill = "去设置",
                onClick = { RootDiagnostics.openAutostartSettings(context) },
            )
        }

        if (rootAvailable) {
            // ── Phantom Process 限制 ──
            val phantomTone = when (phantom?.state) {
                PhantomLimitState.REMOVED -> AccessTone.OK
                PhantomLimitState.ACTIVE -> AccessTone.WARN
                PhantomLimitState.UNAVAILABLE -> AccessTone.ERROR
                PhantomLimitState.UNSUPPORTED -> AccessTone.OFF
                null -> AccessTone.BUSY
            }
            val phantomLabel = when (phantom?.state) {
                PhantomLimitState.REMOVED -> "已解除"
                PhantomLimitState.ACTIVE -> "限制中"
                PhantomLimitState.UNAVAILABLE -> "不可用"
                PhantomLimitState.UNSUPPORTED -> "不支持"
                null -> if (phantomBusy) "查询中…" else "未查询"
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatusDotBox(tone = phantomTone)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_root_phantom_query),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(
                                    when (phantom?.state) {
                                        PhantomLimitState.REMOVED -> R.string.setting_root_phantom_removed
                                        PhantomLimitState.ACTIVE -> R.string.setting_root_phantom_active
                                        PhantomLimitState.UNSUPPORTED -> R.string.setting_root_phantom_unsupported
                                        PhantomLimitState.UNAVAILABLE -> R.string.setting_root_phantom_unavailable
                                        null -> R.string.setting_root_phantom_query
                                    }
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(text = phantomLabel, tone = phantomTone)
                    }

                    phantom?.details?.takeIf { it.isNotBlank() }?.let { details ->
                        Text(
                            text = details,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    phantomMessage?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (!phantomBusy) {
                                    scope.launch {
                                        phantomBusy = true
                                        phantomMessage = null
                                        val status = withContext(Dispatchers.IO) { RootDiagnostics.queryPhantomLimit() }
                                        PhantomLimitCache.status = status
                                        PhantomLimitCache.queried = true
                                        phantom = status
                                        phantomBusy = false
                                    }
                                }
                            },
                            enabled = !phantomBusy,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.setting_root_phantom_query))
                        }
                        Button(
                            onClick = {
                                if (!phantomBusy) {
                                    scope.launch {
                                        phantomBusy = true
                                        phantomMessage = null
                                        val ok = withContext(Dispatchers.IO) { RootDiagnostics.removePhantomLimit() }
                                        val status = withContext(Dispatchers.IO) { RootDiagnostics.queryPhantomLimit() }
                                        PhantomLimitCache.status = status
                                        PhantomLimitCache.queried = true
                                        phantom = status
                                        phantomBusy = false
                                        if (!ok) {
                                            phantomMessage = context.getString(R.string.setting_root_phantom_failed)
                                        }
                                    }
                                }
                            },
                            enabled = !phantomBusy && phantom?.state != PhantomLimitState.REMOVED &&
                                phantom?.state != PhantomLimitState.UNSUPPORTED,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (phantomBusy) stringResource(R.string.setting_root_phantom_busy)
                                else stringResource(R.string.setting_root_phantom_remove)
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.setting_root_phantom_adb_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = RootDiagnostics.PHANTOM_ADB_COMMAND,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            // ── 审计日志：终端样式的黑框 ──
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = HugeIcons.ComputerTerminal01,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.setting_root_audit_title),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (auditEntries.isNotEmpty()) {
                            TextButton(onClick = { scope.launch { registry.auditLog.clear() } }) {
                                Text(stringResource(R.string.setting_root_audit_clear))
                            }
                        }
                    }
                    if (auditEntries.isEmpty()) {
                        Text(
                            text = "还没有记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            auditEntries.takeLast(5).forEach { entry ->
                                Text(
                                    text = "${timeFormat.format(Date(entry.timestampMillis))}  ${entry.action}  " +
                                        "${entry.sessionId}  ${entry.detail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 保活区的一行：圆点 + 标题/说明 + 状态胶囊。 */
@Composable
private fun KeepAliveRow(
    title: String,
    subtitle: String?,
    tone: AccessTone,
    pill: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusDotBox(tone = tone)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StatusPill(text = pill, tone = tone)
        }
    }
}

/** Phantom 限制查询结果的进程级缓存（第一次进 Root 页查一次，之后复用）。 */
private object PhantomLimitCache {
    @Volatile
    var queried: Boolean = false

    @Volatile
    var status: PhantomLimitStatus? = null
}
