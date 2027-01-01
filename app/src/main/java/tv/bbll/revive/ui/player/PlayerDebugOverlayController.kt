package tv.bbll.revive.ui.player

import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import tv.bbll.revive.util.FormatUtils
import java.io.IOException
import java.util.Locale

/**
 * Manages the realtime playback debug overlay (buffer health, video/audio decoder & drop stats,
 * network throughput, stream CDN info, and fatal/load errors).
 *
 * Refreshes at 500ms intervals only while the overlay is visible.
 */
@OptIn(UnstableApi::class)
class PlayerDebugOverlayController(
    private val container: View,
    private val textView: TextView,
    private val handler: Handler
) {
    data class StreamSourceMeta(
        val streamType: String = "",
        val qualityId: Int = 0,
        val videoHost: String = "",
        val audioHost: String = "",
        val videoBandwidthBps: Long = 0L,
        val audioBandwidthBps: Long = 0L,
        val isLive: Boolean = false
    )

    data class Snapshot(
        val stateLabel: String,
        val speed: Float,
        val positionMs: Long,
        val durationMs: Long,
        val isLive: Boolean,
        val streamType: String,
        val qualityId: Int,
        val videoHost: String,
        val audioHost: String,
        val bufferedAheadMs: Long,
        val bufferedPercent: Int,
        val rebufferCount: Int,
        val totalRebufferMs: Long,
        val currentRebufferMs: Long,
        val bandwidthBps: Long,
        val videoWidth: Int,
        val videoHeight: Int,
        val videoFps: Float,
        val videoCodec: String,
        val colorRangeLabel: String,
        val videoBitrateBps: Long,
        val videoDecoderName: String,
        val droppedFrames: Int,
        val renderedFrames: Int,
        val maxConsecutiveDroppedFrames: Int,
        val audioCodec: String,
        val audioChannels: Int,
        val audioSampleRate: Int,
        val audioBitrateBps: Long,
        val audioDecoderName: String,
        val audioUnderrunCount: Int,
        val fatalError: String,
        val loadError: String,
        val loadErrorCount: Int
    )

    private var player: ExoPlayer? = null
    private var visible: Boolean = false
    private var sourceMeta = StreamSourceMeta()

    private var videoDecoderName: String = ""
    private var audioDecoderName: String = ""
    private var hasRenderedFirstFrame: Boolean = false
    private var rebufferCount: Int = 0
    private var rebufferStartElapsedMs: Long = 0L
    private var totalRebufferMs: Long = 0L
    private var bandwidthEstimateBps: Long = 0L
    private var audioUnderrunCount: Int = 0
    private var fatalErrorSummary: String = ""
    private var loadErrorSummary: String = ""
    private var loadErrorCount: Int = 0

    private val analyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            videoDecoderName = decoderName
            renderNowIfVisible()
        }

        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long
        ) {
            audioDecoderName = decoderName
            renderNowIfVisible()
        }

        override fun onRenderedFirstFrame(
            eventTime: AnalyticsListener.EventTime,
            output: Any,
            renderTimeMs: Long
        ) {
            hasRenderedFirstFrame = true
            finishRebufferIfActive()
            renderNowIfVisible()
        }

        override fun onPlaybackStateChanged(
            eventTime: AnalyticsListener.EventTime,
            state: Int
        ) {
            if (state == Player.STATE_BUFFERING) {
                if (hasRenderedFirstFrame && rebufferStartElapsedMs == 0L) {
                    rebufferCount++
                    rebufferStartElapsedMs = SystemClock.elapsedRealtime()
                }
            } else {
                finishRebufferIfActive()
                if (state == Player.STATE_READY) {
                    fatalErrorSummary = ""
                }
            }
            renderNowIfVisible()
        }

        override fun onBandwidthEstimate(
            eventTime: AnalyticsListener.EventTime,
            totalLoadTimeMs: Int,
            totalBytesLoaded: Long,
            bitrateEstimate: Long
        ) {
            if (bitrateEstimate > 0L) {
                bandwidthEstimateBps = bitrateEstimate
            } else if (totalLoadTimeMs > 0 && totalBytesLoaded > 0L) {
                bandwidthEstimateBps = (totalBytesLoaded * 8_000L) / totalLoadTimeMs
            }
        }

        override fun onLoadCompleted(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData
        ) {
            if (loadEventInfo.loadDurationMs > 0L && loadEventInfo.bytesLoaded > 0L) {
                val sampleBps = (loadEventInfo.bytesLoaded * 8_000L) / loadEventInfo.loadDurationMs
                if (sampleBps > 0L) {
                    bandwidthEstimateBps = if (bandwidthEstimateBps <= 0L) {
                        sampleBps
                    } else {
                        ((bandwidthEstimateBps * 7L) + (sampleBps * 3L)) / 10L
                    }
                }
            }
        }

        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: IOException,
            wasCanceled: Boolean
        ) {
            if (wasCanceled) return
            loadErrorCount++
            val cause = error.cause ?: error
            val detail = cause.message?.take(90).orEmpty()
            loadErrorSummary = if (detail.isNotEmpty()) {
                "${cause.javaClass.simpleName}: $detail"
            } else {
                cause.javaClass.simpleName
            }
            renderNowIfVisible()
        }

        override fun onPlayerError(
            eventTime: AnalyticsListener.EventTime,
            error: PlaybackException
        ) {
            finishRebufferIfActive()
            fatalErrorSummary = formatPlaybackException(error)
            renderNowIfVisible()
        }

        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long
        ) {
            audioUnderrunCount++
        }
    }

    private val refreshTicker = object : Runnable {
        override fun run() {
            if (!visible) return
            renderNow()
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    fun attachPlayer(exoPlayer: ExoPlayer) {
        detachPlayer()
        player = exoPlayer
        exoPlayer.addAnalyticsListener(analyticsListener)
        renderNowIfVisible()
    }

    fun setVisible(show: Boolean) {
        visible = show
        container.visibility = if (show) View.VISIBLE else View.GONE
        handler.removeCallbacks(refreshTicker)
        if (show) {
            renderNow()
            handler.postDelayed(refreshTicker, REFRESH_INTERVAL_MS)
        }
    }

    fun setSourceMeta(meta: StreamSourceMeta) {
        sourceMeta = meta
        videoDecoderName = ""
        audioDecoderName = ""
        hasRenderedFirstFrame = false
        rebufferCount = 0
        rebufferStartElapsedMs = 0L
        totalRebufferMs = 0L
        audioUnderrunCount = 0
        fatalErrorSummary = ""
        loadErrorSummary = ""
        loadErrorCount = 0
        renderNowIfVisible()
    }

    fun reportExternalError(message: String) {
        fatalErrorSummary = message.trim()
        renderNowIfVisible()
    }

    fun release() {
        handler.removeCallbacks(refreshTicker)
        detachPlayer()
    }

    private fun detachPlayer() {
        player?.removeAnalyticsListener(analyticsListener)
        player = null
    }

    private fun finishRebufferIfActive() {
        if (rebufferStartElapsedMs > 0L) {
            val delta = (SystemClock.elapsedRealtime() - rebufferStartElapsedMs).coerceAtLeast(0L)
            totalRebufferMs += delta
            rebufferStartElapsedMs = 0L
        }
    }

    private fun renderNowIfVisible() {
        if (visible) {
            renderNow()
        }
    }

    private fun renderNow() {
        val snapshot = captureSnapshot()
        textView.text = formatSnapshot(snapshot)
    }

    private fun captureSnapshot(): Snapshot {
        val p = player
        val videoFormat = p?.videoFormat
        val audioFormat = p?.audioFormat
        val videoSize = p?.videoSize
        val counters = p?.videoDecoderCounters
        counters?.ensureUpdated()

        val width = when {
            videoSize != null && videoSize.width > 0 -> videoSize.width
            videoFormat != null && videoFormat.width > 0 -> videoFormat.width
            else -> 0
        }
        val height = when {
            videoSize != null && videoSize.height > 0 -> videoSize.height
            videoFormat != null && videoFormat.height > 0 -> videoFormat.height
            else -> 0
        }
        val fps = videoFormat?.frameRate?.takeIf { it > 0f } ?: 0f
        val videoCodec = videoFormat?.codecs?.takeIf { it.isNotBlank() }
            ?: videoFormat?.sampleMimeType?.removePrefix("video/").orEmpty()
        val videoBitrate = when {
            videoFormat != null && videoFormat.bitrate > 0 -> videoFormat.bitrate.toLong()
            else -> sourceMeta.videoBandwidthBps
        }
        val audioCodec = audioFormat?.codecs?.takeIf { it.isNotBlank() }
            ?: audioFormat?.sampleMimeType?.removePrefix("audio/").orEmpty()
        val audioBitrate = when {
            audioFormat != null && audioFormat.bitrate > 0 -> audioFormat.bitrate.toLong()
            else -> sourceMeta.audioBandwidthBps
        }
        val currentRebufferMs = if (rebufferStartElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - rebufferStartElapsedMs).coerceAtLeast(0L)
        } else {
            0L
        }

        val stateLabel = if (p == null) {
            "未初始化"
        } else {
            playbackStateLabel(p.playbackState, p.isPlaying, p.playWhenReady)
        }

        return Snapshot(
            stateLabel = stateLabel,
            speed = p?.playbackParameters?.speed ?: 1.0f,
            positionMs = p?.currentPosition?.coerceAtLeast(0L) ?: 0L,
            durationMs = p?.duration?.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L,
            isLive = sourceMeta.isLive,
            streamType = sourceMeta.streamType,
            qualityId = sourceMeta.qualityId,
            videoHost = sourceMeta.videoHost,
            audioHost = sourceMeta.audioHost,
            bufferedAheadMs = p?.totalBufferedDuration?.coerceAtLeast(0L) ?: 0L,
            bufferedPercent = p?.bufferedPercentage?.coerceIn(0, 100) ?: 0,
            rebufferCount = rebufferCount,
            totalRebufferMs = totalRebufferMs + currentRebufferMs,
            currentRebufferMs = currentRebufferMs,
            bandwidthBps = bandwidthEstimateBps,
            videoWidth = width,
            videoHeight = height,
            videoFps = fps,
            videoCodec = videoCodec,
            colorRangeLabel = colorRangeLabel(
                sampleMimeType = videoFormat?.sampleMimeType,
                colorTransfer = videoFormat?.colorInfo?.colorTransfer ?: C.INDEX_UNSET
            ),
            videoBitrateBps = videoBitrate,
            videoDecoderName = videoDecoderName,
            droppedFrames = counters?.droppedBufferCount ?: 0,
            renderedFrames = counters?.renderedOutputBufferCount ?: 0,
            maxConsecutiveDroppedFrames = counters?.maxConsecutiveDroppedBufferCount ?: 0,
            audioCodec = audioCodec,
            audioChannels = audioFormat?.channelCount?.takeIf { it > 0 } ?: 0,
            audioSampleRate = audioFormat?.sampleRate?.takeIf { it > 0 } ?: 0,
            audioBitrateBps = audioBitrate,
            audioDecoderName = audioDecoderName,
            audioUnderrunCount = audioUnderrunCount,
            fatalError = fatalErrorSummary,
            loadError = loadErrorSummary,
            loadErrorCount = loadErrorCount
        )
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 500L

        internal fun playbackStateLabel(
            playbackState: Int,
            isPlaying: Boolean,
            playWhenReady: Boolean
        ): String = when (playbackState) {
            Player.STATE_BUFFERING -> if (playWhenReady) "缓冲中" else "缓冲中(暂停)"
            Player.STATE_READY -> if (isPlaying) "播放中" else "已暂停"
            Player.STATE_ENDED -> "已结束"
            else -> "空闲"
        }

        internal fun colorRangeLabel(sampleMimeType: String?, colorTransfer: Int): String {
            if (sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) return "Dolby Vision"
            return when (colorTransfer) {
                C.COLOR_TRANSFER_ST2084 -> "HDR10"
                C.COLOR_TRANSFER_HLG -> "HLG"
                else -> "SDR"
            }
        }

        internal fun isSoftwareDecoder(decoderName: String): Boolean {
            if (decoderName.isBlank()) return false
            val lower = decoderName.lowercase(Locale.US)
            return lower.startsWith("c2.android.") ||
                lower.startsWith("omx.google.") ||
                lower.contains("ffmpeg") ||
                lower.contains("dav1d") ||
                lower.contains("libgav1") ||
                lower.contains(".sw.") ||
                lower.contains("_sw_") ||
                lower.contains("software")
        }

        internal fun formatDecoderWithMode(decoderName: String): String {
            if (decoderName.isBlank()) return "待初始化"
            val mode = if (isSoftwareDecoder(decoderName)) "软解" else "硬解"
            return "$decoderName [$mode]"
        }

        internal fun formatBitrate(bps: Long): String {
            if (bps <= 0L) return "-"
            return if (bps >= 1_000_000L) {
                String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
            } else {
                String.format(Locale.US, "%.0f kbps", bps / 1_000.0)
            }
        }

        internal fun extractHost(url: String?): String {
            if (url.isNullOrBlank()) return ""
            return runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
        }

        internal fun formatPlaybackException(error: PlaybackException): String {
            val cause = error.cause
            val causeText = when {
                cause == null -> ""
                !cause.message.isNullOrBlank() -> "${cause.javaClass.simpleName}: ${cause.message!!.take(100)}"
                else -> cause.javaClass.simpleName
            }
            return if (causeText.isNotEmpty()) {
                "${error.errorCodeName} ($causeText)"
            } else {
                error.errorCodeName
            }
        }

        internal fun formatSnapshot(s: Snapshot): String = buildString {
            // 1. State / Speed / Position
            val speedStr = if (s.speed % 1.0f == 0.0f) {
                String.format(Locale.US, "%.1fx", s.speed)
            } else {
                String.format(Locale.US, "%.2f", s.speed).trimEnd('0').trimEnd('.') + "x"
            }
            val timeStr = if (s.isLive) {
                "LIVE ${FormatUtils.formatDuration(s.positionMs / 1000L)}"
            } else {
                val pos = FormatUtils.formatDuration(s.positionMs / 1000L)
                val dur = if (s.durationMs > 0L) FormatUtils.formatDuration(s.durationMs / 1000L) else "--:--"
                "$pos / $dur"
            }
            appendLine("状态: ${s.stateLabel} | $speedStr | $timeStr")

            // 2. Stream source & CDN
            val streamDesc = buildString {
                append(s.streamType.ifBlank { if (s.isLive) "LIVE" else "VOD" })
                if (s.qualityId > 0) append(" qn=${s.qualityId}")
                if (s.videoHost.isNotBlank()) append(" | CDN: ${s.videoHost}")
            }
            appendLine("流源: $streamDesc")

            // 3. Buffer & Network
            val bufSec = String.format(Locale.US, "%.1fs", s.bufferedAheadMs / 1000.0)
            val bufPct = if (!s.isLive && s.durationMs > 0L) " (${s.bufferedPercent}%)" else ""
            val rebufStr = if (s.rebufferCount > 0) {
                val totalSec = String.format(Locale.US, "%.1fs", s.totalRebufferMs / 1000.0)
                if (s.currentRebufferMs > 0L) {
                    "卡顿: ${s.rebufferCount}次(当前 ${String.format(Locale.US, "%.1fs", s.currentRebufferMs / 1000.0)} / 累计 $totalSec)"
                } else {
                    "卡顿: ${s.rebufferCount}次(累计 $totalSec)"
                }
            } else {
                "卡顿: 0次"
            }
            val bwStr = formatBitrate(s.bandwidthBps)
            appendLine("缓冲: $bufSec$bufPct | $rebufStr | 带宽: $bwStr")

            // 4. Video format
            val resStr = if (s.videoWidth > 0 && s.videoHeight > 0) "${s.videoWidth}x${s.videoHeight}" else "-"
            val fpsStr = if (s.videoFps > 0f) String.format(Locale.US, " @ %.1ffps", s.videoFps) else ""
            val vCodec = s.videoCodec.ifBlank { "-" }
            val vBitrate = formatBitrate(s.videoBitrateBps)
            appendLine("视频: $resStr$fpsStr | $vCodec (${s.colorRangeLabel}) | $vBitrate")

            // 5. Video decoder & frame drops
            val vDec = formatDecoderWithMode(s.videoDecoderName)
            val dropExtra = if (s.maxConsecutiveDroppedFrames > 0) {
                "(最大连丢${s.maxConsecutiveDroppedFrames})"
            } else {
                ""
            }
            appendLine("解码: $vDec | 丢帧: ${s.droppedFrames}$dropExtra / 渲染: ${s.renderedFrames}")

            // 6. Audio format & decoder
            val aCodec = s.audioCodec.ifBlank { "-" }
            val aSpec = buildList {
                if (s.audioChannels > 0) add("${s.audioChannels}ch")
                if (s.audioSampleRate > 0) {
                    add(String.format(Locale.US, "%.1fkHz", s.audioSampleRate / 1000.0))
                }
                if (s.audioBitrateBps > 0L) add(formatBitrate(s.audioBitrateBps))
            }.joinToString(" ")
            val aDec = formatDecoderWithMode(s.audioDecoderName)
            val underrun = if (s.audioUnderrunCount > 0) " | 欠载:${s.audioUnderrunCount}" else ""
            val aMid = if (aSpec.isNotEmpty()) " | $aSpec" else ""
            append("音频: $aCodec$aMid | $aDec$underrun")

            // 7. Errors (only when present so normal playback stays compact)
            if (s.fatalError.isNotBlank()) {
                appendLine()
                append("错误: ${s.fatalError}")
            }
            if (s.loadError.isNotBlank()) {
                appendLine()
                append("加载异常(${s.loadErrorCount}次): ${s.loadError}")
            }
        }
    }
}
