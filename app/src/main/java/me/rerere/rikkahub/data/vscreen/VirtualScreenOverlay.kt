package me.rerere.rikkahub.data.vscreen

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewTreeLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.ViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch
import me.rerere.rikkahub.ui.components.vscreen.VscreenPreview
import me.rerere.rikkahub.ui.theme.RikkahubTheme

/**
 * 虚拟屏的悬浮小船（WindowManager 悬浮窗 + Compose）。
 *
 * 三态/交互：
 *  - 顶部把手：点一下折叠成小胶囊 / 再点展开；拖着移动整窗（松手记位置）
 *  - 右下角把手：直接拖改窗口大小（锁虚拟屏宽高比，min 120dp、max 屏宽 90%）
 *  - ✕：只关悬浮窗（虚拟屏继续跑）；⏹：停止虚拟屏
 *  - 画面走 [VscreenPreview]（H.264 硬解到 TextureView，圆角裁剪），触摸实时注入虚拟屏
 */
object VirtualScreenOverlay {

    private const val PREFS = "rikkahub.vscreen.overlay"
    private const val KEY_X = "x"
    private const val KEY_Y = "y"
    private const val KEY_W = "width"
    private const val KEY_H = "height"
    private const val KEY_COLLAPSED = "collapsed"

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var owner: OverlayOwner? = null
    private var controller: OverlayController? = null

    fun isShowing(): Boolean = rootView != null

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** 没有悬浮窗权限时跳系统设置页。返回 true 表示已经可以直接显示。 */
    fun ensurePermission(context: Context): Boolean {
        if (canDrawOverlays(context)) return true
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(context: Context) {
        if (isShowing()) return
        if (!ensurePermission(context)) return
        val app = context.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val metrics = app.resources.displayMetrics
        val density = metrics.density
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels

        val vscreenState = VirtualScreenManager.state.value
        val aspect = if (vscreenState.width > 0 && vscreenState.height > 0 && !vscreenState.mirror) {
            vscreenState.width.toFloat() / vscreenState.height.toFloat()
        } else {
            9f / 16f
        }
        val minW = (120 * density).toInt().coerceAtLeast(1)
        val collapsedW = (176 * density).toInt().coerceAtMost(screenW)
        val collapsedH = (52 * density).toInt().coerceAtLeast(1)
        val defaultW = (184 * density).toInt().coerceIn(minW, (screenW * 0.9f).toInt().coerceAtLeast(minW))
        var expandedW = prefs.getInt(KEY_W, defaultW).coerceIn(minW, (screenW * 0.9f).toInt())
        var expandedH = prefs.getInt(KEY_H, (expandedW / aspect).toInt())
            .coerceIn(collapsedH, (screenH * 0.85f).toInt().coerceAtLeast(collapsedH))
        val collapsed = prefs.getBoolean(KEY_COLLAPSED, false)

        val lp = WindowManager.LayoutParams(
            if (collapsed) collapsedW else expandedW,
            if (collapsed) collapsedH else expandedH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, (screenW - defaultW - 12 * density).toInt())
            y = prefs.getInt(KEY_Y, (screenH * 0.22f).toInt())
        }
        val ctl = OverlayController(
            app = app,
            wm = wm,
            params = lp,
            prefs = prefs,
            density = density,
            screenW = screenW,
            screenH = screenH,
            aspect = aspect,
            expandedW = expandedW,
            expandedH = expandedH,
            collapsed = collapsed,
            collapsedW = collapsedW,
            collapsedH = collapsedH,
            minW = minW,
        )
        ctl.clamp()
        val overlayOwner = OverlayOwner()
        overlayOwner.attach()
        val composeView = ComposeView(app).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            ViewTreeLifecycleOwner.set(this, overlayOwner)
            ViewTreeSavedStateRegistryOwner.set(this, overlayOwner)
            setContent {
                RikkahubTheme {
                    OverlayContent(controller = ctl)
                }
            }
        }
        ctl.view = composeView
        windowManager = wm
        rootView = composeView
        owner = overlayOwner
        controller = ctl
        runCatching { wm.addView(composeView, lp) }
        overlayOwner.resume()
    }

    fun hide() {
        val wm = windowManager
        val view = rootView
        controller?.persist()
        if (wm != null && view != null) runCatching { wm.removeView(view) }
        runCatching { owner?.destroy() }
        windowManager = null
        rootView = null
        owner = null
        controller = null
    }
}

