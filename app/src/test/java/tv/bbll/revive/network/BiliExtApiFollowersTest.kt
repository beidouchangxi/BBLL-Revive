package tv.bbll.revive.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BiliExtApiFollowersTest {

    @Test
    fun parseFollowersResponse_parsesEntriesAndPagination() {
        val json = """
            {
              "code": 0,
              "message": "0",
              "data": {
                "total": 25,
                "list": [
                  {
                    "mid": 1001,
                    "uname": "粉丝甲",
                    "face": "http://i0.hdslb.com/bfs/face/a.jpg",
                    "sign": "喜欢看科技区",
                    "attribute": 6,
                    "mtime": 1700000001
                  },
                  {
                    "mid": 1002,
                    "uname": "",
                    "face": "",
                    "sign": "",
                    "attribute": 0,
                    "mtime": 1700000002
                  }
                ]
              }
            }
        """.trimIndent()

        val result = BiliExtApi.parseFollowersResponse(json, page = 1, pageSize = 20)
        assertTrue(result.ok)
        assertEquals(25, result.total)
        assertTrue(result.hasMore)
        assertEquals(2, result.entries.size)

        val first = result.entries[0]
        assertEquals(1001L, first.mid)
        assertEquals("粉丝甲", first.uname)
        assertEquals("喜欢看科技区", first.sign)
        assertTrue(first.isMutualFollow)
        assertTrue(first.isFollowing)

        val second = result.entries[1]
        assertEquals(1002L, second.mid)
        assertEquals("UID 1002", second.uname)
        assertFalse(second.isMutualFollow)
        assertFalse(second.isFollowing)
    }

    @Test
    fun parseFollowersResponse_lastPageHasNoMore() {
        val json = """
            {
              "code": 0,
              "data": {
                "total": 2,
                "list": [
                  {"mid": 1001, "uname": "A", "face": "", "sign": "", "attribute": 0, "mtime": 1},
                  {"mid": 1002, "uname": "B", "face": "", "sign": "", "attribute": 2, "mtime": 2}
                ]
              }
            }
        """.trimIndent()

        val result = BiliExtApi.parseFollowersResponse(json, page = 1, pageSize = 20)
        assertTrue(result.ok)
        assertFalse(result.hasMore)
        assertEquals(2, result.entries.size)
        assertTrue(result.entries[1].isFollowing)
        assertFalse(result.entries[1].isMutualFollow)
    }

    @Test
    fun parseFollowersResponse_handlesApiErrorAndMalformedJson() {
        val apiErr = BiliExtApi.parseFollowersResponse(
            """{"code":22115,"message":"用户已设置隐私，无法查看"}""",
            page = 1,
            pageSize = 20
        )
        assertFalse(apiErr.ok)
        assertEquals("用户已设置隐私，无法查看", apiErr.errorMessage)

        val badJson = BiliExtApi.parseFollowersResponse("not-json", page = 1, pageSize = 20)
        assertFalse(badJson.ok)
        assertTrue(badJson.errorMessage.isNotEmpty())
    }

    @Test
    fun parseUserCardLevel_parsesLevelAndHandlesErrors() {
        val okJson = """{"code":0,"data":{"follower":1234,"archive_count":56,"card":{"mid":"1001","name":"测试UP","face":"http://a.jpg","attention":78,"level_info":{"current_level":6},"vip":{"status":1,"label":{"text":"年度大会员"}}}}}"""
        assertEquals(6, BiliExtApi.parseUserCardLevel(okJson))
        val card = BiliExtApi.parseUserCard(okJson, 1001L)!!
        assertEquals("测试UP", card.name)
        assertEquals(1234L, card.follower)
        assertEquals(78L, card.following)
        assertEquals("年度大会员", card.vipLabel)

        val errJson = """{"code":-404,"message":"not found"}"""
        assertEquals(-1, BiliExtApi.parseUserCardLevel(errJson))
        assertEquals(-1, BiliExtApi.parseUserCardLevel("invalid"))
    }

    @Test
    fun parseSpaceDynamicsResponse_parsesVideoAndForwardDynamics() {
        val json = """
            {
              "code": 0,
              "data": {
                "has_more": true,
                "offset": "999888",
                "items": [
                  {
                    "id_str": "1",
                    "type": "DYNAMIC_TYPE_AV",
                    "modules": {
                      "module_author": {"name": "UP甲", "pub_time": "2天前", "pub_action": "投稿了视频"},
                      "module_dynamic": {
                        "desc": {"text": "新视频上线"},
                        "major": {
                          "archive": {
                            "bvid": "BV1xx411c7mD",
                            "aid": "12345",
                            "title": "测试视频标题",
                            "cover": "https://i0.hdslb.com/a.jpg",
                            "duration_text": "12:34",
                            "stat": {"play": "1.2万", "danmaku": "345"}
                          }
                        }
                      },
                      "module_stat": {"like": {"count": 100, "status": true}, "comment": {"count": 20}, "forward": {"count": 5}}
                    }
                  },
                  {
                    "id_str": "2",
                    "type": "DYNAMIC_TYPE_FORWARD",
                    "basic": {"comment_id_str": "88888", "comment_type": 17},
                    "modules": {
                      "module_author": {"name": "UP甲", "pub_time": "1天前", "pub_action": "转发了动态"},
                      "module_dynamic": {"desc": {"text": "好视频转发一下"}},
                      "module_stat": {"like": {"count": 12, "status": false}, "comment": {"count": 3}, "forward": {"count": 1}}
                    },
                    "orig": {
                      "modules": {
                        "module_author": {"name": "原作者"},
                        "module_dynamic": {
                          "major": {
                            "archive": {
                              "bvid": "BV1fwd999",
                              "aid": "54321",
                              "title": "被转发的视频",
                              "cover": "https://i0.hdslb.com/fwd.jpg",
                              "duration_text": "08:08",
                              "stat": {"play": "5万", "danmaku": "99"}
                            }
                          }
                        }
                      }
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val res = BiliExtApi.parseSpaceDynamicsResponse(json)
        assertTrue(res.ok)
        assertTrue(res.hasMore)
        assertEquals("999888", res.nextOffset)
        assertEquals(2, res.entries.size)
        val item = res.entries[0]
        assertEquals("新视频上线", item.text)
        assertEquals("BV1xx411c7mD", item.video?.bvid)
        assertEquals(100, item.likeCount)
        assertTrue(item.isLiked)

        val fwd = res.entries[1]
        assertEquals(88888L, fwd.commentId)
        assertEquals(17, fwd.commentType)
        assertEquals("原作者", fwd.origAuthorName)
        assertEquals("BV1fwd999", fwd.origVideo?.bvid)
        assertEquals("被转发的视频", fwd.origVideo?.title)
    }

    @Test
    fun parseSeasonsSeriesAndCollectionVideos_parsesBothTypes() {
        val listJson = """
            {
              "code": 0,
              "data": {
                "items_lists": {
                  "page": {"page_num": 1, "page_size": 20, "total": 2},
                  "seasons_list": [
                    {"meta": {"season_id": 101, "name": "科技合集", "cover": "https://a.jpg", "description": "合集简介", "total": 12}}
                  ],
                  "series_list": [
                    {
                      "meta": {"series_id": 202, "name": "老系列", "description": "", "total": 5},
                      "archives": [{"pic": "https://b.jpg"}]
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val listRes = BiliExtApi.parseSeasonsSeriesResponse(listJson, 1, 20)
        assertTrue(listRes.ok)
        assertFalse(listRes.hasMore)
        assertEquals(2, listRes.entries.size)
        assertTrue(listRes.entries[0].isSeason)
        assertEquals(101L, listRes.entries[0].id)
        assertFalse(listRes.entries[1].isSeason)
        assertEquals("https://b.jpg", listRes.entries[1].cover)

        val vidJson = """
            {
              "code": 0,
              "data": {
                "page": {"total": 1},
                "archives": [
                  {"bvid": "BV1test", "aid": 555, "title": "第一集", "pic": "https://c.jpg", "duration": 600, "stat": {"view": 9999}, "pubdate": 1700000000}
                ]
              }
            }
        """.trimIndent()
        val vidRes = BiliExtApi.parseCollectionVideosResponse(vidJson, 1, 20)
        assertTrue(vidRes.ok)
        assertEquals(1, vidRes.entries.size)
        assertEquals("BV1test", vidRes.entries[0].bvid)
        assertEquals(9999L, vidRes.entries[0].viewCount)
    }

    @Test
    fun parseUserVideosResponse_parsesFullWbiSearchPagination() {
        val json = """
            {
              "code": 0,
              "data": {
                "list": {
                  "vlist": [
                    {
                      "aid": 9001,
                      "bvid": "BV1full001",
                      "title": "睡前消息第800期",
                      "pic": "https://i0.hdslb.com/1.jpg",
                      "author": "睡前消息",
                      "play": 543210,
                      "video_review": 1200,
                      "length": "25:10",
                      "created": 1730000000
                    }
                  ]
                },
                "page": {"pn": 1, "ps": 30, "count": 875}
              }
            }
        """.trimIndent()
        val res = BiliExtApi.parseUserVideosResponse(json, page = 1, pageSize = 30)
        assertTrue(res.ok)
        assertEquals(875, res.total)
        assertTrue(res.hasMore)
        assertEquals(1, res.entries.size)
        assertEquals("BV1full001", res.entries[0].bvid)
        assertEquals(543210L, res.entries[0].playCount)
        assertEquals("25:10", res.entries[0].durationText)
    }
}
