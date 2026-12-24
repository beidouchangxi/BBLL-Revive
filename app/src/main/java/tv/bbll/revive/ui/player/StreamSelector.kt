package tv.bbll.revive.ui.player

import tv.bbll.revive.model.player.DashInfoModel
import tv.bbll.revive.model.player.DashMediaModel

/**
 * Pure, deterministic DASH video & audio stream selection honoring user quality,
 * codec (HEVC/AVC/AV1), and audio quality (Hi-Res/Dolby/192K/132K/64K) preferences.
 */
object StreamSelector {

    fun selectVideoStream(
        videos: List<DashMediaModel>,
        preferredQuality: Int,
        preferredCodec: String
    ): DashMediaModel? {
        if (videos.isEmpty()) return null
        val availableIds = videos.map { it.id }.distinct().sortedDescending()
        val targetQuality = availableIds.firstOrNull { it == preferredQuality }
            ?: availableIds.firstOrNull { it <= preferredQuality }
            ?: availableIds.last()

        val candidates = videos.filter { it.id == targetQuality }
        return candidates.firstOrNull { matchesCodec(it, preferredCodec) }
            ?: candidates.firstOrNull()
            ?: videos.first()
    }

    fun matchesCodec(stream: DashMediaModel, preferredCodec: String): Boolean {
        val codecs = stream.codecs.orEmpty().lowercase()
        return when (preferredCodec.uppercase()) {
            "HEVC", "H265" -> stream.codecid == 12 || codecs.startsWith("hev") || codecs.startsWith("hvc")
            "AVC", "H264" -> stream.codecid == 7 || codecs.startsWith("avc")
            "AV1" -> stream.codecid == 13 || codecs.startsWith("av01")
            else -> false
        }
    }

    fun selectAudioStream(
        dash: DashInfoModel,
        preferredAudio: String
    ): DashMediaModel? {
        val standardAudios = dash.audio.orEmpty()
        when (preferredAudio) {
            "Hi-Res" -> {
                dash.flac?.audio?.let { return it }
            }
            "杜比全景声" -> {
                dash.dolby?.audio?.firstOrNull()?.let { return it }
            }
            "192Kbps" -> {
                standardAudios.firstOrNull { it.id == 30280 }?.let { return it }
            }
            "132Kbps" -> {
                standardAudios.firstOrNull { it.id == 30232 }?.let { return it }
            }
            "64Kbps" -> {
                standardAudios.firstOrNull { it.id == 30216 }?.let { return it }
            }
        }
        return standardAudios.maxByOrNull { it.bandwidth } ?: standardAudios.firstOrNull()
    }
}
