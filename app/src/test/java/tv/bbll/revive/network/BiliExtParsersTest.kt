package tv.bbll.revive.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliExtParsersTest {

    @Test
    fun parseCommentsResponse_extractsPinnedTopPicturesAndSubReplies() {
        val json = """
            {
              "code": 0,
              "data": {
                "page": { "count": 42 },
                "upper": {
                  "mid": 88001,
                  "top": {
                    "rpid": 1001,
                    "mid": 88001,
                    "ctime": 1700000000,
                    "like": 99,
                    "action": 1,
                    "rcount": 5,
                    "member": { "mid": "88001", "uname": "UP主", "avatar": "http://i0.hdslb.com/a.jpg", "level_info": { "current_level": 6 } },
                    "reply_control": { "location": "IP属地：广东" },
                    "content": {
                      "message": "置顶公告",
                      "pictures": [
                        { "img_src": "https://i0.hdslb.com/p1.jpg" },
                        { "img_src": "https://i0.hdslb.com/p2.jpg" }
                      ]
                    },
                    "replies": [
                      { "member": { "uname": "路人" }, "content": { "message": "前排" } }
                    ]
                  }
                },
                "replies": [
                  {
                    "rpid": 1002,
                    "ctime": 1700000100,
                    "like": 3,
                    "action": 0,
                    "rcount": 0,
                    "member": { "mid": "88002", "uname": "观众", "avatar": "", "level_info": { "current_level": 4 } },
                    "reply_control": { "location": "IP属地: 北京" },
                    "content": { "message": "好耶" }
                  }
                ]
              }
            }
        """.trimIndent()

        val res = BiliExtParsers.parseCommentsResponse(json, page = 1)
        assertTrue(res.ok)
        assertEquals(42, res.totalCount)
        assertEquals(3, res.totalPages)
        assertEquals(2, res.entries.size)

        val top = res.entries[0]
        assertTrue(top.isTop)
        assertTrue(top.isUpper)
        assertTrue(top.isLiked)
        assertEquals(6, top.level)
        assertEquals(88001L, top.mid)
        assertEquals(2, top.pictures.size)
        assertEquals(listOf("路人" to "前排"), top.subReplies)
        assertEquals(5, top.subReplyCount)
        assertEquals("广东", top.location)

        val second = res.entries[1]
        assertFalse(second.isTop)
        assertFalse(second.isUpper)
        assertEquals("观众", second.author)
        assertEquals(88002L, second.mid)
        assertEquals("北京", second.location)
    }

    @Test
    fun normalizeReplyLocation_stripsPrefixAndHandlesBlank() {
        assertEquals("浙江", BiliExtParsers.normalizeReplyLocation("IP属地：浙江"))
        assertEquals("上海", BiliExtParsers.normalizeReplyLocation("  IP属地: 上海  "))
        assertEquals("中国香港", BiliExtParsers.normalizeReplyLocation("中国香港"))
        assertEquals("", BiliExtParsers.normalizeReplyLocation("IP属地："))
        assertEquals("", BiliExtParsers.normalizeReplyLocation("   "))
    }

    @Test
    fun parseSubtitleListUrl_prefersChineseAndNormalizesScheme() {
        val json = """
            {
              "code": 0,
              "data": {
                "subtitle": {
                  "subtitles": [
                    { "lan": "en-US", "subtitle_url": "//aisubtitle.hdslb.com/en.json" },
                    { "lan": "zh-CN", "subtitle_url": "//aisubtitle.hdslb.com/zh.json" }
                  ]
                }
              }
            }
        """.trimIndent()
        assertEquals("https://aisubtitle.hdslb.com/zh.json", BiliExtParsers.parseSubtitleListUrl(json))
    }

    @Test
    fun parseSubtitleCues_sortsAndFiltersInvalidEntries() {
        val json = """
            {
              "body": [
                { "from": 5.0, "to": 7.5, "content": "第二句" },
                { "from": 2.0, "to": 2.0, "content": "无效零时长" },
                { "from": 1.0, "to": 3.0, "content": "  第一句  " },
                { "from": 8.0, "to": 9.0, "content": "   " }
              ]
            }
        """.trimIndent()
        val cues = BiliExtParsers.parseSubtitleCues(json)
        assertEquals(2, cues.size)
        assertEquals(1000L, cues[0].fromMs)
        assertEquals("第一句", cues[0].content)
        assertEquals(5000L, cues[1].fromMs)
        assertEquals("第二句", cues[1].content)
    }

    @Test
    fun parseCsrfOpAndSuggestions_handlesSuccessAndError() {
        assertTrue(BiliExtParsers.parseCsrfOpResponse("""{"code":0,"message":"0"}""").ok)
        val fail = BiliExtParsers.parseCsrfOpResponse("""{"code":-101,"message":"账号未登录"}""")
        assertFalse(fail.ok)
        assertEquals("账号未登录", fail.message)

        val sug = BiliExtParsers.parseSearchSuggestionsResponse(
            """{"result":{"tag":[{"value":"原神"},{"value":"  "},{"value":"崩铁"}]}}"""
        )
        assertEquals(listOf("原神", "崩铁"), sug)
    }

    @Test
    fun parseDynamicVideoFeedUpsResponse_extractsOwnersAndPubTimes() {
        val json = """
            {
              "code": 0,
              "data": {
                "has_more": true,
                "offset": 987654321,
                "items": [
                  {
                    "pubdate": 1700000200,
                    "owner": { "mid": 1001, "name": "UP甲", "face": "http://i0.hdslb.com/a.jpg" }
                  },
                  {
                    "pub_time": 1700000100,
                    "owner": { "mid": "1002", "name": "  UP乙 ", "face": "//i0.hdslb.com/b.jpg" }
                  },
                  {
                    "pubdate": 1700000050,
                    "owner": { "mid": 0, "name": "无效" }
                  }
                ]
              }
            }
        """.trimIndent()
        val res = BiliExtParsers.parseDynamicVideoFeedUpsResponse(json)
        assertTrue(res.ok)
        assertTrue(res.hasMore)
        assertEquals(987654321L, res.offset)
        assertEquals(2, res.entries.size)
        assertEquals(1001L, res.entries[0].mid)
        assertEquals("UP甲", res.entries[0].uname)
        assertEquals("https://i0.hdslb.com/a.jpg", res.entries[0].face)
        assertEquals(1700000200L, res.entries[0].latestPubTime)
        assertEquals(1002L, res.entries[1].mid)
        assertEquals("UP乙", res.entries[1].uname)
        assertEquals("https://i0.hdslb.com/b.jpg", res.entries[1].face)
        assertEquals(1700000100L, res.entries[1].latestPubTime)

        assertFalse(BiliExtParsers.parseDynamicVideoFeedUpsResponse("""{"code":-101}""").ok)
        assertFalse(BiliExtParsers.parseDynamicVideoFeedUpsResponse("").ok)
    }

    @Test
    fun parseUserVideosLegacyResponse_parsesPageCountHasMoreAndArchives() {
        val json = """
            {
              "code": 0,
              "data": {
                "page": { "count": 3343, "pn": 1, "ps": 30 },
                "archives": [
                  {
                    "aid": 652772688,
                    "bvid": "BV1NY4y117LD",
                    "pic": "http://i2.hdslb.com/bfs/archive/test.jpg",
                    "title": "测试历史视频",
                    "duration": 177,
                    "pubdate": 1677748840,
                    "author": { "mid": 1091922158, "name": "通利明堂" },
                    "stat": { "view": 12345, "danmaku": 67 }
                  }
                ]
              }
            }
        """.trimIndent()
        val res = BiliExtParsers.parseUserVideosLegacyResponse(json, page = 1, pageSize = 30)
        assertTrue(res.ok)
        assertEquals(3343, res.total)
        assertTrue(res.hasMore)
        assertEquals(1, res.entries.size)
        val first = res.entries[0]
        assertEquals("BV1NY4y117LD", first.bvid)
        assertEquals(652772688L, first.aid)
        assertEquals("通利明堂", first.author)
        assertEquals("02:57", first.durationText)
        assertEquals(1677748840L, first.createdSec)
        assertEquals(12345L, first.playCount)
        assertEquals(67L, first.danmakuCount)

        val lastPage = BiliExtParsers.parseUserVideosLegacyResponse(json, page = 112, pageSize = 30)
        assertTrue(lastPage.ok)
        assertFalse(lastPage.hasMore)
    }
}
