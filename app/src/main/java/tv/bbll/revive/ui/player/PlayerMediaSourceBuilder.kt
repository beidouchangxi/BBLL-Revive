package tv.bbll.revive.ui.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import tv.bbll.revive.model.player.DashMediaModel
import tv.bbll.revive.model.player.PlayInfoModel

/**
 * Builds Media3 [MediaSource] instances for Bilibili VOD (DASH / DURL) and Live streams.
 */
@OptIn(UnstableApi::class)
object PlayerMediaSourceBuilder {

    data class BuiltSource(
        val mediaSource: MediaSource,
        val debugSummary: String,
        val streamType: String = "",
        val qualityId: Int = 0,
        val audioQualityId: Int = 0,
        val videoHost: String = "",
        val audioHost: String = "",
        val videoBandwidthBps: Long = 0L,
        val audioBandwidthBps: Long = 0L
    )

    fun buildVodSource(
        info: PlayInfoModel,
        userAgent: String,
        selectedQuality: Int,
        preferredCodec: String,
        preferredAudioQuality: String
    ): BuiltSource? {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "https://www.bilibili.com",
                    "Origin" to "https://www.bilibili.com"
                )
            )

        val dash = info.dash
        if (dash != null && !dash.video.isNullOrEmpty()) {
            val videoStream: DashMediaModel = StreamSelector.selectVideoStream(
                dash.video,
                selectedQuality,
                preferredCodec
            ) ?: dash.video.first()
            val videoUrl = videoStream.playableURLs().firstOrNull() ?: videoStream.base_url
            val audioStream = StreamSelector.selectAudioStream(dash, preferredAudioQuality)
            val videoSource = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)))

            val audioUrl = audioStream?.let { it.playableURLs().firstOrNull() ?: it.base_url }
            val source: MediaSource = if (audioStream != null && !audioUrl.isNullOrBlank()) {
                val audioSource = ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)))
                MergingMediaSource(videoSource, audioSource)
            } else {
                videoSource
            }
            val debug = "DASH ${videoStream.width}x${videoStream.height} ${videoStream.codecs} / audio=${audioStream?.id ?: 0}"
            return BuiltSource(
                mediaSource = source,
                debugSummary = debug,
                streamType = "DASH",
                qualityId = videoStream.id,
                audioQualityId = audioStream?.id ?: 0,
                videoHost = PlayerDebugOverlayController.extractHost(videoUrl),
                audioHost = PlayerDebugOverlayController.extractHost(audioUrl),
                videoBandwidthBps = videoStream.bandwidth.toLong().coerceAtLeast(0L),
                audioBandwidthBps = audioStream?.bandwidth?.toLong()?.coerceAtLeast(0L) ?: 0L
            )
        }

        if (!info.durl.isNullOrEmpty()) {
            val url = info.durl.first().url
            val source = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
            return BuiltSource(
                mediaSource = source,
                debugSummary = "DURL qn=${info.quality}",
                streamType = "DURL",
                qualityId = info.quality,
                videoHost = PlayerDebugOverlayController.extractHost(url)
            )
        }
        return null
    }

    fun buildLiveSource(url: String, userAgent: String): MediaSource {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(mapOf("Referer" to "https://live.bilibili.com"))
        return ProgressiveMediaSource.Factory(httpFactory)
            .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
    }
}
