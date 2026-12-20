package me.rerere.rikkahub.data.vscreen

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.SystemClock
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * AI 的 `virtual_screen` 截图：把 H.264 帧解到 **ByteBuffer（不接 Surface / ImageReader）**，
 * 用 [MediaCodec.getOutputImage] 拿到 YUV 平面后转 Bitmap。
 *
 * 之前用 ImageReader Surface 接解码器在部分高通机上会原生崩溃（screencap -d 又不支持
 * 虚拟屏的逻辑 display id），所以改成纯 ByteBuffer 软路径：
 *  - 输入队列保序不丢 P 帧（同 [VscreenVideoRenderer]）；
 *  - 输出线程只保留最新一帧 YUV 拷贝，等 GOP 回放稳定后再转 Bitmap，避免截到旧关键帧；
 *  - 全程没有 Surface/BufferQueue，不会碰 ImageReader 的原生路径。
 */
internal class VscreenScreenshotSession(
    private val width: Int,
    private val height: Int,
) {
    private data class YuvFrame(
        val y: ByteArray,
        val u: ByteArray,
        val v: ByteArray,
        val width: Int,
        val height: Int,
        val yRowStride: Int,
        val yPixelStride: Int,
        val uvRowStride: Int,
        val uvPixelStride: Int,
    )

    private val lock = Any()
    private var codec: MediaCodec? = null
    private var started = false
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var feedThread: Thread? = null
    private var drainThread: Thread? = null
    private val queue = LinkedBlockingQueue<ByteArray>(MAX_QUEUE_FRAMES)
    private var dropUntilKeyFrame = false
    private var latestFrame: YuvFrame? = null
    private var lastStoreAt = 0L

    @Volatile
    private var running = false

    @Volatile
    private var closed = false

    fun submit(data: ByteArray, isConfig: Boolean) {
        if (data.isEmpty() || closed) return
        synchronized(lock) {
            if (closed) return
            if (isConfig) {
                val (newSps, newPps) = H264Utils.splitConfig(data)
                if (newSps != null) sps = newSps
                if (newPps != null) pps = newPps
                startLocked()
                return
            }
            if (!started) return
            if (queue.size >= MAX_QUEUE_FRAMES) {
                queue.clear()
                dropUntilKeyFrame = true
            }
            if (dropUntilKeyFrame) {
                if (!H264Utils.isKeyFrame(data)) return
                dropUntilKeyFrame = false
            }
            queue.offer(data)
        }
    }

    private fun startLocked() {
        if (started || closed) return
        val sps = sps ?: return
        val pps = pps ?: return
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(sps))
            setByteBuffer("csd-1", ByteBuffer.wrap(pps))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT_SIZE)
        }
        val decoder = createDecoder(format) ?: return
        codec = decoder
        started = true
        running = true
        dropUntilKeyFrame = false
        queue.clear()
        val feed = Thread({ feedLoop(decoder) }, "vscreen-shot-feed")
        feed.isDaemon = true
        feed.start()
        feedThread = feed
        val drain = Thread({ drainLoop(decoder) }, "vscreen-shot-drain")
        drain.isDaemon = true
        drain.start()
        drainThread = drain
    }

    private fun createDecoder(format: MediaFormat): MediaCodec? {
        val hardware = runCatching {
            val codec = MediaCodec.createDecoderByType(MIME)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                codec
            } catch (t: Throwable) {
                runCatching { codec.release() }
                throw t
            }
        }.getOrNull()
        if (hardware != null) return hardware
        return runCatching {
            val codec = MediaCodec.createByCodecName(SOFTWARE_DECODER)
            codec.configure(format, null, null, 0)
            codec.start()
            codec
        }.getOrNull()
    }

    private fun feedLoop(decoder: MediaCodec) {
        while (running) {
            val frame = try {
                queue.poll(50L, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                return
            } ?: continue
            if (!running) return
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
                    decoder.queueInputBuffer(inIndex, 0, 0, 0L, 0)
                    continue
                }
                buffer.clear()
                buffer.put(frame)
                decoder.queueInputBuffer(inIndex, 0, frame.size, System.nanoTime() / 1000, 0)
            } catch (_: Throwable) {
                // 单帧入队失败忽略
            }
        }
    }

    private fun drainLoop(decoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (running) {
            try {
                val outIndex = decoder.dequeueOutputBuffer(info, 10_000L)
                if (outIndex >= 0) {
                    if (info.size > 0) {
                        val image = runCatching { decoder.getOutputImage(outIndex) }.getOrNull()
                        if (image != null) {
                            runCatching { storeFrame(image) }
                            runCatching { image.close() }
                        }
                    }
                    runCatching { decoder.releaseOutputBuffer(outIndex, false) }
                }
            } catch (_: Throwable) {
                break
            }
        }
    }

    private fun storeFrame(image: Image) {
        val planes = image.planes
        if (planes.size < 3) return
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val frame = YuvFrame(
            y = copyPlane(yPlane.buffer),
            u = copyPlane(uPlane.buffer),
            v = copyPlane(vPlane.buffer),
            width = image.width,
            height = image.height,
            yRowStride = yPlane.rowStride,
            yPixelStride = yPlane.pixelStride,
            uvRowStride = uPlane.rowStride,
            uvPixelStride = uPlane.pixelStride,
        )
        synchronized(lock) {
            latestFrame = frame
            lastStoreAt = SystemClock.uptimeMillis()
        }
    }

    private fun copyPlane(buffer: ByteBuffer): ByteArray {
        val dup = buffer.duplicate()
        val bytes = ByteArray(dup.remaining())
        dup.get(bytes)
        return bytes
    }

    /** 阻塞等到一帧（或超时）；返回的 Bitmap 由调用方负责 recycle。 */
    fun awaitBitmap(timeoutMs: Long): Bitmap? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        val start = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() < deadline && !closed) {
            val now = SystemClock.uptimeMillis()
            val ready = synchronized(lock) {
                val frame = latestFrame
                val idle = now - lastStoreAt >= 120L
                val waitedEnough = now - start >= 900L
                if (frame != null && (idle || waitedEnough)) {
                    latestFrame = null
                    frame
                } else {
                    null
                }
            }
            if (ready != null) {
                val bitmap = runCatching { toBitmap(ready) }.getOrNull()
                if (bitmap != null) return bitmap
            }
            runCatching { Thread.sleep(15) }
        }
        return null
    }

    fun close() {
        closed = true
        running = false
        synchronized(lock) {
            latestFrame = null
            queue.clear()
        }
        feedThread?.let { thread -> runCatching { thread.join(500) } }
        feedThread = null
        drainThread?.let { thread -> runCatching { thread.join(500) } }
        drainThread = null
        val decoder = codec
        codec = null
        started = false
        if (decoder != null) {
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
        }
    }

    private fun toBitmap(frame: YuvFrame): Bitmap {
        val w = frame.width
        val h = frame.height
        val pixels = IntArray(w * h)
        for (row in 0 until h) {
            val yRow = row * frame.yRowStride
            val uvRow = (row / 2) * frame.uvRowStride
            for (col in 0 until w) {
                val y = frame.y[yRow + col * frame.yPixelStride].toInt() and 0xFF
                val uvIndex = uvRow + (col / 2) * frame.uvPixelStride
                val u = (frame.u[uvIndex].toInt() and 0xFF) - 128
                val v = (frame.v[uvIndex].toInt() and 0xFF) - 128
                val r = (y + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (y - 0.344136f * u - 0.714136f * v).toInt().coerceIn(0, 255)
                val b = (y + 1.772f * u).toInt().coerceIn(0, 255)
                pixels[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private companion object {
        const val MIME = "video/avc"
        const val SOFTWARE_DECODER = "c2.android.avc.decoder"
        const val MAX_QUEUE_FRAMES = 160
        const val MAX_INPUT_SIZE = 2 * 1024 * 1024
    }
}
