package me.rerere.rikkahub.ui.components.vscreen

import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.channels.Channel
import me.rerere.rikkahub.data.vscreen.VirtualScreenManager
import me.rerere.rikkahub.data.vscreen.VscreenVideoRenderer

private data class TouchCommand(val action: Int, val x: Float, val y: Float)

/**
 * 虚拟屏的实时画面：H.264 硬解直接画到 TextureView（圆角裁剪），可选触摸注入。
 *
 * 预览页、全屏窗口页、悬浮小船共用这一个组件。每个实例各自一个解码器，帧源都来自
 * [VirtualScreenManager.addFrameListener]。
 */
@Composable
fun VscreenPreview(
    state: VirtualScreenManager.State,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    interactive: Boolean = true,
    onFirstFrame: () -> Unit = {},
    onError: (String) -> Unit = {},
) {
    val currentOnFirstFrame = rememberUpdatedState(onFirstFrame)
    val currentOnError = rememberUpdatedState(onError)
    val density = LocalDensity.current
    val radiusPx = with(density) { cornerRadius.toPx() }
    // 触摸事件先进队列，再由单协程顺序发给引擎：pointerInput 的限制挂起作用域里不能直接调挂起函数
    val touchChannel = remember(state.displayId) { Channel<TouchCommand>(Channel.UNLIMITED) }
    LaunchedEffect(state.displayId, state.running) {
        if (!state.running) return@LaunchedEffect
        for (command in touchChannel) {
            when (command.action) {
                0 -> VirtualScreenManager.touchDown(command.x, command.y)
                1 -> VirtualScreenManager.touchUp(command.x, command.y)
                else -> VirtualScreenManager.touchMove(command.x, command.y)
            }
        }
    }
    DisposableEffect(state.displayId) {
        onDispose { touchChannel.close() }
    }

    Box(modifier = modifier) {
        if (state.running && state.width > 0 && state.height > 0 && state.displayId >= 0) {
            key(state.displayId, state.width, state.height) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        TextureView(context).apply {
                            isOpaque = false
                            clipToOutline = true
                            outlineProvider = object : ViewOutlineProvider() {
                                override fun getOutline(view: View, outline: Outline) {
                                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                                }
                            }
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                private var renderer: VscreenVideoRenderer? = null
                                private var listener: VirtualScreenManager.FrameListener? = null
                                private var surface: Surface? = null

                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    val surface = Surface(st)
                                    this.surface = surface
                                    val decoder = VscreenVideoRenderer(
                                        width = state.width,
                                        height = state.height,
                                        onFirstFrame = { currentOnFirstFrame.value() },
                                        onError = { currentOnError.value(it) },
                                    )
                                    val frameListener = VirtualScreenManager.FrameListener { data, isConfig, _ ->
                                        decoder.submit(data, isConfig)
                                    }
                                    renderer = decoder
                                    listener = frameListener
                                    decoder.attachSurface(surface)
                                    VirtualScreenManager.addFrameListener(frameListener)
                                }

                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    listener?.let { VirtualScreenManager.removeFrameListener(it) }
                                    listener = null
                                    renderer?.release()
                                    renderer = null
                                    surface?.release()
                                    surface = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                )
                if (interactive) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .pointerInput(state.displayId, state.width, state.height) {
                                val width = state.width.toFloat()
                                val height = state.height.toFloat()
                                awaitEachGesture {
                                    // Initial pass 拿事件并 consume：避免外层 verticalScroll 抢走上下滑动
                                    val down = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    val size = this.size
                                    fun map(position: Offset): Pair<Float, Float> {
                                        val x = (position.x / size.width * width).coerceIn(0f, width)
                                        val y = (position.y / size.height * height).coerceIn(0f, height)
                                        return x to y
                                    }
                                    val start = map(down.position)
                                    var lastPosition = down.position
                                    touchChannel.trySend(TouchCommand(0, start.first, start.second))
                                    down.consume()
                                    var active = true
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            val mapped = map(change.position)
                                            if (!change.pressed) {
                                                touchChannel.trySend(TouchCommand(1, mapped.first, mapped.second))
                                                active = false
                                                change.consume()
                                                break
                                            }
                                            if (change.position != lastPosition) {
                                                lastPosition = change.position
                                                touchChannel.trySend(TouchCommand(2, mapped.first, mapped.second))
                                            }
                                            change.consume()
                                        }
                                    } finally {
                                        if (active) {
                                            val end = map(lastPosition)
                                            touchChannel.trySend(TouchCommand(1, end.first, end.second))
                                        }
                                    }
                                }
                            },
                    )
                }
            }
        }
    }
}
