package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.ui.adapter.MediaCardItem

class ContinuationPlannerTest {

    private val gson = Gson()

    @Test
    fun resolveOnEnded_noneReturnsNull() {
        val ctx = ContinuationPlanner.CurrentContext(
            aid = 1L,
            bvid = "BV1",
            cid = 10L,
            relatedCards = listOf(MediaCardItem("Next", "", "UP", bvid = "BV2", aid = 2L, cid = 20L))
        )
        assertNull(ContinuationPlanner.resolveOnEnded(AppPreferences.CONTINUATION_NONE, ctx))
    }

    @Test
    fun resolveOnEnded_recommendedPicksFirstDifferentRelatedCard() {
        val ctx = ContinuationPlanner.CurrentContext(
            aid = 1L,
            bvid = "BV1",
            cid = 10L,
            relatedCards = listOf(
                MediaCardItem("Self", "", "UP", bvid = "BV1", aid = 1L, cid = 10L),
                MediaCardItem("Other", "", "UP2", bvid = "BV2", aid = 2L, cid = 20L)
            )
        )
        val action = ContinuationPlanner.resolveOnEnded(AppPreferences.CONTINUATION_RECOMMENDED, ctx)
        val rec = action as ContinuationPlanner.NextAction.OpenRecommended
        assertEquals("BV2", rec.bvid)
        assertEquals("Other", rec.title)
    }

    @Test
    fun resolveAdjacent_pgcSkipsOrIncludesPvSectionsBasedOnMode() {
        val pgc = gson.fromJson(
            """
            {
              "season_title": "番剧名",
              "episodes": [
                {"id": 1001, "aid": 1, "bvid": "BV1", "cid": 11, "title": "1", "long_title": "第一话"},
                {"id": 1002, "aid": 2, "bvid": "BV2", "cid": 12, "title": "2", "long_title": "第二话"}
              ],
              "section": [
                {
                  "title": "PV",
                  "episodes": [
                    {"id": 2001, "aid": 3, "bvid": "BV3", "cid": 13, "title": "预告片"}
                  ]
                }
              ]
            }
            """.trimIndent(),
            EpisodesDetailModel::class.java
        )
        val ctx = ContinuationPlanner.CurrentContext(
            epId = 1002L,
            seasonId = 99L,
            cid = 12L,
            pgcDetail = pgc
        )

        // Playlist-next (excludes PV) stops at last main episode
        assertNull(ContinuationPlanner.resolveOnEnded(AppPreferences.CONTINUATION_PLAYLIST_NEXT, ctx))

        // Episode-and-PV continues into PV section
        val pvAction = ContinuationPlanner.resolveOnEnded(AppPreferences.CONTINUATION_EPISODE_AND_PV, ctx)
        val pgcNext = pvAction as ContinuationPlanner.NextAction.PlayPgcEpisode
        assertEquals(2001L, pgcNext.epId)
        assertEquals("番剧名 - PV - 预告片", pgcNext.title)
        assertTrue(pgcNext.isPgcEp)
    }

    @Test
    fun resolveAdjacent_advancesMultiPageAndUgcSeason() {
        val detail = gson.fromJson(
            """
            {
              "View": {
                "aid": 10,
                "bvid": "BV10",
                "pages": [
                  {"cid": 101, "part": "P1"},
                  {"cid": 102, "part": "P2"}
                ]
              }
            }
            """.trimIndent(),
            VideoDetailModel::class.java
        )
        val ctx = ContinuationPlanner.CurrentContext(aid = 10L, bvid = "BV10", cid = 101L, videoDetail = detail)
        val next = ContinuationPlanner.resolveAdjacent(ctx, delta = +1, includePvSections = false)
            as ContinuationPlanner.NextAction.PlayVideoPage
        assertEquals(102L, next.cid)
        assertEquals("P2  P2", next.title)
        assertEquals(false, next.reloadDetail)
    }
}
