package tv.bbll.revive.network

/**
 * Zero-dependency Protobuf wire-format decoder for Bilibili's `x/v2/dm/web/seg.so`
 * (`DmSegMobileReply` -> repeated `DanmakuElem` elems = 1).
 */
object DanmakuSegDecoder {

    const val COLORFUL_VIP_GRADUAL = 60001

    data class SegDanmakuElem(
        val id: Long,
        val progressMs: Long,
        val mode: Int,
        val fontSize: Int,
        val color: Int,
        val content: String,
        val weight: Int,
        val isVipGradualColor: Boolean
    )

    fun decode(bytes: ByteArray): List<SegDanmakuElem> {
        if (bytes.isEmpty()) return emptyList()
        val result = ArrayList<SegDanmakuElem>()
        val reader = WireReader(bytes, 0, bytes.size)
        while (!reader.eof()) {
            val tag = reader.readVarint32()
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07
            if (fieldNumber == 1 && wireType == 2) {
                val len = reader.readVarint32()
                if (len < 0 || reader.pos + len > reader.limit) break
                val start = reader.pos
                reader.pos += len
                parseElem(bytes, start, start + len)?.let { result.add(it) }
            } else {
                if (!reader.skipField(wireType)) break
            }
        }
        return result
    }

    private fun parseElem(buf: ByteArray, start: Int, end: Int): SegDanmakuElem? {
        val r = WireReader(buf, start, end)
        var id = 0L
        var progress = 0L
        var mode = 1
        var fontSize = 25
        var color = 0xFFFFFF
        var content = ""
        var weight = 10
        var colorful = 0

        while (!r.eof()) {
            val tag = r.readVarint32()
            val fieldNumber = tag ushr 3
            val wireType = tag and 0x07
            when {
                fieldNumber == 1 && wireType == 0 -> id = r.readVarint64()
                fieldNumber == 2 && wireType == 0 -> progress = r.readVarint64()
                fieldNumber == 3 && wireType == 0 -> mode = r.readVarint32()
                fieldNumber == 4 && wireType == 0 -> fontSize = r.readVarint32()
                fieldNumber == 5 && wireType == 0 -> color = r.readVarint32()
                fieldNumber == 7 && wireType == 2 -> content = r.readString()
                fieldNumber == 11 && wireType == 0 -> weight = r.readVarint32()
                fieldNumber == 24 && wireType == 0 -> colorful = r.readVarint32()
                else -> if (!r.skipField(wireType)) break
            }
        }
        if (content.isEmpty()) return null
        return SegDanmakuElem(
            id = id,
            progressMs = progress.coerceAtLeast(0L),
            mode = mode,
            fontSize = fontSize,
            color = color,
            content = content,
            weight = weight,
            isVipGradualColor = (colorful == COLORFUL_VIP_GRADUAL)
        )
    }

    private class WireReader(
        private val buf: ByteArray,
        var pos: Int,
        val limit: Int
    ) {
        fun eof(): Boolean = pos >= limit

        fun readVarint32(): Int = readVarint64().toInt()

        fun readVarint64(): Long {
            var shift = 0
            var result = 0L
            while (pos < limit && shift < 64) {
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readString(): String {
            val len = readVarint32()
            if (len <= 0 || pos + len > limit) {
                pos = limit
                return ""
            }
            val s = String(buf, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun skipField(wireType: Int): Boolean = when (wireType) {
            0 -> { readVarint64(); true }
            1 -> { pos = (pos + 8).coerceAtMost(limit); true }
            2 -> {
                val len = readVarint32()
                if (len < 0 || pos + len > limit) {
                    pos = limit
                    false
                } else {
                    pos += len
                    true
                }
            }
            5 -> { pos = (pos + 4).coerceAtMost(limit); true }
            else -> { pos = limit; false }
        }
    }
}
