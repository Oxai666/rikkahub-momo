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
 * 低延迟 + 不破坏参考帧：
 *  - 输入不直接丢帧，而是进一个小队列由独立的喂帧线程按顺序塞给解码器；
 *    解码器暂时没空输入 buffer 时最多等 5ms，仍拿不到就重试（不跳帧，避免 P 帧断链导致画面糊/花）；
 *  - 队列积压超过上限（解码端严重跟不上）时整体清空并等下一个关键帧，绝不中途丢 P 帧；
 *  - 输出由独立线程立刻 `releaseOutputBuffer(index, true)` 渲染；
 *  - config（SPS/PPS）可以比 Surface 早到，也可以晚到。
 *
 * 一个实例对应一个显示 Surface；预览页、全屏页、悬浮小船各自 new 一个，共用
 * [VirtualScreenManager] 的同一路帧源。新监听者挂上时 [VirtualScreenManager] 会先回放
 * 缓存的 config + GOP，所以画面是静态时新窗口也能立刻出图。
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

    private val queue = ArrayDeque<ByteArray>()
    private var dropUntilKeyFrame = false

    @Volatile
    private var running = false

    @Volatile
    private var released = false

    private var feedThread: Thread? = null
    private var drainThread: Thread? = null
    private val firstFrameReported = AtomicBoolean(false)

    fun attachSurface(surface: Surface) {
        synchronized(lock) {
            this.surface = surface
            if (released) return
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
        if (data.isEmpty()) return
        synchronized(lock) {
            if (released) return
            if (isConfig) {
                val (newSps, newPps) = H264Utils.splitConfig(data)
                if (newSps != null) sps = newSps
                if (newPps != null) pps = newPps
                startDecoderLocked()
                return
            }
            if (!started) return
            if (queue.size >= MAX_QUEUE_FRAMES) {
                // 解码端严重落后：清掉积压，从下一个关键帧重新开始（绝不丢 P 帧断链）
                queue.clear()
                dropUntilKeyFrame = true
            }
            if (dropUntilKeyFrame) {
                if (!H264Utils.isKeyFrame(data)) return
                dropUntilKeyFrame = false
            }
            queue.addLast(data)
            lock.notifyAll()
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
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT_SIZE)
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching { setInteger(MediaFormat.KEY_LOW_LATENCY, 1) }
                }
            }
            val decoder = MediaCodec.createDecoderByType(MIME)
            decoder.configure(format, surface, null, 0)
            decoder.start()
            codec = decoder
            started = true
            running = true
            dropUntilKeyFrame = false
            queue.clear()
            val feed = Thread({ feedLoop(decoder) }, "vscreen-decoder-feed")
            feed.isDaemon = true
            feed.start()
            feedThread = feed
            val drain = Thread({ drainLoop(decoder) }, "vscreen-decoder-drain")
            drain.isDaemon = true
            drain.start()
            drainThread = drain
        } catch (t: Throwable) {
            onError("解码器启动失败：${t.message}")
        }
    }

    private fun feedLoop(decoder: MediaCodec) {
        while (running) {
            var next: ByteArray? = null
            synchronized(lock) {
                while (running && queue.isEmpty()) {
                    try {
                        lock.wait(50L)
                    } catch (_: InterruptedException) {
                        return
                    }
                }
                if (!running) return
                next = queue.removeFirst()
            }
            val frame = next ?: continue
            var inIndex = -1
            var attempts = 0
            while (running && inIndex < 0 && attempts++ < 400) {
                try {
                    inIndex = decoder.dequeueInputBuffer(5_000L)
                } catch (_: Throwable) {
                    return
                }
            }
            if (inIndex < 0) continue
            try {
                val buffer = decoder.getInputBuffer(inIndex)
                if (buffer == null || buffer.capacity() < frame.size) {
                    // 把空 buffer 还给解码器，避免 input buffer 泄漏
                    decoder.queueInputBuffer(inIndex, 0, 0, 0L, 0)
                    continue
                }
                buffer.clear()
                buffer.put(frame)
                decoder.queueInputBuffer(inIndex, 0, frame.size, System.nanoTime() / 1000, 0)
            } catch (_: Throwable) {
                // 单帧入队失败：跳过，但不影响循环
            }
        }
    }

    private fun drainLoop(decoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (running) {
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

    private fun releaseDecoderLocked() {
        val decoder = codec
        codec = null
        started = false
        running = false
        queue.clear()
        lock.notifyAll()
        feedThread?.let { thread -> runCatching { thread.join(600) } }
        feedThread = null
        drainThread?.let { thread -> runCatching { thread.join(600) } }
        drainThread = null
        if (decoder != null) {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
    }

    private companion object {
        const val MIME = "video/avc"
        const val MAX_QUEUE_FRAMES = 160
        const val MAX_INPUT_SIZE = 2 * 1024 * 1024
    }
}
