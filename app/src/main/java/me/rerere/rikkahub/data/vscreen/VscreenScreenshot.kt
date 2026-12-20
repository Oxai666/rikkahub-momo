package me.rerere.rikkahub.data.vscreen

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock

/**
 * AI 的 `virtual_screen` 截图：再开一路 H.264 解码器，把帧解到 YUV ImageReader 上再转 Bitmap。
 *
 * 关键点：
 *  - ImageReader 的监听器挂在自己的 HandlerThread 上（之前直接在 Dispatchers.IO 线程
 *    new ImageReader 没 Looper，AI 调 screenshot 会直接崩掉整个 App）；
 *  - 监听器只保留最新一帧 Image，旧帧立刻关掉，不会因为没人取图把解码器/队列堵死；
 *  - 解码复用 [VscreenVideoRenderer]（保序队列不丢 P 帧），解出来的图不会花。
 */
internal class VscreenScreenshotSession(
    private val width: Int,
    private val height: Int,
) {
    private val lock = Any()
    private var latest: Image? = null

    private val thread = HandlerThread("vscreen-screenshot").apply { start() }
    private val handler = Handler(thread.looper)
    private val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 3)
    private val renderer = VscreenVideoRenderer(width, height)

    init {
        reader.setOnImageAvailableListener({ ir ->
            val image = runCatching { ir.acquireLatestImage() }.getOrNull()
            if (image != null) {
                synchronized(lock) {
                    runCatching { latest?.close() }
                    latest = image
                }
            }
        }, handler)
        renderer.attachSurface(reader.surface)
    }

    fun submit(data: ByteArray, isConfig: Boolean) {
        renderer.submit(data, isConfig)
    }

    /** 阻塞等到一帧（或超时）；返回的 Bitmap 由调用方负责 recycle。 */
    fun awaitBitmap(timeoutMs: Long): Bitmap? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val image = synchronized(lock) { latest?.also { latest = null } }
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
        renderer.release()
        runCatching { reader.setOnImageAvailableListener(null, null) }
        runCatching { reader.close() }
        synchronized(lock) {
            runCatching { latest?.close() }
            latest = null
        }
        runCatching { thread.quitSafely() }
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
}
