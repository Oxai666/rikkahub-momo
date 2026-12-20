package me.rerere.rikkahub.data.vscreen

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 虚拟屏的 H.264 硬件解码器：把引擎推来的 H.264 包直接解码到 Surface（TextureView）。
 *
 * 低延迟取向：
 *  - 输入缓冲拿不到（`dequeueInputBuffer(0)` 返回 -1）就丢掉这一帧，不排队堆积；
 *  - 输出由独立线程立刻 `releaseOutputBuffer(index, true)` 渲染；
 *  - 解码/渲染异常不会拖垮界面（错误走 [onError]）。
 *
 * 一个实例对应一个显示 Surface；预览页、全屏页、悬浮小船各自 new 一个，共用
 * [VirtualScreenManager] 的同一路帧源。
 */
class VscreenVideoRenderer(
    private val width: Int,
    private val height: Int,
    private val onFirstFrame: () -> Unit = {},
    private val onError: (String) -> Unit = {},
) {
    private val lock = Any()
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var started = false

    @Volatile
    private var drainRunning = false

    @Volatile
    private var released = false

    private var drainThread: Thread? = null
    private val firstFrameReported = AtomicBoolean(false)

    fun attachSurface(surface: Surface) {
        synchronized(lock) {
            this.surface = surface
            startDecoderLocked()
        }
    }

    fun detachSurface() {
        synchronized(lock) {
            releaseDecoderLocked()
            surface = null
        }
    }

    fun release() {
        released = true
        synchronized(lock) {
            releaseDecoderLocked()
            surface = null
        }
    }

    /** 引擎的帧回调入口；可在任意线程调用。 */
    fun submit(data: ByteArray, isConfig: Boolean) {
        synchronized(lock) {
            if (released || data.isEmpty()) return
            if (isConfig) {
                val (newSps, newPps) = H264Utils.splitConfig(data)
                if (newSps != null) sps = newSps
                if (newPps != null) pps = newPps
                startDecoderLocked()
                return
            }
            val decoder = codec
            if (!started || decoder == null) return
            queueFrameLocked(decoder, data)
        }
    }

    private fun startDecoderLocked() {
        if (released || started) return
        val surface = surface ?: return
        val sps = sps ?: return
        val pps = pps ?: return
        try {
            val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching { setInteger(MediaFormat.KEY_LOW_LATENCY, 1) }
                }
            }
            val decoder = MediaCodec.createDecoderByType(MIME)
            decoder.configure(format, surface, null, 0)
            decoder.start()
            codec = decoder
            started = true
            drainRunning = true
            val thread = Thread({ drainLoop(decoder) }, "vscreen-decoder-drain")
            thread.isDaemon = true
            thread.start()
            drainThread = thread
        } catch (t: Throwable) {
            onError("解码器启动失败：${t.message}")
        }
    }

    private fun drainLoop(decoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (drainRunning) {
            try {
                val outIndex = decoder.dequeueOutputBuffer(info, 10_000L)
                if (outIndex >= 0) {
                    decoder.releaseOutputBuffer(outIndex, true)
                    if (firstFrameReported.compareAndSet(false, true)) {
                        runCatching { onFirstFrame() }
                    }
                }
            } catch (_: Throwable) {
                break
            }
        }
    }

    private fun queueFrameLocked(decoder: MediaCodec, data: ByteArray) {
        try {
            val inIndex = decoder.dequeueInputBuffer(0L)
            if (inIndex < 0) return // 解码落后：丢这一帧，保低延迟
            val buffer = decoder.getInputBuffer(inIndex) ?: return
            if (buffer.capacity() < data.size) return
            buffer.clear()
            buffer.put(data)
            decoder.queueInputBuffer(inIndex, 0, data.size, System.nanoTime() / 1000, 0)
        } catch (_: Throwable) {
            // 单帧入队失败忽略
        }
    }

    private fun releaseDecoderLocked() {
        val decoder = codec
        codec = null
        started = false
        drainRunning = false
        drainThread?.let { thread -> runCatching { thread.join(500) } }
        drainThread = null
        if (decoder != null) {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
    }

    private companion object {
        const val MIME = "video/avc"
    }
}
