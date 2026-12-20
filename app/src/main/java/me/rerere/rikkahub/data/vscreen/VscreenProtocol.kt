package me.rerere.rikkahub.data.vscreen

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer

/**
 * 虚拟屏控制/视频流协议（纯 Kotlin，宿主 JVM 单测直接跑）。
 *
 * 根后端（su 起的 app_process 子进程）与 App 之间走一对管道，全部用定长头包帧：
 *
 * ```
 * [1B type][4B big-endian length][payload]
 *   type = 1 控制（UTF-8 JSON）
 *   type = 2 视频包（payload = [1B flags][8B ptsUs][H.264 数据]）
 * ```
 *
 * 1B flags 的 bit0 = 1 表示 codec config（SPS/PPS），其余是普通帧。
 */
object VscreenProtocol {

    const val TYPE_CONTROL = 1
    const val TYPE_VIDEO = 2

    const val HEADER_BYTES = 5
    const val MAX_PACKET_BYTES = 16 * 1024 * 1024

    private const val VIDEO_HEADER_BYTES = 9

    data class Packet(val type: Int, val payload: ByteArray)

    data class VideoPacket(val data: ByteArray, val isConfig: Boolean, val ptsUs: Long)

    fun buildVideoPayload(data: ByteArray, isConfig: Boolean, ptsUs: Long): ByteArray {
        val payload = ByteArray(VIDEO_HEADER_BYTES + data.size)
        payload[0] = if (isConfig) 1 else 0
        ByteBuffer.wrap(payload, 1, 8).putLong(ptsUs)
        System.arraycopy(data, 0, payload, VIDEO_HEADER_BYTES, data.size)
        return payload
    }

    fun encodePacket(type: Int, payload: ByteArray, offset: Int = 0, length: Int = payload.size): ByteArray {
        require(length in 0..MAX_PACKET_BYTES) { "packet too large: $length" }
        val out = ByteArray(HEADER_BYTES + length)
        out[0] = type.toByte()
        ByteBuffer.wrap(out, 1, 4).putInt(length)
        System.arraycopy(payload, offset, out, HEADER_BYTES, length)
        return out
    }

    fun encodeControl(json: ByteArray): ByteArray = encodePacket(TYPE_CONTROL, json)

    fun encodeVideo(data: ByteArray, isConfig: Boolean, ptsUs: Long): ByteArray =
        encodePacket(TYPE_VIDEO, buildVideoPayload(data, isConfig, ptsUs))

    fun decodeVideoPayload(payload: ByteArray): VideoPacket {
        if (payload.size < VIDEO_HEADER_BYTES) {
            throw IllegalArgumentException("video payload too short: ${payload.size}")
        }
        val isConfig = payload[0].toInt() and 1 == 1
        val ptsUs = ByteBuffer.wrap(payload, 1, 8).long
        val data = if (payload.size == VIDEO_HEADER_BYTES) {
            ByteArray(0)
        } else {
            payload.copyOfRange(VIDEO_HEADER_BYTES, payload.size)
        }
        return VideoPacket(data = data, isConfig = isConfig, ptsUs = ptsUs)
    }

    fun writePacket(
        out: OutputStream,
        type: Int,
        payload: ByteArray,
        offset: Int = 0,
        length: Int = payload.size,
    ) {
        out.write(encodePacket(type, payload, offset, length))
        out.flush()
    }

    fun writeControl(out: OutputStream, json: String) {
        writePacket(out, TYPE_CONTROL, json.toByteArray(Charsets.UTF_8))
    }

    fun writeVideo(out: OutputStream, data: ByteArray, isConfig: Boolean, ptsUs: Long) {
        writePacket(out, TYPE_VIDEO, buildVideoPayload(data, isConfig, ptsUs))
    }

    /** 从管道流里按帧头读包；流结束返回 null。 */
    class PacketReader(private val input: InputStream) {
        fun read(): Packet? {
            val header = ByteArray(HEADER_BYTES)
            if (!readFully(header, 0, HEADER_BYTES)) return null
            val type = header[0].toInt() and 0xFF
            val length = ByteBuffer.wrap(header, 1, 4).int
            if (length < 0 || length > MAX_PACKET_BYTES) {
                throw IOException("invalid packet length: $length")
            }
            val payload = ByteArray(length)
            if (!readFully(payload, 0, length)) return null
            return Packet(type = type, payload = payload)
        }

        private fun readFully(buffer: ByteArray, offset: Int, length: Int): Boolean {
            var read = 0
            while (read < length) {
                val count = input.read(buffer, offset + read, length - read)
                if (count < 0) return false
                read += count
            }
            return true
        }
    }
}
