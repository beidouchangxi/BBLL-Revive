package tv.bbll.revive.util

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.StatFs
import android.view.Display
import java.util.Locale

/**
 * Inspects Android TV / projector hardware capabilities relevant to Bilibili playback:
 * - Video hardware decoders (H.264/AVC, H.265/HEVC, AV1, VP9) & max supported resolutions
 * - Display HDR capabilities (Dolby Vision, HDR10, HDR10+, HLG) & refresh rate
 * - Audio decoders (AAC, FLAC, AC-3, Dolby Digital Plus / E-AC3 / JOC)
 * - RAM & internal storage headroom
 */
object DeviceCapabilityDetector {

    data class CodecSupport(
        val label: String,
        val mimeType: String,
        val hasHardware: Boolean,
        val hasSoftware: Boolean,
        val maxResolution: String,
        val decoderName: String
    ) {
        fun shortBadge(): String = when {
            hasHardware && maxResolution.isNotEmpty() -> "$label($maxResolution)"
            hasHardware -> "$label(硬)"
            hasSoftware -> "$label(软)"
            else -> "$label(无)"
        }
    }

    data class AudioCodecSupport(
        val label: String,
        val mimeType: String,
        val supported: Boolean,
        val decoderName: String
    )

    data class DeviceReport(
        val videoCodecs: List<CodecSupport>,
        val hdrFormats: List<String>,
        val refreshRateHz: Int,
        val audioCodecs: List<AudioCodecSupport>,
        val memorySummary: String,
        val storageSummary: String
    ) {
        fun videoSummary(): String = videoCodecs.joinToString(" · ") { it.shortBadge() }

        fun hdrSummary(): String =
            if (hdrFormats.isEmpty()) "SDR (不支持 HDR)" else hdrFormats.joinToString(" / ")

        fun audioSummary(): String {
            val supported = audioCodecs.filter { it.supported }.map { it.label }
            return if (supported.isEmpty()) "基础立体声" else supported.joinToString(" · ")
        }

        fun videoDetailText(): String = buildString {
            videoCodecs.forEach { c ->
                val mode = when {
                    c.hasHardware -> "硬件加速"
                    c.hasSoftware -> "仅软件解码"
                    else -> "不支持"
                }
                val res = if (c.maxResolution.isNotEmpty()) "，最高 ${c.maxResolution}" else ""
                appendLine("• ${c.label} (${c.mimeType})")
                appendLine("  状态: $mode$res")
                if (c.decoderName.isNotEmpty()) {
                    appendLine("  解码器: ${c.decoderName}")
                }
                appendLine()
            }
        }.trim()

        fun hdrDetailText(): String = buildString {
            appendLine("• 当前刷新率: ${if (refreshRateHz > 0) "${refreshRateHz}Hz" else "未知"}")
            appendLine("• 屏幕 HDR 支持: ${hdrSummary()}")
            appendLine()
            val allHdr = listOf("Dolby Vision", "HDR10+", "HDR10", "HLG")
            allHdr.forEach { fmt ->
                val ok = hdrFormats.contains(fmt)
                appendLine("• $fmt: ${if (ok) "支持" else "不支持"}")
            }
        }.trim()

        fun audioDetailText(): String = buildString {
            audioCodecs.forEach { a ->
                appendLine("• ${a.label} (${a.mimeType})")
                appendLine("  状态: ${if (a.supported) "支持" else "不支持"}")
                if (a.decoderName.isNotEmpty()) {
                    appendLine("  解码器: ${a.decoderName}")
                }
                appendLine()
            }
        }.trim()
    }

    fun detect(context: Context): DeviceReport {
        val codecs = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }
            .getOrDefault(emptyArray())

        val videoSpecs = listOf(
            "H.264" to "video/avc",
            "HEVC" to "video/hevc",
            "AV1" to "video/av01",
            "VP9" to "video/x-vnd.on2.vp9"
        )
        val videoResults = videoSpecs.map { (label, mime) ->
            inspectVideoCodec(codecs, label, mime)
        }

