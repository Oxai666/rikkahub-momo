package me.rerere.rikkahub.data.vscreen

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class VscreenProtocolTest {

    @Test
    fun `控制包与视频包可以原样往返`() {
        val out = ByteArrayOutputStream()
        VscreenProtocol.writeControl(out, """{"cmd":"create","ok":true}""")
        VscreenProtocol.writeVideo(out, byteArrayOf(0, 0, 0, 1, 0x65.toByte()), isConfig = false, ptsUs = 123456789L)
        VscreenProtocol.writeVideo(out, byteArrayOf(0, 0, 0, 1, 0x67.toByte()), isConfig = true, ptsUs = 0L)

        val reader = VscreenProtocol.PacketReader(ByteArrayInputStream(out.toByteArray()))

        val control = reader.read()!!
        assertEquals(VscreenProtocol.TYPE_CONTROL, control.type)
        assertEquals("""{"cmd":"create","ok":true}""", String(control.payload, Charsets.UTF_8))

        val video = reader.read()!!
        assertEquals(VscreenProtocol.TYPE_VIDEO, video.type)
        val decoded = VscreenProtocol.decodeVideoPayload(video.payload)
        assertFalse(decoded.isConfig)
        assertEquals(123456789L, decoded.ptsUs)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x65.toByte()), decoded.data)

        val config = reader.read()!!
        val configDecoded = VscreenProtocol.decodeVideoPayload(config.payload)
        assertTrue(configDecoded.isConfig)
        assertEquals(0L, configDecoded.ptsUs)

        assertNull(reader.read())
    }

    @Test(expected = java.io.IOException::class)
    fun `超长包会被拒绝`() {
        val header = byteArrayOf(VscreenProtocol.TYPE_CONTROL.toByte(), 0x7F, 0x7F, 0x7F, 0x7F)
        VscreenProtocol.PacketReader(ByteArrayInputStream(header)).read()
    }

    @Test
    fun `读到一半断流返回 null 而不是抛异常`() {
        val packet = VscreenProtocol.encodePacket(VscreenProtocol.TYPE_CONTROL, ByteArray(10) { 1 })
        val partial = packet.copyOfRange(0, VscreenProtocol.HEADER_BYTES + 4)
        assertNull(VscreenProtocol.PacketReader(ByteArrayInputStream(partial)).read())
    }
}

class H264UtilsTest {

    private fun annexB(vararg nals: Pair<Int, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        nals.forEach { (type, body) ->
            out.write(byteArrayOf(0, 0, 0, 1, (0x60 or type).toByte()))
            out.write(body)
        }
        return out.toByteArray()
    }

    @Test
    fun `splitConfig 能拆出 SPS 和 PPS`() {
        val config = annexB(7 to byteArrayOf(0x42, 0x00, 0x1F), 8 to byteArrayOf(0xCE.toByte(), 0x3C))
        val (sps, pps) = H264Utils.splitConfig(config)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x67, 0x42, 0x00, 0x1F), sps)
        assertArrayEquals(byteArrayOf(0, 0, 0, 1, 0x68, 0xCE.toByte(), 0x3C), pps)
    }

    @Test
    fun `没有 PPS 时返回 null`() {
        val config = annexB(7 to byteArrayOf(0x42))
        val (sps, pps) = H264Utils.splitConfig(config)
        assertTrue(sps != null)
        assertNull(pps)
    }

    @Test
    fun `IDR 帧被判定为关键帧`() {
        val idr = annexB(5 to byteArrayOf(0x01, 0x02))
        val nonIdr = annexB(1 to byteArrayOf(0x01, 0x02))
        assertTrue(H264Utils.isKeyFrame(idr))
        assertFalse(H264Utils.isKeyFrame(nonIdr))
    }

    @Test
    fun `三字节起始码也能切`() {
        val data = byteArrayOf(0, 0, 1, 0x67, 0x42, 0, 0, 1, 0x68, 0x3C)
        val nals = H264Utils.splitAnnexB(data)
        assertEquals(2, nals.size)
        assertEquals(7, nals[0].type)
        assertEquals(8, nals[1].type)
    }
}
