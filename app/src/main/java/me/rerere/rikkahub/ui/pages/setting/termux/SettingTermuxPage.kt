package me.rerere.rikkahub.ui.pages.setting.termux

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Copy01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.local.PermissionHelper
import me.rerere.rikkahub.data.ai.tools.local.TermuxIntegration
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AccessHeroCard
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.SettingsGroup
import me.rerere.rikkahub.ui.components.ui.StatusDotBox
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.context.rememberSafeLauncherForActivityResult
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel

/**
 * Settings -> Termux. Four sections:
 *
 *  1. Status — integration indicators with tap actions (Termux installed, RUN_COMMAND
 *     permission request, Open Termux, verify smoke test).
 *  2. Help — setup instructions for allow-external-apps=true, with a copy button for
 *     the two shell lines. Kept next to Status so the flow reads top-down.
 *  3. Timeouts — command timeout, per-turn budget (all tools), verify smoke-test timeout.
 *  4. Defaults & limits — working directory, stdout/stderr caps, apt-wrap toggle.
 */
/**
 * The two shell lines that enable Termux allow-external-apps. Copied to the clipboard by
 * the help card's copy button and by the RUN_COMMAND permission-grant flow, so the user
 * can paste them in Termux without typing.
 */
private const val TERMUX_SETUP_COMMANDS =
    "mkdir -p ~/.termux\necho 'allow-external-apps=true' >> ~/.termux/termux.properties"

/** Label for the clipboard entry carrying the setup commands. Not user-visible text. */
private const val TERMUX_CLIPBOARD_TAG = "termux-setup"

/** Termux 官方发布页，没装的时候点授权行带用户去这里。 */
private const val TERMUX_RELEASES_URL = "https://github.com/termux/termux-app/releases"

/** Copy the allow-external-apps setup commands to the system clipboard. */
private fun copyTermuxSetupCommands(context: Context) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(TERMUX_CLIPBOARD_TAG, TERMUX_SETUP_COMMANDS))
}

