package tv.bbll.revive.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveParsersTest {

    @Test
    fun parseLiveRoomListResponse_parsesWatchedShowAndCoverFallbacks() {
        val json = """
            {
              "code": 0,
              "data": {
                "has_more": 1,
                "list": [
                  {
                    "roomid": 1001,
                    "uid": 42,
                    "uname": "Pandaful熊猫社区",
                    "title": "熊猫慢直播",
                    "cover": "http://i0.hdslb.com/bfs/live/a.jpg",
                    "area_name": "萌宠",
                    "online": 493,
                    "watched_show": { "num": 493, "text_small": "493" }
                  },
                  {
                    "roomid": 1002,
                    "uid": 43,
                    "uname": "主播B",
                    "title": "聊天室房间",
                    "user_cover": "//i0.hdslb.com/bfs/live/b.jpg",
                    "area_v2_name": "情感杂谈",
                    "online": 12500
                  }
                ]
              }
            }
        """.trimIndent()

        val res = BiliExtParsers.parseLiveRoomListResponse(json, pageSize = 24)
        assertTrue(res.ok)
        assertTrue(res.hasMore)
        assertEquals(2, res.entries.size)
        assertEquals(1001L, res.entries[0].roomId)
        assertEquals("https://i0.hdslb.com/bfs/live/a.jpg", res.entries[0].cover)
        assertEquals("萌宠", res.entries[0].areaName)
        assertEquals("493", res.entries[0].watchedText)

        assertEquals(1002L, res.entries[1].roomId)
        assertEquals("https://i0.hdslb.com/bfs/live/b.jpg", res.entries[1].cover)
        assertEquals("情感杂谈", res.entries[1].areaName)
        assertEquals("", res.entries[1].watchedText)
    }

    @Test
    fun parseFollowingLiveResponse_filtersOnlyLiveAndStopsOnOffline() {
        val json = """
            {
              "code": 0,
              "data": {
                "totalPage": 3,
                "list": [
                  {
                    "roomid": 2001,
                    "uid": 99,
                    "uname": "正在开播UP",
                    "title": "晚间杂谈",
                    "room_cover": "https://i0.hdslb.com/bfs/live/live1.jpg",
                    "live_status": 1,
                    "area_name_v2": "生活杂谈",
                    "text_small": "1.2万"
                  },
                  {
                    "roomid": 2002,
                    "uid": 100,
                    "uname": "未开播UP",
                    "title": "已下播",
                    "live_status": 0
                  }
                ]
              }
            }
        """.trimIndent()

        val res = BiliExtParsers.parseFollowingLiveResponse(json, page = 1)
        assertTrue(res.ok)
        assertFalse(res.hasMore)
        assertEquals(1, res.entries.size)
        assertEquals(2001L, res.entries[0].roomId)
        assertEquals("生活杂谈", res.entries[0].areaName)
        assertEquals("1.2万", res.entries[0].watchedText)
    }

    @Test
    fun parseFollowingLiveResponse_handlesNotLoggedIn() {
        val res = BiliExtParsers.parseFollowingLiveResponse("""{"code":-101,"message":"账号未登录"}""", page = 1)
        assertFalse(res.ok)
        assertTrue(res.errorMessage.contains("登录"))
    }

    @Test
    fun parseLiveRoomListResponse_parsesWebMainRecommendRoomList() {
        val json = """
            {
              "code": 0,
              "data": {
                "recommend_room_list": [
                  {
                    "roomid": 3001,
                    "uid": 77,
                    "uname": "热链-淮河路",
                    "title": "跳舞没服过",
                    "cover": "https://i0.hdslb.com/bfs/live/rec.jpg",
                    "area_v2_name": "团播",
                    "online": 329,
                    "watched_show": { "text_small": "329" }
                  }
                ]
              }
            }
        """.trimIndent()
        val res = BiliExtParsers.parseLiveRoomListResponse(json, pageSize = 12)
        assertTrue(res.ok)
        assertEquals(1, res.entries.size)
        assertEquals(3001L, res.entries[0].roomId)
        assertEquals("团播", res.entries[0].areaName)
        assertEquals("329", res.entries[0].watchedText)
    }

    @Test
    fun parseLiveWebAreaListResponse_parsesOfficialParentAndSubAreasInOrder() {
        val json = """
            {
              "code": 0,
              "data": {
                "data": [
                  {
                    "id": 2,
                    "name": "网游",
                    "list": [
                      { "id": "86", "name": "英雄联盟", "hot_status": 1 },
                      { "id": 329, "name": "无畏契约", "hot_status": 0 }
                    ]
                  },
                  { "id": 3, "name": "手游", "list": [] },
                  { "id": 14, "name": "聊天室" },
                  { "id": 0, "name": "无效" }
                ]
              }
            }
        """.trimIndent()
        val areas = BiliExtParsers.parseLiveWebAreaListResponse(json)
        assertEquals(3, areas.size)
        assertEquals(2L, areas[0].id)
        assertEquals("网游", areas[0].name)
        assertEquals(2, areas[0].subAreas.size)
        assertEquals(86L, areas[0].subAreas[0].id)
        assertEquals("英雄联盟", areas[0].subAreas[0].name)
        assertTrue(areas[0].subAreas[0].isHot)
        assertEquals(329L, areas[0].subAreas[1].id)
        assertFalse(areas[0].subAreas[1].isHot)
        assertEquals(3L, areas[1].id)
        assertEquals(14L, areas[2].id)
        assertEquals("聊天室", areas[2].name)
    }

    @Test
    fun parseLiveOnlineCounts_parsesGoldRankAndBasicInfo() {
        val rankJson = """{"code":0,"data":{"onlineNum":799}}"""
        assertEquals(799L, BiliExtParsers.parseLiveOnlineGoldRankCount(rankJson))
        assertEquals(0L, BiliExtParsers.parseLiveOnlineGoldRankCount("""{"code":-400}"""))

        val infoJson = """{"code":0,"data":{"uid":345564775,"online":332239}}"""
        val (uid, online) = BiliExtParsers.parseLiveRoomBasicInfo(infoJson)
        assertEquals(345564775L, uid)
        assertEquals(332239L, online)
    }
}
