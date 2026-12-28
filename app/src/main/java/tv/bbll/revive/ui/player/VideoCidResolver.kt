package tv.bbll.revive.ui.player

import tv.bbll.revive.model.video.VideoModel

/**
 * Validates a caller-provided VOD CID (e.g. from watch history) against the latest
 * [VideoModel] returned by `view/detail`. When an uploader replaces or re-uploads a video,
 * `aid`/`bvid` stay unchanged while `cid` changes; this helper detects the stale CID
 * and provides the current valid fallback CID.
 */
object VideoCidResolver {

    const val STALE_CID_TOAST = "原视频源已失效（UP 主可能重传了稿件），已自动切换至最新版本播放"

    data class Resolution(
        val cid: Long,
        val wasStale: Boolean,
        val staleCid: Long = 0L
    )

    fun resolve(requestedCid: Long, viewInfo: VideoModel?): Resolution {
        if (viewInfo == null) {
            return Resolution(cid = requestedCid, wasStale = false)
        }
        val validPageCids = viewInfo.pages.orEmpty()
            .map { it.cid }
            .filter { it > 0L }
        val fallbackCid = when {
            viewInfo.cid > 0L -> viewInfo.cid
            validPageCids.isNotEmpty() -> validPageCids.first()
            else -> 0L
        }
        if (requestedCid <= 0L) {
            return Resolution(cid = fallbackCid, wasStale = false)
        }
        if (fallbackCid <= 0L) {
            return Resolution(cid = requestedCid, wasStale = false)
        }
        val matchesCurrent = (viewInfo.cid > 0L && requestedCid == viewInfo.cid) ||
            (requestedCid in validPageCids)
        return if (matchesCurrent) {
            Resolution(cid = requestedCid, wasStale = false)
        } else {
            Resolution(cid = fallbackCid, wasStale = true, staleCid = requestedCid)
        }
    }
}