@Composable
fun SettingTermuxPage(vm: SettingTermuxViewModel = koinViewModel()) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val config by vm.config.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    // State-backed so the UI refreshes after permission grants or verify actions.
    var integrationState by remember { mutableStateOf(TermuxIntegration.State.NOT_INSTALLED) }
    var lastVerifiedOk by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        integrationState = TermuxIntegration.state(ctx)
        lastVerifiedOk = TermuxIntegration.lastVerifiedOkAtMs > 0L
    }

    // Runtime-permission launcher for RUN_COMMAND, mirroring the PermissionedSwitch flow
    // on the assistant Local-tools page. If Termux is not installed the request no-ops.
    val runCommandPermLauncher =
        rememberSafeLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) { results ->
            val denied = results.filter { !it.value }.keys
            if (denied.isEmpty()) {
                integrationState = TermuxIntegration.state(ctx)
                // Permission granted: copy the setup commands so the user can paste
                // them in Termux right away. The help card's manual copy button stays
                // as a fallback in case this automatic copy is blocked or dismissed.
                copyTermuxSetupCommands(ctx)
                toaster.show(resources.getString(R.string.setting_termux_toast_permission_granted_copied), type = ToastType.Success)
            } else {
                toaster.show(resources.getString(R.string.setting_termux_status_permission_missing), type = ToastType.Error)
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_termux_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val appInstalled = integrationState != TermuxIntegration.State.NOT_INSTALLED
            val hasPermission = integrationState == TermuxIntegration.State.READY
            val heroTone = when {
                hasPermission && lastVerifiedOk -> AccessTone.OK
                appInstalled -> AccessTone.WARN
                else -> AccessTone.ERROR
            }
            AccessHeroCard(
                icon = Icons.Rounded.Terminal,
                title = stringResource(R.string.setting_termux_title),
                status = when {
                    !appInstalled -> "未安装"
                    !hasPermission -> "待授权"
                    lastVerifiedOk -> "已验证可用"
                    else -> "已就绪，待验证"
                },
                tone = heroTone,
                subtitle = "通过 Termux 执行命令、开 tmux 持久会话",
                content = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoChip("应用", if (appInstalled) "已安装" else "未安装", Modifier.weight(1f))
                        InfoChip("权限", if (hasPermission) "已授予" else "未授予", Modifier.weight(1f))
                        InfoChip("验证", if (lastVerifiedOk) "通过" else "未验证", Modifier.weight(1f))
                    }
                },
            )

            // Section 1: Status
            CardGroup(
                title = { Text(stringResource(R.string.setting_termux_section_status)) },
            ) {

                item(
                    onClick = {
                        // Tap: launch Termux if installed, else open GitHub releases page.
                        if (appInstalled) {
                            runCatching {
                                ctx.startActivity(
                                    ctx.packageManager
                                        .getLaunchIntentForPackage("com.termux")
                                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ?: Intent(Intent.ACTION_VIEW).apply {
                                            data =
                                                android.net.Uri.parse("https://github.com/termux/termux-app/releases")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                )
                            }
                        } else {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW).apply {
                                        data = android.net.Uri.parse("https://github.com/termux/termux-app/releases")
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    },
                                )
                            }
                        }
                    },
                    headlineContent = { Text(stringResource(R.string.setting_termux_status_app)) },
                    supportingContent = {
                        Text(
                            if (appInstalled) {
                                stringResource(R.string.setting_termux_status_app_installed)
                            } else {
                                stringResource(R.string.setting_termux_status_app_missing)
                            },
                        )
                    },
                    leadingContent = {
                        StatusDotBox(tone = if (appInstalled) AccessTone.OK else AccessTone.ERROR)
                    },
                )
                item(
                    onClick = {
                        // 点授权这一行分三种情况，不能一律 requestPermissions：
                        //
                        // ① Termux 没装 —— 它声明的 com.termux.permission.RUN_COMMAND
                        //    在这台设备上根本不存在，requestPermissions 会立刻回调
                        //    denied、系统不弹框。用户看到的就是「点了没反应，再点还是
                        //    让我点」。这种情况该带他去装 Termux。
                        //
                        // ② 装了且已授权 —— 直接提示，不重复申请。
                        //
                        // ③ 装了没授权 —— 正常申请，这时系统会弹框。
                        val perms = listOf("com.termux.permission.RUN_COMMAND")
                        when {
                            TermuxIntegration.state(ctx) == TermuxIntegration.State.NOT_INSTALLED -> {
                                toaster.show(
                                    resources.getString(R.string.setting_termux_status_app_missing),
                                    type = ToastType.Error,
                                )
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(TERMUX_RELEASES_URL))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                            PermissionHelper.hasRuntime(ctx, perms) -> {
                                toaster.show(
                                    resources.getString(R.string.setting_termux_toast_permission_granted),
                                    type = ToastType.Success,
                                )
                            }
                            else -> runCommandPermLauncher.launch(perms.toTypedArray())
                        }
                    },
                    headlineContent = { Text(stringResource(R.string.setting_termux_status_permission)) },
                    supportingContent = {
                        Text(
                            if (hasPermission) {
                                stringResource(R.string.setting_termux_status_permission_granted)
                            } else {
                                stringResource(R.string.setting_termux_status_permission_missing)
                            },
                        )
                    },
                    leadingContent = {
                        StatusDotBox(tone = if (hasPermission) AccessTone.OK else AccessTone.ERROR)
                    },
                )
                item(
                    onClick = {
                        // Always-tappable: fire the launch Intent to com.termux.
                        runCatching {
                            ctx.packageManager
                                .getLaunchIntentForPackage("com.termux")
                                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                ?.let { ctx.startActivity(it) }
                        }
                    },
                    headlineContent = { Text(stringResource(R.string.setting_termux_status_open)) },
                    supportingContent = { Text(stringResource(R.string.setting_termux_status_open_desc)) },
                )
                item(
                    onClick = {
                        // Re-run smoke test on tap.
                        scope.launch {
                            val result = TermuxIntegration.verify(ctx, timeoutMs = config.verifyTimeoutMs)
                            if (result == TermuxIntegration.VerifyResult.Ok) {
                                TermuxIntegration.markVerifiedOk()
                            }
                            lastVerifiedOk = TermuxIntegration.lastVerifiedOkAtMs > 0L
                            integrationState = TermuxIntegration.state(ctx)
                            val msg =
                                when (result) {
                                    TermuxIntegration.VerifyResult.Ok -> {
                                        resources.getString(R.string.setting_termux_verify_ok)
                                    }

                                    TermuxIntegration.VerifyResult.NotInstalled -> {
                                        resources.getString(
                                            R.string.setting_termux_verify_not_installed,
                                        )
                                    }

                                    TermuxIntegration.VerifyResult.NoPermission -> {
                                        resources.getString(
                                            R.string.setting_termux_verify_no_permission,
                                        )
                                    }

                                    TermuxIntegration.VerifyResult.AllowExternalAppsMissing -> {
                                        resources.getString(
                                            R.string.setting_termux_verify_allow_external_apps,
                                        )
                                    }

                                    is TermuxIntegration.VerifyResult.UnexpectedOutput -> {
                                        resources.getString(
                                            R.string.setting_termux_verify_unexpected_output,
                                        )
                                    }

                                    is TermuxIntegration.VerifyResult.OtherError -> {
                                        resources.getString(
                                            R.string.setting_termux_verify_other_error,
                                            result.message,
                                        )
                                    }
                                }
                            val type =
                                if (result ==
                                    TermuxIntegration.VerifyResult.Ok
                                ) {
                                    ToastType.Success
                                } else {
                                    ToastType.Error
                                }
                            toaster.show(msg, type = type)
                        }
                    },
                    headlineContent = { Text(stringResource(R.string.setting_termux_status_verify)) },
                    supportingContent = {
                        Text(
                            if (lastVerifiedOk) {
                                stringResource(R.string.setting_termux_status_verify_ok)
                            } else {
                                stringResource(R.string.setting_termux_status_verify_unknown)
                            },
                        )
                    },
                    leadingContent = {
                        StatusDotBox(
                            tone = when {
                                lastVerifiedOk -> AccessTone.OK
                                integrationState == TermuxIntegration.State.READY -> AccessTone.WARN
                                else -> AccessTone.ERROR
                            },
                        )
                    },
                )
            }

            // Section 2: Help
            SettingsGroup(title = stringResource(R.string.setting_termux_section_help)) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.setting_termux_help_allow_external_apps_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.setting_termux_help_allow_external_apps_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                copyTermuxSetupCommands(ctx)
                                toaster.show(
                                    resources.getString(R.string.setting_termux_toast_commands_copied),
                                    type = ToastType.Success,
                                )
                            },
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.Copy01,
                                contentDescription = stringResource(R.string.setting_termux_help_copy_commands),
                            )
                        }
                    }
                }
            }

            // Section 3: Timeouts
            SettingsGroup(title = stringResource(R.string.setting_termux_section_timeouts)) {
                TermuxValueRow(
                    title = stringResource(R.string.setting_termux_command_timeout),
                    subtitle = stringResource(R.string.setting_termux_command_timeout_desc),
                ) {
                    TimeoutInput(
                        currentValue = config.commandTimeoutMs / 1_000L,
                        unitLabel = stringResource(R.string.setting_termux_unit_seconds),
                        onCommit = vm::setCommandTimeoutSeconds,
                    )
                }
                TermuxValueRow(
                    title = stringResource(R.string.setting_termux_verify_timeout),
                    subtitle = stringResource(R.string.setting_termux_verify_timeout_desc),
                ) {
                    TimeoutInput(
                        currentValue = config.verifyTimeoutMs / 1_000L,
                        unitLabel = stringResource(R.string.setting_termux_unit_seconds),
                        onCommit = vm::setVerifyTimeoutSeconds,
                    )
                }
            }

            // Section 4: Defaults & limits
            SettingsGroup(title = stringResource(R.string.setting_termux_section_defaults)) {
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
                        Text(
                            text = stringResource(R.string.setting_termux_working_dir),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        WorkingDirInput(
                            currentValue = config.defaultWorkingDir,
                            onCommit = vm::setDefaultWorkingDir,
                        )
                    }
                }
                TermuxValueRow(
                    title = stringResource(R.string.setting_termux_max_stdout),
                    subtitle = stringResource(R.string.setting_termux_max_stdout_desc),
                ) {
                    TimeoutInput(
                        currentValue = config.maxStdoutBytes.toLong(),
                        unitLabel = stringResource(R.string.setting_termux_unit_bytes),
                        onCommit = { vm.setMaxStdoutBytes(it.toInt()) },
                    )
                }
                TermuxValueRow(
                    title = stringResource(R.string.setting_termux_max_stderr),
                    subtitle = stringResource(R.string.setting_termux_max_stderr_desc),
                ) {
                    TimeoutInput(
                        currentValue = config.maxStderrBytes.toLong(),
                        unitLabel = stringResource(R.string.setting_termux_unit_bytes),
                        onCommit = { vm.setMaxStderrBytes(it.toInt()) },
                    )
                }
                TermuxValueRow(
                    title = stringResource(R.string.setting_termux_apt_wrap),
                    subtitle = stringResource(R.string.setting_termux_apt_wrap_desc),
                ) {
                    Switch(
                        checked = config.aptWrapEnabled,
                        onCheckedChange = vm::setAptWrapEnabled,
                    )
                }
            }
        }
    }
}

