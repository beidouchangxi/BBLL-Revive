package tv.bbll.revive.ui.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerDebugOverlayFormatterTest {

    @Test
    fun detectsSoftwareAndHardwareDecoders() {
        assertTrue(PlayerDebugOverlayController.isSoftwareDecoder("c2.android.av1.decoder"))
        assertTrue(PlayerDebugOverlayController.isSoftwareDecoder("OMX.google.aac.decoder"))
        assertTrue(PlayerDebugOverlayController.isSoftwareDecoder("libgav1"))
        assertFalse(PlayerDebugOverlayController.isSoftwareDecoder("OMX.MS.AVC.Decoder"))
        assertFalse(PlayerDebugOverlayController.isSoftwareDecoder("c2.mtk.hevc.decoder"))
        assertTrue(PlayerDebugOverlayController.formatDecoderWithMode("OMX.MS.AVC.Decoder").contains("[硬解]"))
        assertTrue(PlayerDebugOverlayController.formatDecoderWithMode("c2.android.av1.decoder").contains("[软解]"))
    }

    @Test
    fun classifiesColorRange() {
        assertTrue(
            PlayerDebugOverlayController.colorRangeLabel(MimeTypes.VIDEO_DOLBY_VISION, C.COLOR_TRANSFER_SDR) == "Dolby Vision"
        )
        assertTrue(
            PlayerDebugOverlayController.colorRangeLabel(MimeTypes.VIDEO_H265, C.COLOR_TRANSFER_ST2084) == "HDR10"
        )
        assertTrue(
            PlayerDebugOverlayController.colorRangeLabel(MimeTypes.VIDEO_H265, C.COLOR_TRANSFER_HLG) == "HLG"
        )
        assertTrue(
            PlayerDebugOverlayController.colorRangeLabel(MimeTypes.VIDEO_H264, C.COLOR_TRANSFER_SDR) == "SDR"
        )
    }

    @Test
    fun formatsFullDebugSnapshotWithBufferDecoderAndErrors() {
        val text = PlayerDebugOverlayController.formatSnapshot(
            PlayerDebugOverlayController.Snapshot(
                stateLabel = PlayerDebugOverlayController.playbackStateLabel(
                    playbackState = Player.STATE_READY,
                    isPlaying = true,
                    playWhenReady = true
                ),
                speed = 1.25f,
                positionMs = 83_000L,
                durationMs = 754_000L,
                isLive = false,
                streamType = "DASH",
                qualityId = 80,
                videoHost = "upos-sz-mirrorcos.bilivideo.com",
                audioHost = "upos-sz-mirrorcos.bilivideo.com",
                bufferedAheadMs = 28_400L,
                bufferedPercent = 14,
                rebufferCount = 2,
                totalRebufferMs = 3_500L,
                currentRebufferMs = 0L,
                bandwidthBps = 18_500_000L,
                videoWidth = 1920,
                videoHeight = 1080,
                videoFps = 60.0f,
                videoCodec = "avc1.640032",
                colorRangeLabel = "HDR10",
                videoBitrateBps = 4_820_000L,
                videoDecoderName = "OMX.MS.AVC.Decoder",
                droppedFrames = 3,
                renderedFrames = 1420,
                maxConsecutiveDroppedFrames = 2,
                audioCodec = "mp4a.40.2",
                audioChannels = 2,
                audioSampleRate = 48_000,
                audioBitrateBps = 192_000L,
                audioDecoderName = "OMX.google.aac.decoder",
                audioUnderrunCount = 1,
                fatalError = "ERROR_CODE_IO_BAD_HTTP_STATUS (HTTP 403)",
                loadError = "SocketTimeoutException: timeout",
                loadErrorCount = 2
            )
        )

        assertTrue(text.contains("状态: 播放中 | 1.25x | 01:23 / 12:34"))
        assertTrue(text.contains("流源: DASH qn=80 | CDN: upos-sz-mirrorcos.bilivideo.com"))
        assertTrue(text.contains("缓冲: 28.4s (14%) | 卡顿: 2次(累计 3.5s) | 带宽: 18.50 Mbps"))
        assertTrue(text.contains("视频: 1920x1080 @ 60.0fps | avc1.640032 (HDR10) | 4.82 Mbps"))
        assertTrue(text.contains("解码: OMX.MS.AVC.Decoder [硬解] | 丢帧: 3(最大连丢2) / 渲染: 1420"))
        assertTrue(text.contains("音频: mp4a.40.2 | 2ch 48.0kHz 192 kbps | OMX.google.aac.decoder [软解] | 欠载:1"))
        assertTrue(text.contains("错误: ERROR_CODE_IO_BAD_HTTP_STATUS (HTTP 403)"))
        assertTrue(text.contains("加载异常(2次): SocketTimeoutException: timeout"))
    }
}
