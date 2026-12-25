package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.video.VideoModel

class EpisodeTreeBuilderTest {

    private val gson = Gson()

    @Test
    fun build_returnsSingleFlatFallbackWhenNoPagesOrSeason() {
        val model = EpisodeTreeBuilder.build(
            detail = null,
            currentAid = 100L,
            currentBvid = "BV1xx",
            currentCid = 200L,
            currentTitle = "测试视频"
        )
        assertTrue(model is EpisodeTreeBuilder.PickerModel.Flat)
        val flat = model as EpisodeTreeBuilder.PickerModel.Flat
        assertEquals("选集 (1)", flat.dialogTitle)
        assertEquals(1, flat.episodes.size)
        assertEquals("P1  测试视频", flat.episodes.first().label)
        assertEquals(200L, flat.episodes.first().cid)
    }

    @Test
    fun build_returnsFlatMultiPageListWhenOnlyPagesPresent() {
        val video = gson.fromJson(
            """
            {
              "aid": 10,
              "bvid": "BV10",
              "pages": [
                {"cid": 101, "part": "第一部分"},
                {"cid": 102, "part": ""}
              ]
            }
            """.trimIndent(),
            VideoModel::class.java
        )
        val model = EpisodeTreeBuilder.build(video, 10L, "BV10", 101L, "标题")
        val flat = model as EpisodeTreeBuilder.PickerModel.Flat
        assertEquals("选集 (2)", flat.dialogTitle)
        assertEquals("P1  第一部分", flat.episodes[0].label)
        assertEquals("P2  第 2 P", flat.episodes[1].label)
        assertEquals(102L, flat.episodes[1].cid)
    }

    @Test
    fun build_returnsFlatSeasonListWhenSeasonHasOnlySinglePageVideos() {
        val video = gson.fromJson(
            """
            {
              "aid": 10,
              "bvid": "BV10",
              "pages": [{"cid": 101, "part": "单P"}],
              "ugc_season": {
                "title": "系列合集",
                "sections": [
                  {
                    "episodes": [
                      {"aid": 10, "bvid": "BV10", "cid": 101, "title": "第一集"},
                      {"aid": 11, "bvid": "BV11", "cid": 111, "title": "第二集"}
                    ]
                  }
                ]
              }
            }
            """.trimIndent(),
            VideoModel::class.java
        )
        val model = EpisodeTreeBuilder.build(video, 10L, "BV10", 101L, "第一集")
        val flat = model as EpisodeTreeBuilder.PickerModel.Flat
        assertEquals("系列合集", flat.dialogTitle)
        assertEquals(2, flat.episodes.size)
        assertEquals("1. 第一集", flat.episodes[0].label)
        assertEquals("2. 第二集", flat.episodes[1].label)
    }

    @Test
    fun build_returnsDualPaneTreeWhenSeasonContainsMultiPageVideo() {
        val video = gson.fromJson(
            """
            {
              "aid": 10,
              "bvid": "BV10",
              "pages": [
                {"cid": 101, "part": "上"},
                {"cid": 102, "part": "下"}
              ],
              "ugc_season": {
                "title": "深度合集",
                "sections": [
                  {
                    "episodes": [
                      {"aid": 10, "bvid": "BV10", "cid": 101, "title": "第1课"},
                      {"aid": 11, "bvid": "BV11", "cid": 111, "title": "第2课"}
                    ]
                  }
                ]
              }
            }
            """.trimIndent(),
            VideoModel::class.java
        )
        val model = EpisodeTreeBuilder.build(video, 10L, "BV10", 102L, "第1课")
        val tree = model as EpisodeTreeBuilder.PickerModel.Tree
        assertEquals("深度合集", tree.dialogTitle)
        assertEquals(2, tree.groups.size)
        // Current video inherits detail.pages; sibling has empty children for lazy fetch
        assertEquals(2, tree.groups[0].children.size)
        assertEquals("P2  下", tree.groups[0].children[1].label)
        assertEquals(0, tree.groups[1].children.size)
    }
}
