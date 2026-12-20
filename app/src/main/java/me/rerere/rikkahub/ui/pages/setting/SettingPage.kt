package me.rerere.rikkahub.ui.pages.setting

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiBrain01
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.Bash
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.Book03
import me.rerere.hugeicons.stroke.Bookshelf01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Clapping01
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.hugeicons.stroke.Database02
import me.rerere.hugeicons.stroke.Earth
import me.rerere.hugeicons.stroke.Fullscreen
import me.rerere.hugeicons.stroke.GitFork
import me.rerere.hugeicons.stroke.GlobalSearch
import me.rerere.hugeicons.stroke.Image02
import me.rerere.hugeicons.stroke.ImageUpload
import me.rerere.hugeicons.stroke.InLove
import me.rerere.hugeicons.stroke.Key01
import me.rerere.hugeicons.stroke.LookTop
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Megaphone01
import me.rerere.hugeicons.stroke.Moon02
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Rocket01
import me.rerere.hugeicons.stroke.ServerStack01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Share04
import me.rerere.hugeicons.stroke.Shield01
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.hugeicons.stroke.Sun01
import me.rerere.hugeicons.stroke.Tiktok
import me.rerere.hugeicons.stroke.WavingHand01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.datastore.isNotConfigured
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.nav.OneUITopAppBar
import me.rerere.rikkahub.ui.components.ui.SettingGroupIcon
import me.rerere.rikkahub.ui.components.ui.SettingGroupInputItem
import me.rerere.rikkahub.ui.components.ui.SettingGroupItem
import me.rerere.rikkahub.ui.components.ui.SettingsGroup
import me.rerere.rikkahub.ui.components.ui.permission.LocalNetworkPermissionCard
import me.rerere.rikkahub.ui.components.ui.permission.NotificationPermissionCard
import me.rerere.rikkahub.ui.components.ui.permission.rememberLocalNetworkPermissionState
import me.rerere.rikkahub.ui.components.ui.permission.rememberNotificationPermissionState
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.hooks.rememberColorMode
import me.rerere.rikkahub.ui.theme.ColorMode
import me.rerere.rikkahub.utils.joinQQGroup
import me.rerere.rikkahub.utils.openUrl
import me.rerere.rikkahub.utils.plus
import me.rerere.rikkahub.utils.writeClipboardText
import me.rerere.ui.icons.DiscordIcon
import me.rerere.ui.icons.TencentQQIcon
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SettingPage(vm: SettingVM = koinViewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val navController = LocalNavController.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val launchCount by vm.launchCount.collectAsStateWithLifecycle()
    val filesManager: FilesManager = koinInject()
    val localNetworkPermission = rememberLocalNetworkPermissionState()
    val notificationPermission = rememberNotificationPermissionState()

    if (!settings.init && launchCount > 100 && (launchCount - settings.sponsorAlertDismissedAt) >= 50) {
        AlertDialog(
            onDismissRequest = {
                vm.updateSettings { it.copy(sponsorAlertDismissedAt = launchCount) }
            },
            icon = { Icon(HugeIcons.WavingHand01, null) },
            title = { Text(stringResource(R.string.setting_page_sponsor_alert_title)) },
            text = { Text(stringResource(R.string.setting_page_sponsor_alert_desc)) },
            confirmButton = {
                Button(onClick = {
                    vm.updateSettings { it.copy(sponsorAlertDismissedAt = launchCount) }
                    navController.navigate(Screen.SettingDonate)
                }) {
                    Text(stringResource(R.string.setting_page_sponsor_alert_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.updateSettings { it.copy(sponsorAlertDismissedAt = launchCount) }
                }) {
                    Text(stringResource(R.string.setting_page_sponsor_alert_dismiss))
                }
            },
        )
    }

    Scaffold(
        topBar = {
            OneUITopAppBar(
                title = stringResource(R.string.settings),
                scrollBehavior = scrollBehavior,
                navigationIcon = { BackButton() },
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = innerPadding + PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (settings.isNotConfigured()) {
                item {
                    ProviderConfigWarningCard(
                        onClick = { navController.navigate(Screen.QuickStart) }
                    )
                }
            }

            if (localNetworkPermission?.allRequiredPermissionsGranted == false) {
                item("localNetworkPermission") {
                    LocalNetworkPermissionCard(permissionState = localNetworkPermission)
                }
            }

            if (notificationPermission?.allRequiredPermissionsGranted == false) {
                item("notificationPermission") {
                    NotificationPermissionCard(permissionState = notificationPermission)
                }
            }

            item("generalSettings") {
                var colorMode by rememberColorMode()
                SettingsGroup(title = stringResource(R.string.setting_page_general_settings)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_color_mode),
                        icon = { SettingGroupIcon(Icons.Rounded.Contrast) },
                        trailing = {
                            ColorModeDropdown(
                                colorMode = colorMode,
                                onSelect = {
                                    colorMode = it
                                    navController.navigate(Screen.Setting) {
                                        popUpTo(Screen.Setting) {
                                            inclusive = true
                                        }
                                    }
                                },
                            )
                        },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_preferences),
                        subtitle = stringResource(R.string.setting_page_preferences_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Tune) },
                        onClick = { navController.navigate(Screen.SettingPreferences) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_assistant),
                        subtitle = stringResource(R.string.setting_page_assistant_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Group) },
                        onClick = { navController.navigate(Screen.Assistant) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_extensions),
                        subtitle = stringResource(R.string.setting_page_extensions_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Extension) },
                        onClick = { navController.navigate(Screen.Extensions) },
                    )
                }
            }

            item("modelServices") {
                SettingsGroup(title = stringResource(R.string.setting_page_model_and_services)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_default_model),
                        subtitle = stringResource(R.string.setting_page_default_model_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.AccountTree) },
                        onClick = { navController.navigate(Screen.SettingModels) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_providers),
                        subtitle = stringResource(R.string.setting_page_providers_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Cloud) },
                        onClick = { navController.navigate(Screen.SettingProvider) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_search_service),
                        subtitle = stringResource(R.string.setting_page_search_service_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Public) },
                        onClick = { navController.navigate(Screen.SettingSearch) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_tts_service),
                        subtitle = stringResource(R.string.setting_page_tts_service_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.RecordVoiceOver) },
                        onClick = { navController.navigate(Screen.SettingSpeech) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_media),
                        subtitle = stringResource(R.string.setting_page_media_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Image) },
                        onClick = { navController.navigate(Screen.SettingMedia) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_mcp),
                        subtitle = stringResource(R.string.setting_page_mcp_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Code) },
                        onClick = { navController.navigate(Screen.SettingMcp) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_web_server),
                        subtitle = stringResource(R.string.setting_page_web_server_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Language) },
                        onClick = { navController.navigate(Screen.SettingWeb) },
                    )
                }
            }

            item("externalTools") {
                SettingsGroup(title = stringResource(R.string.setting_page_external_tools)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_root),
                        subtitle = stringResource(R.string.setting_page_root_desc),
                        icon = { SettingGroupIcon(androidx.compose.ui.res.painterResource(R.drawable.ic_root)) },
                        onClick = { navController.navigate(Screen.SettingRoot) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_shizuku),
                        subtitle = stringResource(R.string.setting_page_shizuku_desc),
                        icon = { SettingGroupIcon(androidx.compose.ui.res.painterResource(R.drawable.ic_shizuku)) },
                        onClick = { navController.navigate(Screen.SettingShizuku) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_termux),
                        subtitle = stringResource(R.string.setting_page_termux_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Terminal) },
                        onClick = { navController.navigate(Screen.SettingTermux) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_virtual_screen),
                        subtitle = stringResource(R.string.setting_page_virtual_screen_desc),
                        icon = {
                            SettingGroupIcon(
                                androidx.compose.ui.res.painterResource(R.drawable.ic_virtual_screen)
                            )
                        },
                        onClick = { navController.navigate(Screen.SettingVirtualScreen) },
                    )
                }
            }

            item("browser") {
                SettingsGroup(title = stringResource(R.string.setting_page_browser_group)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_browser),
                        subtitle = stringResource(R.string.setting_page_browser_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.TravelExplore) },
                        onClick = { navController.navigate(Screen.SettingBrowser) },
                    )
                }
            }

            item("automation") {
                SettingsGroup(title = stringResource(R.string.setting_page_automation)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_scheduled_tasks),
                        subtitle = stringResource(R.string.setting_page_scheduled_tasks_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Schedule) },
                        onClick = { navController.navigate(Screen.SettingScheduledTasks) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_sub_agents),
                        subtitle = stringResource(R.string.setting_page_sub_agents_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Hub) },
                        onClick = { navController.navigate(Screen.SettingSubAgents) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_tool_logs),
                        subtitle = stringResource(R.string.setting_page_tool_logs_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Description) },
                        onClick = { navController.navigate(Screen.ToolLog) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_tool_approvals),
                        subtitle = stringResource(R.string.setting_page_tool_approvals_yolo_off),
                        icon = {
                            SettingGroupIcon(
                                androidx.compose.ui.res.painterResource(R.drawable.ic_auto_approve)
                            )
                        },
                        onClick = { navController.navigate(Screen.SettingToolApprovals) },
                    )
                }
            }

            item("dataSettings") {
                val storageState by produceState(-1 to 0L) {
                    value = filesManager.countChatFiles()
                }
                SettingsGroup(title = stringResource(R.string.setting_page_data_settings)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_data_backup),
                        subtitle = stringResource(R.string.setting_page_data_backup_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.CloudUpload) },
                        onClick = { navController.navigate(Screen.Backup) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_chat_storage),
                        subtitle = if (storageState.first == -1) {
                            stringResource(R.string.calculating)
                        } else {
                            stringResource(
                                R.string.setting_page_chat_storage_desc,
                                storageState.first,
                                storageState.second / 1024 / 1024.0
                            )
                        },
                        icon = { SettingGroupIcon(Icons.Rounded.Storage) },
                        onClick = { navController.navigate(Screen.SettingFiles) },
                    )
                }
            }

            item("aboutSettings") {
                val context = LocalContext.current
                val shareText = stringResource(R.string.setting_page_share_text)
                val share = stringResource(R.string.setting_page_share)
                val noShareApp = stringResource(R.string.setting_page_no_share_app)
                SettingsGroup(title = stringResource(R.string.setting_page_about)) {
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_about),
                        subtitle = stringResource(R.string.setting_page_about_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Info) },
                        trailing = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
                            ) {
                                var showQQGroupSheet by remember { mutableStateOf(false) }
                                IconButton(onClick = { showQQGroupSheet = true }) {
                                    Icon(
                                        imageVector = TencentQQIcon,
                                        contentDescription = "QQ",
                                    )
                                }
                                if (showQQGroupSheet) {
                                    QQGroupBottomSheet(onDismiss = { showQQGroupSheet = false })
                                }
                                IconButton(
                                    onClick = { context.openUrl("https://discord.gg/9weBqxe5c4") }
                                ) {
                                    Icon(
                                        imageVector = DiscordIcon,
                                        contentDescription = "Discord",
                                    )
                                }
                            }
                        },
                        onClick = { navController.navigate(Screen.SettingAbout) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_quick_start),
                        subtitle = stringResource(R.string.setting_page_quick_start_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.RocketLaunch) },
                        onClick = { navController.navigate(Screen.QuickStart) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_documentation),
                        subtitle = stringResource(R.string.setting_page_documentation_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.MenuBook) },
                        onClick = {
                            val docUrl = if (java.util.Locale.getDefault().language == "zh") {
                                "https://docs.rikka-ai.com/zh/introduction"
                            } else {
                                "https://docs.rikka-ai.com/introduction"
                            }
                            context.openUrl(docUrl)
                        },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_request_logs),
                        subtitle = stringResource(R.string.setting_page_request_logs_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.History) },
                        onClick = { navController.navigate(Screen.Log) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_donate),
                        subtitle = stringResource(R.string.setting_page_donate_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Favorite) },
                        onClick = { navController.navigate(Screen.SettingDonate) },
                    )
                    SettingGroupItem(
                        title = stringResource(R.string.setting_page_share),
                        subtitle = stringResource(R.string.setting_page_share_desc),
                        icon = { SettingGroupIcon(Icons.Rounded.Share) },
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND)
                            intent.type = "text/plain"
                            intent.putExtra(Intent.EXTRA_TEXT, shareText)
                            try {
                                context.startActivity(Intent.createChooser(intent, share))
                            } catch (e: ActivityNotFoundException) {
                                Toast.makeText(context, noShareApp, Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorModeDropdown(
    colorMode: ColorMode,
    onSelect: (ColorMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = colorMode.label(),
                    style = MaterialTheme.typography.titleSmall,
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(24.dp),
        ) {
            ColorMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = mode.label(),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun ColorMode.label(): String = when (this) {
    ColorMode.SYSTEM -> stringResource(R.string.setting_page_color_mode_system)
    ColorMode.LIGHT -> stringResource(R.string.setting_page_color_mode_light)
    ColorMode.DARK -> stringResource(R.string.setting_page_color_mode_dark)
}

private fun ColorMode.icon(): ImageVector = when (this) {
    ColorMode.SYSTEM -> HugeIcons.SmartPhone01
    ColorMode.LIGHT -> HugeIcons.Sun01
    ColorMode.DARK -> HugeIcons.Moon02
}

@Composable
private fun ProviderConfigWarningCard(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = HugeIcons.Alert01,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onError,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_page_config_api_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = stringResource(R.string.setting_page_config_api_desc),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onClick,
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(
                    text = stringResource(R.string.setting_page_config),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

private data class QQGroup(
    val name: String,
    val key: String? = null,
    val number: String? = null,
    val icon: ImageVector = TencentQQIcon,
)

private val QQ_GROUPS = listOf(
    QQGroup("RikkaHub 一群", "4POE46u9e_zoy1TkNfWdCvueR9CKFJdk"),
    QQGroup("RikkaHub 二群", "Qsm0whzbPsm1UyNpR683ulLyMZ2Pqrw0"),
    QQGroup("RikkaHub 三群", "Qc9oP-9tXioZeQEvEvI2_owWtBAIx3lS"),
    QQGroup("抖音一群", number = "569655479852", icon = HugeIcons.Tiktok),
)

@Composable
private fun QQGroupBottomSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QQ_GROUPS.forEach { group ->
                ListItem(
                    onClick = {
                        if (group.number != null) {
                            context.writeClipboardText(group.number)
                            Toast.makeText(context, "群号已复制", Toast.LENGTH_SHORT).show()
                        } else {
                            context.joinQQGroup(group.key)
                        }
                        onDismiss()
                    },
                    supportingContent = group.number?.let { number ->
                        { Text(number) }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = group.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    },
                ) {
                    Text(group.name)
                }
            }
        }
    }
}
