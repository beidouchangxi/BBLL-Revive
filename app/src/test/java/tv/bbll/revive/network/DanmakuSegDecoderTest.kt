package tv.bbll.revive.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DanmakuSegDecoderTest {

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
    }

    private fun encodeElem(
        id: Long,
        progress: Long,
        mode: Int,
        fontSize: Int,
        color: Int,
        content: String,
        weight: Int,
        colorful: Int = 0
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun varintField(fieldNum: Int, value: Long) {
            writeVarint(out, ((fieldNum shl 3) or 0).toLong())
            writeVarint(out, value)
        }
        varintField(1, id)
        varintField(2, progress)
        varintField(3, mode.toLong())
        varintField(4, fontSize.toLong())
        varintField(5, color.toLong())
        val strBytes = content.toByteArray(Charsets.UTF_8)
        writeVarint(out, ((7 shl 3) or 2).toLong())
        writeVarint(out, strBytes.size.toLong())
        out.write(strBytes)
        varintField(11, weight.toLong())
        if (colorful != 0) {
            varintField(24, colorful.toLong())
        }
        return out.toByteArray()
    }

    @Test
    fun decode_parsesMultipleElemsWithWeightAndVipColor() {
        val reply = ByteArrayOutputStream()
        val e1 = encodeElem(101L, 12345L, 1, 25, 0xFFFFFF, "前方高能", weight = 8, colorful = 0)
        val e2 = encodeElem(102L, 67890L, 5, 25, 0xFB7299, "大会员彩色弹幕", weight = 3, colorful = 60001)
        for (e in listOf(e1, e2)) {
            writeVarint(reply, ((1 shl 3) or 2).toLong())
            writeVarint(reply, e.size.toLong())
            reply.write(e)
        }

        val parsed = DanmakuSegDecoder.decode(reply.toByteArray())
        assertEquals(2, parsed.size)

        assertEquals(101L, parsed[0].id)
        assertEquals(12345L, parsed[0].progressMs)
        assertEquals(1, parsed[0].mode)
        assertEquals("前方高能", parsed[0].content)
        assertEquals(8, parsed[0].weight)
        assertFalse(parsed[0].isVipGradualColor)

        assertEquals(102L, parsed[1].id)
        assertEquals(5, parsed[1].mode)
        assertEquals("大会员彩色弹幕", parsed[1].content)
        assertEquals(3, parsed[1].weight)
        assertTrue(parsed[1].isVipGradualColor)
    }

    @Test
    fun decode_handlesEmptyInputSafely() {
        assertTrue(DanmakuSegDecoder.decode(ByteArray(0)).isEmpty())
    }
}
