package me.rerere.rikkahub.ui.pages.setting.shizuku

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.rerere.rikkahub.R
import me.rerere.rikkahub.shizuku.ShizukuManager
import me.rerere.rikkahub.shizuku.ShizukuStatus
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AccessHeroCard
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.SettingsGroup
import me.rerere.rikkahub.ui.components.ui.StepStatusRow
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import rikka.shizuku.Shizuku

// `moe.shizuku.manager` is only the Java namespace / permission prefix, never an installed
// package; the real application id is `moe.shizuku.privileged.api` (verified with
// `pm list packages`).
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private const val SHIZUKU_RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest"

/**
 * Settings -> Shizuku. Mirrors the Termux settings page's structure: a status section with
 * tap actions (app installed, service running, permission granted), then a help section.
 * The permission is only ever requested from the explicit tap here, never at app start or
 * on first chat.
 */
@Composable
fun SettingShizukuPage() {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val toaster = LocalToaster.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var status by remember { mutableStateOf(ShizukuManager.status(ctx)) }
    fun refresh() {
        status = ShizukuManager.status(ctx)
    }

    // Live updates: binder appearing/dying, plus the async result of a permission request.
    DisposableEffect(Unit) {
        val binderReceived = Shizuku.OnBinderReceivedListener { refresh() }
        val binderDead = Shizuku.OnBinderDeadListener { refresh() }
        val permissionResult = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            refresh()
            val granted = grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED
            toaster.show(
                resources.getString(
                    if (granted) R.string.setting_shizuku_toast_permission_granted
                    else R.string.setting_shizuku_toast_permission_denied
                ),
                type = if (granted) ToastType.Success else ToastType.Error,
            )
        }
        ShizukuManager.addBinderReceivedListener(binderReceived)
        ShizukuManager.addBinderDeadListener(binderDead)
        ShizukuManager.addRequestPermissionResultListener(permissionResult)
        onDispose {
            ShizukuManager.removeBinderReceivedListener(binderReceived)
            ShizukuManager.removeBinderDeadListener(binderDead)
            ShizukuManager.removeRequestPermissionResultListener(permissionResult)
        }
    }

    // Re-check on resume so returning from the Shizuku app (installed / service started)
    // updates the rows immediately.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setting_shizuku_title)) },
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
            val appInstalled = status != ShizukuStatus.NOT_INSTALLED
            val serviceRunning = status == ShizukuStatus.PERMISSION_DENIED || status == ShizukuStatus.READY
            val permissionGranted = status == ShizukuStatus.READY
            val tone = when {
                permissionGranted -> AccessTone.OK
                appInstalled -> AccessTone.WARN
                else -> AccessTone.ERROR
            }
            AccessHeroCard(
                icon = Icons.Rounded.Terminal,
                title = stringResource(R.string.setting_shizuku_title),
                status = when (status) {
                    ShizukuStatus.READY -> "已就绪"
                    ShizukuStatus.PERMISSION_DENIED -> "等待授权"
                    ShizukuStatus.NOT_RUNNING -> "服务未运行"
                    ShizukuStatus.NOT_INSTALLED -> "未安装"
                },
                tone = tone,
                subtitle = "以 shell（adb）身份执行系统命令，不需要 root",
                content = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoChip("应用", if (appInstalled) "已安装" else "未安装", Modifier.weight(1f))
                        InfoChip("服务", if (serviceRunning) "运行中" else "未运行", Modifier.weight(1f))
                        InfoChip("授权", if (permissionGranted) "已授予" else "未授予", Modifier.weight(1f))
                    }
                },
            )

            SettingsGroup(title = stringResource(R.string.setting_shizuku_section_status)) {
                StepStatusRow(
                    index = 1,
                    title = stringResource(R.string.setting_shizuku_status_app),
                    subtitle = if (appInstalled) {
                        stringResource(R.string.setting_shizuku_status_app_installed)
                    } else {
                        stringResource(R.string.setting_shizuku_status_app_missing)
                    },
                    done = appInstalled,
                    tone = if (appInstalled) AccessTone.OK else AccessTone.ERROR,
                    onClick = {
                        runCatching {
                            val launchIntent = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
                            ctx.startActivity(
                                launchIntent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    ?: Intent(Intent.ACTION_VIEW).apply {
                                        data = Uri.parse(SHIZUKU_RELEASES_URL)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                            )
                        }
                    },
                )
                StepStatusRow(
                    index = 2,
                    title = stringResource(R.string.setting_shizuku_status_service),
                    subtitle = if (serviceRunning) {
                        stringResource(R.string.setting_shizuku_status_service_running)
                    } else {
                        stringResource(R.string.setting_shizuku_status_service_not_running)
                    },
                    done = serviceRunning,
                    tone = if (serviceRunning) AccessTone.OK else AccessTone.ERROR,
                )
                StepStatusRow(
                    index = 3,
                    title = stringResource(R.string.setting_shizuku_status_permission),
                    subtitle = if (permissionGranted) {
                        stringResource(R.string.setting_shizuku_status_permission_granted)
                    } else {
                        stringResource(R.string.setting_shizuku_status_permission_missing)
                    },
                    done = permissionGranted,
                    tone = if (permissionGranted) AccessTone.OK else AccessTone.WARN,
                    onClick = {
                        if (!serviceRunning) {
                            toaster.show(
                                resources.getString(R.string.setting_shizuku_toast_service_not_running),
                                type = ToastType.Error,
                            )
                        } else {
                            ShizukuManager.requestPermission()
                        }
                    },
                )
            }

            CardGroup(
                title = { Text(stringResource(R.string.setting_shizuku_section_help)) },
            ) {
                item(
                    headlineContent = { Text(stringResource(R.string.setting_shizuku_help_title)) },
                    supportingContent = { Text(stringResource(R.string.setting_shizuku_help_body)) },
                )
            }
        }
    }
}
