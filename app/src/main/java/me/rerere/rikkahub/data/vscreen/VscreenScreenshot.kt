package me.rerere.rikkahub.data.vscreen

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaFormat
import java.nio.ByteBuffer

/**
 * AI 的 `virtual_screen` 截图：再开一路 H.264 解码器，把帧解到 YUV ImageReader 上再转 Bitmap。
 *
 * 这样不用 root 也能截到虚拟屏（不需要 SurfaceControl/DisplayManagerGlobal 的隐藏 API），
 * 且和预览流共用同一路编码帧；截图开始时由 [VirtualScreenManager] 先请求一个关键帧。
 */
internal class VscreenScreenshotSession(
    private val width: Int,
    private val height: Int,
) {
    private val lock = Any()
    private val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 2)
    private var codec: MediaCodec? = null
    private var started = false
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null

    @Volatile
    private var closed = false

    private var drainThread: Thread? = null

    fun submit(data: ByteArray, isConfig: Boolean) {
        synchronized(lock) {
            if (closed || data.isEmpty()) return
            if (isConfig) {
                val (newSps, newPps) = H264Utils.splitConfig(data)
                if (newSps != null) sps = newSps
                if (newPps != null) pps = newPps
                tryStartLocked()
                return
            }
            val decoder = codec
            if (!started || decoder == null) return
            try {
                val inIndex = decoder.dequeueInputBuffer(0L)
                if (inIndex < 0) return
                val buffer = decoder.getInputBuffer(inIndex) ?: return
                if (buffer.capacity() < data.size) return
                buffer.clear()
                buffer.put(data)
                decoder.queueInputBuffer(inIndex, 0, data.size, System.nanoTime() / 1000, 0)
            } catch (_: Throwable) {
                // 忽略单帧失败
            }
        }
    }

    private fun tryStartLocked() {
        if (started || closed) return
        val sps = sps ?: return
        val pps = pps ?: return
        try {
            val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                setByteBuffer("csd-1", ByteBuffer.wrap(pps))
            }
            val decoder = MediaCodec.createDecoderByType(MIME)
            decoder.configure(format, reader.surface, null, 0)
            decoder.start()
            codec = decoder
            started = true
            val thread = Thread({
                val info = MediaCodec.BufferInfo()
                while (!closed) {
                    try {
                        val outIndex = decoder.dequeueOutputBuffer(info, 10_000L)
                        if (outIndex >= 0) decoder.releaseOutputBuffer(outIndex, true)
                    } catch (_: Throwable) {
                        break
                    }
                }
            }, "vscreen-screenshot-drain")
            thread.isDaemon = true
            thread.start()
            drainThread = thread
        } catch (_: Throwable) {
            // 解码器起不来：awaitBitmap 会超时返回 null
        }
    }

    /** 阻塞等到一帧（或超时）；返回前会把这一帧从 ImageReader 里取走。 */
    fun awaitBitmap(timeoutMs: Long): Bitmap? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !closed) {
            val image = runCatching { reader.acquireLatestImage() }.getOrNull()
            if (image != null) {
                try {
                    return yuv420ToBitmap(image, width, height)
                } catch (_: Throwable) {
                    // 这一帧坏了，等下一帧
                } finally {
                    runCatching { image.close() }
                }
            }
            runCatching { Thread.sleep(10) }
        }
        return null
    }

    fun close() {
        closed = true
        synchronized(lock) {
            val decoder = codec
            codec = null
            started = false
            drainThread?.let { runCatching { it.join(400) } }
            drainThread = null
            if (decoder != null) {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
            }
            runCatching { reader.close() }
        }
    }

    private fun yuv420ToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride
        val pixels = IntArray(width * height)
        for (row in 0 until height) {
            val yRow = row * yRowStride
            val uvRow = (row / 2) * uvRowStride
            for (col in 0 until width) {
                val y = yBuffer.get(yRow + col * yPixelStride).toInt() and 0xFF
                val uvIndex = uvRow + (col / 2) * uvPixelStride
                val u = (uBuffer.get(uvIndex).toInt() and 0xFF) - 128
                val v = (vBuffer.get(uvIndex).toInt() and 0xFF) - 128
                val r = (y + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (y - 0.344136f * u - 0.714136f * v).toInt().coerceIn(0, 255)
                val b = (y + 1.772f * u).toInt().coerceIn(0, 255)
                pixels[row * width + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private companion object {
        const val MIME = "video/avc"
    }
}
