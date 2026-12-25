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
        val okJson = """{"code":0,"data":{"card":{"mid":"1001","level_info":{"current_level":6}}}}"""
        assertEquals(6, BiliExtApi.parseUserCardLevel(okJson))

        val errJson = """{"code":-404,"message":"not found"}"""
        assertEquals(-1, BiliExtApi.parseUserCardLevel(errJson))
        assertEquals(-1, BiliExtApi.parseUserCardLevel("invalid"))
    }
}
