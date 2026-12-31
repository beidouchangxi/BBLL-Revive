package tv.bbll.revive.ui.adapter

import tv.bbll.revive.model.lane.LaneItemModel
import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.model.search.SearchItemModel
import tv.bbll.revive.model.search.SearchType
import tv.bbll.revive.model.series.SeriesModel
import tv.bbll.revive.model.video.HistoryVideoModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.util.FormatUtils

/**
 * Centralized mappers from Bilibili API POJOs / ext models to UI [MediaCardItem].
 */
object MediaCardMapper {

    fun fromVideo(v: VideoModel, fallbackUpName: String = ""): MediaCardItem {
        val views = v.stat?.view ?: 0L
        val dm = v.stat?.danmaku ?: 0L
        val pubSec = if (v.pubdate > 0L) v.pubdate else v.pub_time
        return MediaCardItem(
            title = v.title.orEmpty(),
            coverUrl = if (!v.pic.isNullOrEmpty()) v.pic else v.cover.orEmpty(),
            upName = v.owner?.name.orEmpty().ifEmpty { fallbackUpName },
            pubTimeText = FormatUtils.formatRelativeTime(pubSec),
            playCountText = FormatUtils.formatCount(views),
            danmakuText = FormatUtils.formatCount(dm),
            durationText = FormatUtils.formatDuration(v.duration),
            bvid = v.bvid.orEmpty(),
            aid = v.aid,
            cid = v.cid,
            pubTimestampSec = pubSec
        )
    }

    fun fromHistory(h: HistoryVideoModel): MediaCardItem {
        val resume = if (h.progress > 0L && (h.duration <= 0L || h.progress < h.duration - 5L)) h.progress else 0L
        val durLabel = if (h.progress > 0L && h.duration > 0L) {
            "${FormatUtils.formatDuration(h.progress)}/${FormatUtils.formatDuration(h.duration)}"
        } else {
            FormatUtils.formatDuration(h.duration)
        }
        return MediaCardItem(
            title = h.title.orEmpty(),
            coverUrl = h.cover.orEmpty(),
            upName = h.author_name.orEmpty(),
            pubTimeText = FormatUtils.formatRelativeTime(h.view_at),
            durationText = durLabel,
            bvid = h.history?.bvid.orEmpty(),
            aid = h.history?.oid ?: 0L,
            cid = h.history?.cid ?: 0L,
            resumeSec = resume,
            extraId = "archive_${h.history?.oid ?: h.kid}"
        )
    }

    fun fromFavorite(m: HistoryVideoModel): MediaCardItem = MediaCardItem(
        title = m.title.orEmpty(),
        coverUrl = m.cover.orEmpty(),
        upName = m.author_name.orEmpty(),
        pubTimeText = FormatUtils.formatRelativeTime(m.fav_time),
        durationText = FormatUtils.formatDuration(m.duration),
        bvid = m.bvid.orEmpty(),
        aid = m.history?.oid ?: 0L
    )

    fun fromLiveRoom(r: LiveRoomItem): MediaCardItem = MediaCardItem(
        title = r.title.orEmpty(),
        coverUrl = r.cover.orEmpty(),
        upName = r.uname.orEmpty(),
        playCountText = FormatUtils.formatCount(r.online),
        durationText = r.area_v2_name.orEmpty(),
        bvid = r.uid.orEmpty(),
        isLive = true,
        roomId = r.roomid
    )

    fun fromLiveRoomEntry(r: BiliExtApi.LiveRoomEntry): MediaCardItem = MediaCardItem(
        title = r.title,
        coverUrl = r.cover,
        upName = r.uname,
        playCountText = r.watchedText.ifEmpty { FormatUtils.formatCount(r.online) },
        durationText = r.areaName,
        bvid = if (r.uid > 0L) r.uid.toString() else "",
        isLive = true,
        roomId = r.roomId
    )