/** 参数行：24dp 卡片 + 左标题/说明 + 右侧输入或开关。 */
@Composable
private fun TermuxValueRow(
    title: String,
    subtitle: String?,
    trailing: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
            trailing()
        }
    }
}

/**
 * Compact numeric input for a timeout/cap row's trailing slot. Mirrors [TimeoutInput] in
 * [me.rerere.rikkahub.ui.pages.setting.browser.SettingBrowserPage] in shape, but uses
 * .take(6) instead of .take(4) to accommodate the 5-digit stdout/stderr byte caps.
 */
@Composable
private fun TimeoutInput(
    currentValue: Long,
    unitLabel: String,
    onCommit: (Long) -> Unit,
) {
    var text by remember(currentValue) { mutableStateOf(currentValue.toString()) }

    OutlinedTextField(
        value = text,
        onValueChange = { new -> text = new.filter { it.isDigit() }.take(6) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        suffix = { Text(unitLabel, style = MaterialTheme.typography.bodySmall) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier =
            Modifier
                .width(136.dp)
                .onFocusChanged { focus ->
                    if (!focus.isFocused) {
                        val parsed = text.toLongOrNull()
                        if (parsed != null && parsed != currentValue) {
                            onCommit(parsed)
                        } else {
                            text = currentValue.toString()
                        }
                    }
                },
    )
}

/**
 * Single-line text field for the working directory setting. Commits on focus loss, same
 * pattern as [TimeoutInput]. An empty submit restores the current value.
 */
@Composable
private fun WorkingDirInput(
    currentValue: String,
    onCommit: (String) -> Unit,
) {
    var text by remember(currentValue) { mutableStateOf(currentValue) }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        textStyle = MaterialTheme.typography.bodySmall,
        modifier =
            Modifier
                .fillMaxWidth()
                .onFocusChanged { focus ->
                    if (!focus.isFocused) {
                        if (text != currentValue && text.isNotBlank()) {
                            onCommit(text)
                        } else {
                            text = currentValue
                        }
                    }
                },
    )
}