        val audioSpecs = listOf(
            "AAC" to "audio/mp4a-latm",
            "FLAC" to "audio/flac",
            "AC-3" to "audio/ac3",
            "Dolby E-AC3" to "audio/eac3",
            "Dolby Atmos (JOC)" to "audio/eac3-joc"
        )
        val audioResults = audioSpecs.map { (label, mime) ->
            val matched = codecs.firstOrNull { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
            AudioCodecSupport(
                label = label,
                mimeType = mime,
                supported = matched != null,
                decoderName = matched?.name.orEmpty()
            )
        }

        val (refreshHz, hdrList) = inspectDisplay(context)
        val memSummary = inspectMemory(context)
        val storageSummary = inspectStorage(context)

        return DeviceReport(
            videoCodecs = videoResults,
            hdrFormats = hdrList,
            refreshRateHz = refreshHz,
            audioCodecs = audioResults,
            memorySummary = memSummary,
            storageSummary = storageSummary
        )
    }

    private fun inspectVideoCodec(
        codecs: Array<MediaCodecInfo>,
        label: String,
        mime: String
    ): CodecSupport {
        var bestHw: MediaCodecInfo? = null
        var bestHwMaxW = 0
        var bestHwMaxH = 0
        var bestSw: MediaCodecInfo? = null

        for (info in codecs) {
            if (info.isEncoder) continue
            if (!info.supportedTypes.any { it.equals(mime, ignoreCase = true) }) continue

            val hw = isHardwareDecoder(info)
            if (hw) {
                val (w, h) = runCatching {
                    val vc = info.getCapabilitiesForType(mime).videoCapabilities
                    (vc?.supportedWidths?.upper ?: 0) to (vc?.supportedHeights?.upper ?: 0)
                }.getOrDefault(0 to 0)
                if (bestHw == null || (w.toLong() * h) > (bestHwMaxW.toLong() * bestHwMaxH)) {
                    bestHw = info
                    bestHwMaxW = w
                    bestHwMaxH = h
                }
            } else if (bestSw == null) {
                bestSw = info
            }
        }

        val maxRes = if (bestHw != null) formatResolutionTier(bestHwMaxW, bestHwMaxH) else ""
        val chosen = bestHw ?: bestSw
        return CodecSupport(
            label = label,
            mimeType = mime,
            hasHardware = bestHw != null,
            hasSoftware = bestSw != null,
            maxResolution = maxRes,
            decoderName = chosen?.name.orEmpty()
        )
    }

    private fun isHardwareDecoder(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated
        }
        val name = info.name.lowercase(Locale.US)
        val isSw = name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.contains(".sw.") ||
            name.contains("ffmpeg")
        return !isSw
    }

    internal fun formatResolutionTier(maxW: Int, maxH: Int): String {
        val longEdge = maxOf(maxW, maxH)
        return when {
            longEdge >= 7680 -> "8K"
            longEdge >= 3840 -> "4K"
            longEdge >= 2560 -> "2K"
            longEdge >= 1920 -> "1080P"
            longEdge >= 1280 -> "720P"
            longEdge > 0 -> "${maxW}x${maxH}"
            else -> ""
        }
    }

    private fun inspectDisplay(context: Context): Pair<Int, List<String>> {
        val display = runCatching {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            dm?.getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull() ?: return 0 to emptyList()

        val refreshHz = runCatching { Math.round(display.refreshRate) }.getOrDefault(0)
        val hdrList = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                val types = display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)
                for (t in types) {
                    when (t) {
                        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> hdrList.add("Dolby Vision")
                        Display.HdrCapabilities.HDR_TYPE_HDR10 -> hdrList.add("HDR10")
                        Display.HdrCapabilities.HDR_TYPE_HLG -> hdrList.add("HLG")
                        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> hdrList.add("HDR10+")
                    }
                }
            }
        }
        return refreshHz to hdrList.distinct()
    }

    private fun inspectMemory(context: Context): String = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return "未知"
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val availGb = mi.availMem / (1024.0 * 1024.0 * 1024.0)
        val totalGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0)
        String.format(Locale.US, "可用 %.1f GB / 总计 %.1f GB", availGb, totalGb)
    }.getOrDefault("未知")

    private fun inspectStorage(context: Context): String = runCatching {
        val stat = StatFs(context.filesDir.absolutePath)
        val availGb = stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        val totalGb = stat.totalBytes / (1024.0 * 1024.0 * 1024.0)
        String.format(Locale.US, "可用 %.1f GB / 总计 %.1f GB", availGb, totalGb)
    }.getOrDefault("未知")
}