    fun fromLaneItem(s: LaneItemModel): MediaCardItem = MediaCardItem(
        title = s.title.orEmpty(),
        coverUrl = s.cover.orEmpty(),
        upName = s.subTitle.orEmpty().ifEmpty { s.desc.orEmpty() },
        durationText = s.new_ep?.index_show.orEmpty(),
        aid = s.oid
    )

    fun fromFollowingSeries(s: SeriesModel): MediaCardItem = MediaCardItem(
        title = s.title.orEmpty(),
        coverUrl = s.horizontal_cover_16_9.orEmpty().ifEmpty { s.cover.orEmpty() },
        upName = s.progress.orEmpty().ifEmpty { s.new_ep?.index_show.orEmpty() },
        durationText = s.badge.orEmpty(),
        aid = s.first_ep,
        seasonId = s.season_id
    )

    fun fromUserVideo(v: BiliExtApi.UserVideoEntry, fallbackAuthor: String = ""): MediaCardItem = MediaCardItem(
        title = v.title,
        coverUrl = v.cover,
        upName = v.author.ifEmpty { fallbackAuthor },
        pubTimeText = FormatUtils.formatRelativeTime(v.createdSec),
        playCountText = FormatUtils.formatCount(v.playCount),
        danmakuText = FormatUtils.formatCount(v.danmakuCount),
        durationText = v.durationText,
        bvid = v.bvid,
        aid = v.aid,
        cid = 0L,
        pubTimestampSec = v.createdSec
    )

    fun fromCollectionVideo(v: BiliExtApi.CollectionVideoEntry, upName: String): MediaCardItem = MediaCardItem(
        title = v.title,
        coverUrl = v.cover,
        upName = upName,
        playCountText = FormatUtils.formatCount(v.viewCount),
        durationText = FormatUtils.formatDuration(v.durationSec),
        bvid = v.bvid,
        aid = v.aid,
        cid = 0L
    )

    fun fromSpaceDynamicVideo(v: BiliExtApi.SpaceDynamicVideo, upName: String): MediaCardItem = MediaCardItem(
        title = v.title,
        coverUrl = v.cover,
        upName = upName,
        playCountText = v.playText,
        danmakuText = v.danmakuText,
        durationText = v.durationText,
        bvid = v.bvid,
        aid = v.aid,
        cid = 0L
    )

    fun fromSearchItem(s: SearchItemModel, searchType: SearchType, cleanTitle: String): MediaCardItem {
        val cover = when (searchType) {
            SearchType.User -> s.upic.orEmpty().ifEmpty { s.pic.orEmpty() }
            SearchType.Animation, SearchType.FilmAndTv, SearchType.LiveRoom -> s.cover.orEmpty().ifEmpty { s.pic.orEmpty() }
            else -> s.pic.orEmpty()
        }
        val ownerText = when (searchType) {
            SearchType.LiveRoom -> s.uname.orEmpty()
            SearchType.User -> s.desc.orEmpty()
            SearchType.Animation, SearchType.FilmAndTv -> s.index_show.orEmpty()
            else -> s.author.orEmpty()
        }
        return MediaCardItem(
            title = cleanTitle,
            coverUrl = cover,
            upName = ownerText,
            pubTimeText = if (searchType == SearchType.Video) FormatUtils.formatRelativeTime(s.pubdate) else "",
            playCountText = if (searchType == SearchType.Video) FormatUtils.formatCount(s.play) else "",
            danmakuText = if (searchType == SearchType.Video) FormatUtils.formatCount(s.video_review) else "",
            durationText = if (searchType == SearchType.Video) s.duration.orEmpty() else s.index_show.orEmpty(),
            bvid = if (searchType == SearchType.User) s.mid.orEmpty() else s.bvid.orEmpty(),
            aid = if (s.aid > 0L) s.aid else s.id,
            isLive = (searchType == SearchType.LiveRoom),
            roomId = s.roomid
        )
    }
}
