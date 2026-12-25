package tv.bbll.revive.ui.player

import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.model.video.VideoPvModel
import tv.bbll.revive.ui.dialog.EpisodePickerDialog

/**
 * Pure, UI-free builder that converts a [VideoModel] (pages + optional ugc_season) into either
 * a dual-pane tree model (for collections containing multi-page videos) or a flat episode list.
 * Shared by both [VideoPlayerFragment] and [tv.bbll.revive.ui.fragment.VideoDetailFragment].
 */
object EpisodeTreeBuilder {

    sealed class PickerModel {
        data class Tree(
            val dialogTitle: String,
            val groups: List<EpisodePickerDialog.EpisodeGroup>
        ) : PickerModel()

        data class Flat(
            val dialogTitle: String,
            val episodes: List<EpisodePickerDialog.EpisodeItem>
        ) : PickerModel()
    }

    fun mapPages(
        pages: List<VideoPvModel>,
        aid: Long,
        bvid: String
    ): List<EpisodePickerDialog.EpisodeItem> = pages.mapIndexed { idx, p ->
        val part = p.part.orEmpty().ifEmpty { "第 ${idx + 1} P" }
        EpisodePickerDialog.EpisodeItem(
            label = "P${idx + 1}  $part",
            aid = aid,
            bvid = bvid,
            cid = p.cid
        )
    }

    fun build(
        detail: VideoModel?,
        currentAid: Long,
        currentBvid: String,
        currentCid: Long,
        currentTitle: String
    ): PickerModel {
        val pages = detail?.pages.orEmpty()
        val sections = detail?.ugc_season?.sections.orEmpty()
        val allUgcEpisodes = sections.flatMap { it.episodes.orEmpty() }
        val hasNestedPages = allUgcEpisodes.isNotEmpty() && (
            pages.size > 1 ||
                allUgcEpisodes.any { (it.pages?.size ?: 0) > 1 }
            )

        if (hasNestedPages) {
            val groups = allUgcEpisodes.map { ep ->
                val epPages = when {
                    !ep.pages.isNullOrEmpty() -> ep.pages
                    ep.aid == currentAid && pages.isNotEmpty() -> pages
                    else -> emptyList()
                }
                val children = mapPages(epPages, ep.aid, ep.bvid.orEmpty())
                EpisodePickerDialog.EpisodeGroup(
                    title = ep.title.orEmpty(),
                    aid = ep.aid,
                    bvid = ep.bvid.orEmpty(),
                    cid = ep.cid,
                    children = children
                )
            }
            val dialogTitle = detail?.ugc_season?.title?.takeIf { it.isNotEmpty() } ?: "合集选集"
            return PickerModel.Tree(dialogTitle = dialogTitle, groups = groups)
        }

        val episodes = mutableListOf<EpisodePickerDialog.EpisodeItem>()
        if (pages.size > 1) {
            episodes.addAll(mapPages(pages, currentAid, currentBvid))
        }
        if (episodes.isEmpty() && allUgcEpisodes.isNotEmpty()) {
            allUgcEpisodes.forEachIndexed { idx, ep ->
                episodes.add(
                    EpisodePickerDialog.EpisodeItem(
                        label = "${idx + 1}. ${ep.title.orEmpty()}",
                        aid = ep.aid,
                        bvid = ep.bvid.orEmpty(),
                        cid = ep.cid
                    )
                )
            }
        }
        if (episodes.isEmpty()) {
            episodes.add(
                EpisodePickerDialog.EpisodeItem(
                    label = "P1  ${currentTitle.ifEmpty { "当前视频" }}",
                    aid = currentAid,
                    bvid = currentBvid,
                    cid = currentCid
                )
            )
        }
        val dialogTitle = detail?.ugc_season?.title?.takeIf { it.isNotEmpty() } ?: "选集 (${episodes.size})"
        return PickerModel.Flat(dialogTitle = dialogTitle, episodes = episodes)
    }
}
