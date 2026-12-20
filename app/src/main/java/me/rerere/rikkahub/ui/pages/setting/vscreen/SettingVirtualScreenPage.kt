package me.rerere.rikkahub.ui.pages.setting.vscreen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.SmartPhone01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.vscreen.VirtualScreenManager
import me.rerere.rikkahub.data.vscreen.VirtualScreenOverlay
import me.rerere.rikkahub.data.vscreen.VscreenBackend
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.AccessTone
import me.rerere.rikkahub.ui.components.ui.InfoChip
import me.rerere.rikkahub.ui.components.ui.StatusPill
import me.rerere.rikkahub.ui.components.ui.tint
import me.rerere.rikkahub.ui.components.vscreen.VscreenPreview
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors

/**
 * 虚拟屏幕控制台。
 *
 * 视觉主体是**屏幕本身**：H.264 硬件流直出到 TextureView 的实时画面，放在状态色渐变
 * 舞台框里（运行=绿、未运行=红）；下面是状态胶囊 + 数据芯片，再往下参数卡 / 操作卡分开。
 */
@Composable
fun SettingVirtualScreenPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = LocalNavController.current
    val state by VirtualScreenManager.state.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var busy by remember { mutableStateOf(false) }
    var widthText by rememberSaveable { mutableStateOf("1080") }
    var heightText by rememberSaveable { mutableStateOf("1920") }
    var fpsText by rememberSaveable { mutableStateOf("30") }
    var qualityText by rememberSaveable { mutableStateOf("80") }
    var mirror by rememberSaveable { mutableStateOf(false) }
    var backendName by rememberSaveable {
        mutableStateOf((VirtualScreenManager.preferredBackend(context) ?: VscreenBackend.SHIZUKU).name)
    }
    var packageInput by rememberSaveable { mutableStateOf("") }
    var launchMessage by remember { mutableStateOf<String?>(null) }
    var overlayShowing by remember { mutableStateOf(VirtualScreenOverlay.isShowing()) }
    var overlayHint by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (VirtualScreenManager.preferredBackend(context) == null) {
            VirtualScreenManager.setPreferredBackend(context, VscreenBackend.SHIZUKU)
        }
        if (!VirtualScreenManager.state.value.running) {
            VirtualScreenManager.restore(context)
        }
    }

    val tone = when {
        state.starting -> AccessTone.BUSY
        state.running -> AccessTone.OK
        else -> AccessTone.ERROR
    }
    val statusLabel = when {
        state.starting -> stringResource(R.string.setting_virtual_screen_starting)
        state.running -> stringResource(R.string.setting_virtual_screen_running)
        else -> stringResource(R.string.setting_virtual_screen_stopped)
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.setting_virtual_screen_title)) },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ── ① 舞台：渐变框 + 硬解实时画面 ────────────────────────
            ScreenStage(state = state, tone = tone, statusLabel = statusLabel)

            // ── ② 状态胶囊 + 数据芯片 ─────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusPill(text = statusLabel, tone = tone)
                if (state.running) {
                    InfoChip(
                        "后端",
                        when (state.backend) {
                            VscreenBackend.SHIZUKU -> "Shizuku"
                            VscreenBackend.ROOT -> "root"
                            null -> "—"
                        },
                        Modifier.weight(1f),
                    )
                    InfoChip("display", state.displayId.toString(), Modifier.weight(1f))
                    InfoChip("尺寸", "${state.width}×${state.height}", Modifier.weight(1f))
                }
            }
            state.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (!state.running) {
                // ── ③ 未运行：参数卡 + 启动 ────────────────────────────
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "启动参数",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = widthText,
                            onValueChange = { widthText = it.filter { c -> c.isDigit() } },
                            label = { Text("W") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it.filter { c -> c.isDigit() } },
                            label = { Text("H") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = fpsText,
                            onValueChange = { fpsText = it.filter { c -> c.isDigit() } },
                            label = { Text(stringResource(R.string.setting_virtual_screen_fps)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = qualityText,
                            onValueChange = { qualityText = it.filter { c -> c.isDigit() } },
                            label = { Text(stringResource(R.string.setting_virtual_screen_quality)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = stringResource(R.string.setting_virtual_screen_fps_hint) + " · " +
                            stringResource(R.string.setting_virtual_screen_quality_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.setting_virtual_screen_backend_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = backendName == VscreenBackend.SHIZUKU.name,
                                onClick = {
                                    backendName = VscreenBackend.SHIZUKU.name
                                    VirtualScreenManager.setPreferredBackend(context, VscreenBackend.SHIZUKU)
                                },
                                label = {
                                    Text(stringResource(R.string.setting_virtual_screen_backend_shizuku))
                                },
                            )
                            FilterChip(
                                selected = backendName == VscreenBackend.ROOT.name,
                                onClick = {
                                    backendName = VscreenBackend.ROOT.name
                                    VirtualScreenManager.setPreferredBackend(context, VscreenBackend.ROOT)
                                },
                                label = {
                                    Text(stringResource(R.string.setting_virtual_screen_backend_root))
                                },
                            )
                        }
                        Text(
                            text = stringResource(R.string.setting_virtual_screen_backend_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.setting_virtual_screen_mirror),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.setting_virtual_screen_mirror_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = mirror, onCheckedChange = { mirror = it })
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                VirtualScreenManager.start(
                                    context = context,
                                    width = widthText.toIntOrNull()?.coerceIn(240, 2160) ?: 1080,
                                    height = heightText.toIntOrNull()?.coerceIn(240, 2160) ?: 1920,
                                    mirror = mirror,
                                    fps = fpsText.toIntOrNull()?.coerceIn(1, 60) ?: 30,
                                    quality = qualityText.toIntOrNull()?.coerceIn(10, 100) ?: 80,
                                    backend = VscreenBackend.entries.firstOrNull { it.name == backendName }
                                        ?: VscreenBackend.SHIZUKU,
                                )
                                busy = false
                            }
                        },
                        enabled = !busy && !state.starting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(
                            text = if (state.starting) {
                                stringResource(R.string.setting_virtual_screen_starting)
                            } else {
                                stringResource(R.string.setting_virtual_screen_start)
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else {
                // ── ③ 已运行：操作卡 ───────────────────────────────────
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = { navController.navigate(Screen.VirtualScreenWindow) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) { Text(stringResource(R.string.setting_virtual_screen_window_short)) }

                        FilledTonalButton(
                            onClick = {
                                if (!VirtualScreenOverlay.ensurePermission(context)) {
                                    overlayHint = "已跳转到授权页，允许「显示在其他应用上层」后回来再点一次"
                                } else if (VirtualScreenOverlay.isShowing()) {
                                    VirtualScreenOverlay.hide()
                                    overlayShowing = false
                                } else {
                                    VirtualScreenOverlay.show(context)
                                    overlayShowing = VirtualScreenOverlay.isShowing()
                                    overlayHint = if (overlayShowing) {
                                        "悬浮小船：拖顶部移动 · 右下角缩放 · 点把手折叠 · ✕ 只关悬浮窗"
                                    } else {
                                        "打开失败"
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) { Text(stringResource(R.string.setting_virtual_screen_overlay_short)) }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                busy = true
                                VirtualScreenManager.stop(context)
                                overlayShowing = false
                                busy = false
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) { Text(stringResource(R.string.setting_virtual_screen_stop)) }
                    overlayHint?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall)
                    }
                }

                // ── ④ 投送卡 ─────────────────────────────────────────
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_virtual_screen_launch_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = packageInput,
                            onValueChange = { packageInput = it.trim() },
                            label = { Text(stringResource(R.string.setting_virtual_screen_launch_hint)) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    busy = true
                                    val result = VirtualScreenManager.launchApp(context, packageInput)
                                    launchMessage = if (result.ok) "已投送：${result.message}" else result.message
                                    busy = false
                                }
                            },
                            enabled = !busy && packageInput.isNotBlank() && !state.mirror,
                            shape = RoundedCornerShape(16.dp),
                        ) { Text(stringResource(R.string.setting_virtual_screen_launch)) }
                    }
                    launchMessage?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** 画面舞台：状态色渐变外框 + 黑底舞台 + 硬解实时画面 + LIVE 标 / 分辨率。 */
@Composable
private fun ScreenStage(
    state: VirtualScreenManager.State,
    tone: AccessTone,
    statusLabel: String,
) {
    val aspect = if (state.height > 0) {
        state.width.toFloat() / state.height.toFloat()
    } else {
        9f / 16f
    }
    val tint = tone.tint()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = 0.35f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                )
            )
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (state.running) {
                VscreenPreview(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 24.dp,
                    interactive = true,
                )
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.SmartPhone01,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = Color.White.copy(alpha = 0.28f),
                    )
                    Text(
                        text = stringResource(R.string.setting_virtual_screen_no_preview),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                }
            }

            if (state.running) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(Color(0xFF34C759), CircleShape)
                    )
                    Text(
                        text = "LIVE",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
                Text(
                    text = "display ${state.displayId} · ${state.width}×${state.height}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            } else {
                Box(modifier = Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    StatusPill(text = statusLabel, tone = tone)
                }
            }
        }
    }
}
