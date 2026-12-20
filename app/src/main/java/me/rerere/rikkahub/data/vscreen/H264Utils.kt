package me.rerere.rikkahub.data.vscreen

/**
 * H.264 Annex-B 小工具（纯 Kotlin，JVM 单测直接跑）。
 *
 * 编码器吐出来的 codec config 一般是 `00 00 00 01 67 <SPS> 00 00 00 01 68 <PPS>`；
 * 解码器要的是 csd-0 = SPS（带起始码）、csd-1 = PPS（带起始码）。
 */
object H264Utils {

    /** 一段 NAL：type 是 nal_unit_type（SPS=7 / PPS=8 / IDR=5…），data 含起始码。 */
    data class NalUnit(val type: Int, val data: ByteArray)

    /** 按 Annex-B 起始码切 NAL 单元（返回的 data 含它自己的起始码）。 */
    fun splitAnnexB(data: ByteArray): List<NalUnit> {
        val starts = mutableListOf<Int>()
        var i = 0
        while (i + 2 < data.size) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                if (data[i + 2] == 1.toByte()) {
                    starts += i
                    i += 3
                    continue
                }
                if (i + 3 < data.size && data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte()) {
                    starts += i
                    i += 4
                    continue
                }
            }
            i++
        }
        if (starts.isEmpty()) return emptyList()
        val result = mutableListOf<NalUnit>()
        for (idx in starts.indices) {
            val from = starts[idx]
            val to = if (idx + 1 < starts.size) starts[idx + 1] else data.size
            if (to <= from) continue
            var header = from + 3
            // 4 字节起始码 00 00 00 01 时头部在 from+4
            if (header < to && data[from + 2] == 0.toByte()) header = from + 4
            if (header >= to) continue
            val type = data[header].toInt() and 0x1F
            result += NalUnit(type = type, data = data.copyOfRange(from, to))
        }
        return result
    }

    /** 从 codec config 里取出 SPS/PPS（各含起始码）；缺哪个返回 null。 */
    fun splitConfig(config: ByteArray): Pair<ByteArray?, ByteArray?> {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        splitAnnexB(config).forEach { nal ->
            when (nal.type) {
                7 -> if (sps == null) sps = nal.data
                8 -> if (pps == null) pps = nal.data
            }
        }
        return sps to pps
    }

    /** 这一段数据里有没有 IDR（5）或 SPS（7）——判断关键帧用。 */
    fun isKeyFrame(data: ByteArray): Boolean =
        splitAnnexB(data).any { it.type == 5 || it.type == 7 }
}