/** ComposeView 在悬浮窗里用：自带 LifecycleOwner + SavedStateRegistryOwner。 */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry

    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun attach() {
        savedState.performAttach()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
    }

    fun resume() {
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** 悬浮窗位置/尺寸/折叠态控制器：所有改动都直接写 WindowManager.LayoutParams。 */
private class OverlayController(
    val app: Context,
    private val wm: WindowManager,
    private val params: WindowManager.LayoutParams,
    private val prefs: SharedPreferences,
    private val density: Float,
    private val screenW: Int,
    private val screenH: Int,
    private val aspect: Float,
    private var expandedW: Int,
    private var expandedH: Int,
    collapsed: Boolean,
    private val collapsedW: Int,
    private val collapsedH: Int,
    private val minW: Int,
) {
    var view: View? = null
    val collapsed = mutableStateOf(collapsed)

    private fun clamp() {
        params.width = params.width.coerceIn(minW, screenW)
        params.height = params.height.coerceIn(1, screenH)
        params.x = params.x.coerceIn(0, (screenW - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screenH - params.height).coerceAtLeast(0))
    }

    private fun apply() {
        clamp()
        view?.let { runCatching { wm.updateViewLayout(it, params) } }
    }

    fun moveBy(dx: Float, dy: Float) {
        params.x = (params.x + dx).toInt()
        params.y = (params.y + dy).toInt()
        apply()
    }

    fun resizeBy(dx: Float, dy: Float) {
        if (collapsed.value) return
        val maxW = (screenW * 0.9f).toInt().coerceAtLeast(minW)
        val maxH = (screenH * 0.85f).toInt().coerceAtLeast(collapsedH)
        val maxWByHeight = (maxH * aspect).toInt().coerceAtLeast(minW)
        var newW = (params.width + dx.toInt()).coerceIn(minW, minOf(maxW, maxWByHeight))
        var newH = (newW / aspect).toInt().coerceAtLeast((48 * density).toInt())
        if (newH > maxH) {
            newH = maxH
            newW = (newH * aspect).toInt().coerceAtLeast(minW)
        }
        params.width = newW
        params.height = newH
        expandedW = newW
        expandedH = newH
        apply()
    }

    fun toggleCollapsed() {
        collapsed.value = !collapsed.value
        if (collapsed.value) {
            if (params.width > collapsedW) {
                expandedW = params.width
                expandedH = params.height
            }
            params.width = collapsedW
            params.height = collapsedH
        } else {
            params.width = expandedW.coerceAtLeast(minW)
            params.height = expandedH.coerceAtLeast((60 * density).toInt())
        }
        apply()
        persist()
    }

    fun persist() {
        prefs.edit()
            .putInt(KEY_X, params.x)
            .putInt(KEY_Y, params.y)
            .putInt(KEY_W, expandedW)
            .putInt(KEY_H, expandedH)
            .putBoolean(KEY_COLLAPSED, collapsed.value)
            .apply()
    }
}

@Composable
private fun OverlayContent(controller: OverlayController) {
    val state by VirtualScreenManager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val collapsed = controller.collapsed.value
    val statusColor = when {
        state.starting -> Color(0xFFE0A100)
        state.running -> Color(0xFF33A852)
        else -> Color(0xFFE5484D)
    }
    val statusText = when {
        state.starting -> "启动中"
        state.running -> "运行中"
        else -> "未运行"
    }
    val shape = RoundedCornerShape(if (collapsed) 26.dp else 20.dp)
    val container = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        statusColor.copy(alpha = if (collapsed) 0.28f else 0.18f),
                        container,
                    )
                )
            )
            .border(1.dp, statusColor.copy(alpha = 0.5f), shape)
    ) {
        if (collapsed) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            var last = down.position
                            var dragging = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (!dragging) controller.toggleCollapsed() else controller.persist()
                                    change.consume()
                                    break
                                }
                                val delta = change.position - last
                                if (!dragging && (change.position - down.position).getDistance() > 8f) {
                                    dragging = true
                                }
                                if (dragging) {
                                    controller.moveBy(delta.x, delta.y)
                                    change.consume()
                                }
                                last = change.position
                            }
                        }
                    }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "虚拟屏",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                    )
                }
                Text(
                    text = "展开",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                VscreenPreview(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 20.dp,
                    interactive = true,
                )

                // 顶部把手：拖窗 / 点击折叠
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(30.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                var last = down.position
                                var dragging = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (!dragging) controller.toggleCollapsed() else controller.persist()
                                        change.consume()
                                        break
                                    }
                                    val delta = change.position - last
                                    if (!dragging && (change.position - down.position).getDistance() > 8f) {
                                        dragging = true
                                    }
                                    if (dragging) {
                                        controller.moveBy(delta.x, delta.y)
                                        change.consume()
                                    }
                                    last = change.position
                                }
                            }
                        }
                        .background(Color.Black.copy(alpha = 0.22f)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.85f))
                    )
                }

                // 左上 LIVE 状态
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 6.dp, top = 8.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }

                // 右上：✕ 只关悬浮窗；⏹ 停止虚拟屏
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OverlayCircleButton(onClick = { VirtualScreenOverlay.hide() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭悬浮窗",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    OverlayCircleButton(
                        onClick = {
                            scope.launch {
                                VirtualScreenManager.stop(controller.app)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "停止虚拟屏",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                // 右下角缩放手柄：拖动直接改窗口大小（锁宽高比）
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(44.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDrag = { change, amount ->
                                    change.consume()
                                    controller.resizeBy(amount.x, amount.y)
                                },
                                onDragEnd = { controller.persist() },
                                onDragCancel = { controller.persist() },
                            )
                        },
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Canvas(
                        modifier = Modifier
                            .padding(10.dp)
                            .size(16.dp)
                    ) {
                        val stroke = 2.dp.toPx()
                        drawLine(
                            color = Color.White.copy(alpha = 0.9f),
                            start = Offset(size.width * 0.2f, size.height),
                            end = Offset(size.width, size.height * 0.2f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Color.White.copy(alpha = 0.65f),
                            start = Offset(size.width * 0.55f, size.height),
                            end = Offset(size.width, size.height * 0.55f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                if (!state.running) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "虚拟屏未运行",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.9f),
                            )
                            Text(
                                text = "点顶部把手折叠",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.55f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayCircleButton(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
