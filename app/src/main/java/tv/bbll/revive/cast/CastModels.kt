package tv.bbll.revive.cast

data class CastPlayRequest(
    val aid: Long = 0L,
    val bvid: String = "",
    val cid: Long = 0L,
    val epId: Long = 0L,
    val seasonId: Long = 0L,
    val roomId: Long = 0L,
    val contentType: Int = 0,
    val title: String = "",
    val startPosSec: Long = 0L,
    val danmaku: Boolean? = null,
    val quality: Int? = null,
    val rawJson: String = ""
) {
    val isLive: Boolean
        get() = roomId > 0L || contentType == 3 || contentType == 4

    val isPgc: Boolean
        get() = epId > 0L || seasonId > 0L || contentType == 2
}

data class CastPlaybackState(
    val status: Int = STATUS_STOPPED,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val danmakuEnabled: Boolean = true,
    val aid: Long = 0L,
    val bvid: String = "",
    val cid: Long = 0L,
    val epId: Long = 0L,
    val title: String = ""
) {
    companion object {
        const val STATUS_STOPPED = 0
        const val STATUS_LOADING = 1
        const val STATUS_PLAYING = 2
        const val STATUS_PAUSED = 3
        const val STATUS_ENDED = 4
    }

    val dlnaTransportState: String
        get() = when (status) {
            STATUS_PLAYING -> "PLAYING"
            STATUS_PAUSED -> "PAUSED_PLAYBACK"
            STATUS_LOADING -> "TRANSITIONING"
            else -> "STOPPED"
        }
}

interface CastPlayerBridge {
    fun onCastPlay(request: CastPlayRequest)
    fun onCastPause()
    fun onCastResume()
    fun onCastSeek(positionMs: Long)
    fun onCastStop()
    fun onCastSetSpeed(speed: Float)
    fun onCastSetDanmaku(enabled: Boolean)
    fun onCastSetQuality(qn: Int)
    fun getCastPlaybackState(): CastPlaybackState
}
