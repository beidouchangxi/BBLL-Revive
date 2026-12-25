package tv.bbll.revive.ui.adapter

import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.model.video.HistoryVideoModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.util.FormatUtils

/**
 * Centralized mappers from Bilibili API POJOs to UI [MediaCardItem].
 */
object MediaCardMapper {

    fun fromVideo(v: VideoModel, fallbackUpName: String = ""): MediaCardItem {
        val views = v.stat?.view ?: 0L
        val dm = v.stat?.danmaku ?: 0L
        return MediaCardItem(
            title = v.title.orEmpty(),
            coverUrl = if (!v.pic.isNullOrEmpty()) v.pic else v.cover.orEmpty(),
            upName = v.owner?.name.orEmpty().ifEmpty { fallbackUpName },
            pubTimeText = FormatUtils.formatRelativeTime(if (v.pubdate > 0L) v.pubdate else v.pub_time),
            playCountText = FormatUtils.formatCount(views),
            danmakuText = FormatUtils.formatCount(dm),
            durationText = FormatUtils.formatDuration(v.duration),
            bvid = v.bvid.orEmpty(),
            aid = v.aid,
            cid = v.cid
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
}
