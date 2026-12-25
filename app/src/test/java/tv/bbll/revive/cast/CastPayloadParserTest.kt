package tv.bbll.revive.cast

import org.junit.Assert.assertEquals
import org.junit.Test

class CastPayloadParserTest {

    @Test
    fun parsePlayRequest_extractsNestedFieldsAndNormalizesStartPosMs() {
        val raw = """
            {
              "content": {
                "aid": "170001",
                "bvid": "BV17x411w7KC",
                "cid": 279786,
                "title": "测试投屏",
                "startPos": 950000,
                "danmakuSwitch": "true",
                "qn": 80
              }
            }
        """.trimIndent()
        val req = CastPayloadParser.parsePlayRequest(CastPayloadParser.parseJsonObject(raw), raw)
        assertEquals(170001L, req.aid)
        assertEquals("BV17x411w7KC", req.bvid)
        assertEquals(279786L, req.cid)
        assertEquals("测试投屏", req.title)
        assertEquals(950L, req.startPosSec)
        assertEquals(true, req.danmaku)
        assertEquals(80, req.quality)
    }

    @Test
    fun parsePlayRequest_fallsBackToAvNumberInPlayUrl() {
        val raw = """{"playUrl":"https://www.bilibili.com/video/av1234567"}"""
        val req = CastPayloadParser.parsePlayRequest(CastPayloadParser.parseJsonObject(raw), raw)
        assertEquals(1234567L, req.aid)
    }

    @Test
    fun hmsHelpers_roundTripCorrectly() {
        assertEquals(3723_000L, CastPayloadParser.parseHmsToMs("01:02:03"))
        assertEquals(65_000L, CastPayloadParser.parseHmsToMs("00:01:05.500"))
        assertEquals(45_000L, CastPayloadParser.parseHmsToMs("45"))
        assertEquals("01:02:03", CastPayloadParser.formatHms(3723L))
        assertEquals("<tag attr=\"1\">&'</tag>", CastPayloadParser.unescapeXml("&lt;tag attr=&quot;1&quot;&gt;&amp;&apos;&lt;/tag&gt;"))
    }
}
