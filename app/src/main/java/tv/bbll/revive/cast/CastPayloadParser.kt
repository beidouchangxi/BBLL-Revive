package tv.bbll.revive.cast

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale

/**
 * Pure JVM-testable parser for BiliLink (NVA) JSON and DLNA SOAP cast payloads.
 * Uses Gson JsonParser (no reflection, R8-safe, runs in plain JUnit without Android stubs).
 */
object CastPayloadParser {

    fun parseJsonObject(raw: String): JsonObject {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{")) return JsonObject()
        return runCatching {
            JsonParser.parseString(trimmed).takeIf { it.isJsonObject }?.asJsonObject
        }.getOrNull() ?: JsonObject()
    }

    fun parsePlayRequest(root: JsonObject, rawJson: String): CastPlayRequest {
        val candidates = buildList {
            add(root)
            listOf("content", "video", "media", "data", "playInfo").forEach { key ->
                root.get(key)?.takeIf { it.isJsonObject }?.asJsonObject?.let { add(it) }
            }
        }

        fun findLong(vararg keys: String): Long {
            for (obj in candidates) {
                val v = extractLong(obj, *keys)
                if (v > 0L) return v
            }
            return 0L
        }

        fun findString(vararg keys: String): String {
            for (obj in candidates) {
                for (k in keys) {
                    val elem = obj.get(k) ?: continue
                    if (elem.isJsonNull || !elem.isJsonPrimitive) continue
                    val v = elem.asString.trim()
                    if (v.isNotEmpty() && v != "null") return v
                }
            }
            return ""
        }

        fun findInt(vararg keys: String, defaultVal: Int = 0): Int {
            for (obj in candidates) {
                val v = extractInt(obj, *keys, defaultVal = Int.MIN_VALUE)
                if (v != Int.MIN_VALUE) return v
            }
            return defaultVal
        }

        fun findBool(vararg keys: String): Boolean? {
            for (obj in candidates) {
                val v = extractBool(obj, *keys)
                if (v != null) return v
            }
            return null
        }

        var aid = findLong("aid", "avid", "avId", "archiveId")
        val bvid = findString("bvid", "bvId")
        val cid = findLong("cid", "cId", "pageId")
        val epId = findLong("epId", "epid", "ep_id", "episodeId")
        val seasonId = findLong("seasonId", "season_id")
        val roomId = findLong("roomId", "room_id", "liveRoomId")
        val contentType = findInt("contentType", "content_type", "playType", "type", defaultVal = 0)
        val title = findString("title", "videoTitle", "name")
        val rawStart = findLong("startPos", "startPosition", "progress", "position", "seekTs")
        val startPosSec = if (rawStart > 86400L * 10) rawStart / 1000L else rawStart
        val danmaku = findBool("danmakuSwitch", "danmaku", "openDanmaku")
        val qn = findInt("qn", "quality", defaultVal = 0).takeIf { it > 0 }

        if (aid == 0L && bvid.isEmpty() && epId == 0L && roomId == 0L) {
            val uri = findString("playUrl", "url", "uri", "currentURI")
            val avMatch = Regex("av(\\d+)", RegexOption.IGNORE_CASE).find(uri)
            if (avMatch != null) {
                aid = avMatch.groupValues[1].toLongOrNull() ?: 0L
            }
        }

        return CastPlayRequest(
            aid = aid,
            bvid = bvid,
            cid = cid,
            epId = epId,
            seasonId = seasonId,
            roomId = roomId,
            contentType = contentType,
            title = title,
            startPosSec = startPosSec,
            danmaku = danmaku,
            quality = qn,
            rawJson = rawJson
        )
    }

    fun extractLong(obj: JsonObject, vararg keys: String): Long {
        for (k in keys) {
            val elem = obj.get(k) ?: continue
            if (elem.isJsonNull || !elem.isJsonPrimitive) continue
            val prim = elem.asJsonPrimitive
            val parsed = when {
                prim.isNumber -> runCatching { prim.asLong }.getOrDefault(0L)
                prim.isString -> prim.asString.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
            if (parsed > 0L) return parsed
        }
        return 0L
    }

    fun extractInt(obj: JsonObject, vararg keys: String, defaultVal: Int): Int {
        for (k in keys) {
            val elem = obj.get(k) ?: continue
            if (elem.isJsonNull || !elem.isJsonPrimitive) continue
            val prim = elem.asJsonPrimitive
            val parsed = when {
                prim.isNumber -> runCatching { prim.asInt }.getOrNull()
                prim.isString -> prim.asString.trim().toIntOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return defaultVal
    }

    fun extractDouble(obj: JsonObject, vararg keys: String, defaultVal: Double): Double {
        for (k in keys) {
            val elem = obj.get(k) ?: continue
            if (elem.isJsonNull || !elem.isJsonPrimitive) continue
            val prim = elem.asJsonPrimitive
            val parsed = when {
                prim.isNumber -> runCatching { prim.asDouble }.getOrNull()
                prim.isString -> prim.asString.trim().toDoubleOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return defaultVal
    }

    fun extractBool(obj: JsonObject, vararg keys: String): Boolean? {
        for (k in keys) {
            val elem = obj.get(k) ?: continue
            if (elem.isJsonNull || !elem.isJsonPrimitive) continue
            val prim = elem.asJsonPrimitive
            when {
                prim.isBoolean -> return prim.asBoolean
                prim.isNumber -> return runCatching { prim.asInt != 0 }.getOrNull()
                prim.isString -> {
                    val s = prim.asString.trim().lowercase(Locale.US)
                    if (s == "true" || s == "1" || s == "on") return true
                    if (s == "false" || s == "0" || s == "off") return false
                }
            }
        }
        return null
    }

    fun parseHmsToMs(hms: String): Long {
        val parts = hms.trim().split(":")
        if (parts.size == 3) {
            val h = parts[0].toLongOrNull() ?: return -1L
            val m = parts[1].toLongOrNull() ?: return -1L
            val s = parts[2].substringBefore('.').toLongOrNull() ?: return -1L
            return (h * 3600L + m * 60L + s) * 1000L
        }
        return hms.trim().toLongOrNull()?.let { if (it > 86400L * 10) it else it * 1000L } ?: -1L
    }

    fun formatHms(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0L)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val sec = s % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, sec)
    }

    fun unescapeXml(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
