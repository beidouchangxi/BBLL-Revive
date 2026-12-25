package tv.bbll.revive.ui.player

import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.ui.adapter.MediaCardItem

/**
 * Pure playback continuation & adjacent-episode resolution logic shared by unit tests and player.
 */
object ContinuationPlanner {

    sealed class NextAction {
        data class PlayPgcEpisode(
            val epId: Long,
            val seasonId: Long,
            val aid: Long,
            val bvid: String,
            val cid: Long,
            val title: String,
            val isPgcEp: Boolean
        ) : NextAction()

        data class PlayVideoPage(
            val aid: Long,
            val bvid: String,
            val cid: Long,
            val title: String,
            val reloadDetail: Boolean
        ) : NextAction()

        data class OpenRecommended(
            val bvid: String,
            val aid: Long,
            val cid: Long,
            val title: String,
            val upName: String
        ) : NextAction()
    }

    data class CurrentContext(
        val isLive: Boolean = false,
        val aid: Long = 0L,
        val bvid: String = "",
        val cid: Long = 0L,
        val epId: Long = 0L,
        val seasonId: Long = 0L,
        val pgcDetail: EpisodesDetailModel? = null,
        val videoDetail: VideoDetailModel? = null,
        val relatedCards: List<MediaCardItem> = emptyList()
    )

    fun resolveOnEnded(
        continuationPlayType: Int,
        ctx: CurrentContext
    ): NextAction? = when (continuationPlayType) {
        AppPreferences.CONTINUATION_RECOMMENDED -> {
            resolveRecommended(ctx) ?: resolveAdjacent(ctx, delta = +1, includePvSections = false)
        }
        AppPreferences.CONTINUATION_PLAYLIST_NEXT -> {
            resolveAdjacent(ctx, delta = +1, includePvSections = false)
        }
        AppPreferences.CONTINUATION_EPISODE_AND_PV -> {
            resolveAdjacent(ctx, delta = +1, includePvSections = true)
        }
        else -> null
    }

    fun resolveRecommended(ctx: CurrentContext): NextAction.OpenRecommended? {
        val nextCard = ctx.relatedCards.firstOrNull {
            (it.bvid.isNotEmpty() && it.bvid != ctx.bvid) || (it.aid > 0L && it.aid != ctx.aid)
        }
        if (nextCard != null) {
            return NextAction.OpenRecommended(
                bvid = nextCard.bvid,
                aid = nextCard.aid,
                cid = nextCard.cid,
                title = nextCard.title,
                upName = nextCard.upName
            )
        }
        val fallback = ctx.videoDetail?.related.orEmpty().firstOrNull {
            (!it.bvid.isNullOrEmpty() && it.bvid != ctx.bvid) || (it.aid > 0L && it.aid != ctx.aid)
        }
        if (fallback != null) {
            return NextAction.OpenRecommended(
                bvid = fallback.bvid.orEmpty(),
                aid = fallback.aid,
                cid = fallback.cid,
                title = fallback.title.orEmpty(),
                upName = fallback.owner?.name.orEmpty()
            )
        }
        return null
    }

    fun resolveAdjacent(
        ctx: CurrentContext,
        delta: Int,
        includePvSections: Boolean
    ): NextAction? {
        if (ctx.isLive) return null
        val pgcDetail = ctx.pgcDetail
        if (pgcDetail != null && (ctx.epId > 0L || ctx.seasonId > 0L)) {
            val seasonTitle = pgcDetail.season_title.orEmpty()
            val combined = mutableListOf<NextAction.PlayPgcEpisode>()
            pgcDetail.episodes.orEmpty().forEach { ep ->
                val epTitle = ep.long_title.orEmpty().ifEmpty { ep.title.orEmpty() }
                combined.add(
                    NextAction.PlayPgcEpisode(
                        epId = ep.id,
                        seasonId = ctx.seasonId,
                        aid = ep.aid,
                        bvid = ep.bvid.orEmpty(),
                        cid = ep.cid,
                        title = listOf(seasonTitle, epTitle).filter { it.isNotEmpty() }.joinToString(" - "),
                        isPgcEp = true
                    )
                )
            }
            if (includePvSections) {
                pgcDetail.section.orEmpty().forEach { sec ->
                    val secTitle = sec.title.orEmpty()
                    sec.episodes.orEmpty().forEach { pv ->
                        val pvTitle = pv.title.orEmpty()
                        combined.add(
                            NextAction.PlayPgcEpisode(
                                epId = pv.id,
                                seasonId = ctx.seasonId,
                                aid = pv.aid,
                                bvid = pv.bvid.orEmpty(),
                                cid = pv.cid,
                                title = listOf(seasonTitle, secTitle, pvTitle)
                                    .filter { it.isNotEmpty() }
                                    .joinToString(" - "),
                                isPgcEp = pv.id > 0L
                            )
                        )
                    }
                }
            }
            if (combined.size > 1) {
                val idx = combined.indexOfFirst {
                    (ctx.epId > 0L && it.epId == ctx.epId) ||
                        (ctx.cid > 0L && it.cid == ctx.cid)
                }
                val next = if (idx >= 0) combined.getOrNull(idx + delta) else null
                if (next != null) return next
            }
        }

        val pages = ctx.videoDetail?.view?.pages.orEmpty()
        if (pages.size > 1) {
            val idx = pages.indexOfFirst { it.cid == ctx.cid }
            val next = if (idx >= 0) pages.getOrNull(idx + delta) else null
            if (next != null) {
                return NextAction.PlayVideoPage(
                    aid = ctx.aid,
                    bvid = ctx.bvid,
                    cid = next.cid,
                    title = "P${idx + delta + 1}  ${next.part.orEmpty()}",
                    reloadDetail = false
                )
            }
        }

        val ugcEps = ctx.videoDetail?.view?.ugc_season?.sections.orEmpty().flatMap { it.episodes.orEmpty() }
        if (ugcEps.size > 1) {
            val idx = ugcEps.indexOfFirst { it.cid == ctx.cid || (it.aid > 0L && it.aid == ctx.aid) }
            val next = if (idx >= 0) ugcEps.getOrNull(idx + delta) else null
            if (next != null) {
                return NextAction.PlayVideoPage(
                    aid = next.aid,
                    bvid = next.bvid.orEmpty(),
                    cid = next.cid,
                    title = next.title.orEmpty(),
                    reloadDetail = true
                )
            }
        }
        return null
    }
}
