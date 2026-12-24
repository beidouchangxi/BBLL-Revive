package tv.bbll.revive.cast

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import tv.bbll.revive.util.PrefUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

class CastManager(private val context: Context) {

    companion object {
        const val PREF_CAST_ENABLED = "biliCastEnabled"
        const val PREF_CAST_NAME = "biliCastDeviceName"
        const val PREF_CAST_UUID = "biliCastDeviceUuid"
        private const val DEFAULT_PORT = 38589
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bridgeRef: WeakReference<CastPlayerBridge>? = null

    private var tcpServer: CastTcpServer? = null
    private var ssdpServer: SsdpServer? = null

    @Volatile
    private var currentIp: String = ""

    @Volatile
    private var lastCastUri: String = ""

    @Volatile
    private var lastCastMeta: String = ""

    fun attachBridge(bridge: CastPlayerBridge) {
        bridgeRef = WeakReference(bridge)
    }

    fun detachBridge(bridge: CastPlayerBridge) {
        if (bridgeRef?.get() === bridge) {
            bridgeRef = null
        }
    }

    fun isEnabled(): Boolean = PrefUtil.getBoolean(context, PREF_CAST_ENABLED, true)

    fun setEnabled(enabled: Boolean) {
        PrefUtil.putBoolean(context, PREF_CAST_ENABLED, enabled)
        if (enabled) start() else stop()
    }

    fun getDeviceName(): String {
        val saved = PrefUtil.getString(context, PREF_CAST_NAME, "").trim()
        return saved.ifEmpty { "BBLL (${Build.MODEL})" }
    }

    fun setDeviceName(name: String) {
        PrefUtil.putString(context, PREF_CAST_NAME, name.trim())
        CastDebugLog.deviceName = getDeviceName()
        if (CastDebugLog.isRunning) {
            restart()
        }
    }

    fun getDeviceUuid(): String {
        var uuid = PrefUtil.getString(context, PREF_CAST_UUID, "").trim()
        if (uuid.isEmpty()) {
            uuid = UUID.randomUUID().toString()
            PrefUtil.putString(context, PREF_CAST_UUID, uuid)
        }
        return uuid
    }

    @Synchronized
    fun startIfEnabled() {
        if (isEnabled()) {
            start()
        }
    }

    @Synchronized
    fun start() {
        if (CastDebugLog.isRunning) return
        val ip = resolveLanIpv4()
        currentIp = ip
        val uuid = getDeviceUuid()
        val name = getDeviceName()

        CastDebugLog.deviceName = name
        CastDebugLog.deviceUuid = uuid
        CastDebugLog.listenIp = ip

        if (ip.isEmpty()) {
            CastDebugLog.isRunning = false
            CastDebugLog.log("ERR", "未检测到局域网 IPv4 地址，投屏服务未启动")
            return
        }

        val tcp = CastTcpServer(
            scope = scope,
            preferredPort = DEFAULT_PORT,
            hostIpProvider = { currentIp.ifEmpty { resolveLanIpv4().also { currentIp = it } } },
            friendlyNameProvider = { getDeviceName() },
            uuidProvider = { getDeviceUuid() },
            onNvaCommand = ::handleNvaCommand,
            onSoapAction = ::handleSoapAction
        )
        val port = try {
            tcp.start()
        } catch (e: Exception) {
            CastDebugLog.isRunning = false
            CastDebugLog.log("ERR", "TCP 服务启动失败: ${e.message}")
            return
        }
        tcpServer = tcp

        val ssdp = SsdpServer(
            context = context,
            scope = scope,
            hostIpProvider = { currentIp.ifEmpty { resolveLanIpv4().also { currentIp = it } } },
            portProvider = { tcp.boundPort },
            uuidProvider = { getDeviceUuid() }
        )
        ssdp.start()
        ssdpServer = ssdp

        CastDebugLog.isRunning = true
        CastDebugLog.log("CAST", "哔哩必连已启动: \"$name\" @ http://$ip:$port (调试页: http://$ip:$port/debug)")
    }

    @Synchronized
    fun stop() {
        ssdpServer?.stop()
        ssdpServer = null
        tcpServer?.stop()
        tcpServer = null
        if (CastDebugLog.isRunning) {
            CastDebugLog.isRunning = false
            CastDebugLog.log("CAST", "哔哩必连服务已停止")
        }
    }

    @Synchronized
    fun restart() {
        stop()
        start()
    }

    private fun handleNvaCommand(action: String, jsonPayload: String, clientIp: String): String {
        val json = runCatching {
            if (jsonPayload.trim().startsWith("{")) JSONObject(jsonPayload) else JSONObject()
        }.getOrDefault(JSONObject())

        val normalized = action.trim()
        val bridge = bridgeRef?.get()

        return when {
            normalized.equals("Play", ignoreCase = true) ||
                normalized.equals("PlayMedia", ignoreCase = true) ||
                normalized.equals("Projection", ignoreCase = true) -> {
                val req = parsePlayRequest(json, jsonPayload)
                CastDebugLog.log(
                    "CMD",
                    "解析 Play: aid=${req.aid} bvid=${req.bvid} cid=${req.cid} epId=${req.epId} roomId=${req.roomId} start=${req.startPosSec}s type=${req.contentType}"
                )
                if (req.aid > 0L || req.bvid.isNotEmpty() || req.epId > 0L || req.roomId > 0L) {
                    mainHandler.post { bridge?.onCastPlay(req) }
                    okJson()
                } else {
                    CastDebugLog.log("ERR", "Play 指令未解析到有效视频ID，原始载荷: $jsonPayload")
                    okJson(code = 0, msg = "no_id_parsed")
                }
            }

            normalized.equals("Pause", ignoreCase = true) -> {
                mainHandler.post { bridge?.onCastPause() }
                okJson()
            }

            normalized.equals("Resume", ignoreCase = true) -> {
                mainHandler.post { bridge?.onCastResume() }
                okJson()
            }

            normalized.equals("Stop", ignoreCase = true) -> {
                mainHandler.post { bridge?.onCastStop() }
                okJson()
            }

            normalized.equals("Seek", ignoreCase = true) -> {
                val sec = extractLong(json, "seekTs", "position", "pos", "target", "time", "progress")
                val ms = if (sec > 86400L * 10) sec else sec * 1000L
                CastDebugLog.log("CMD", "Seek -> ${ms}ms (raw=$sec)")
                mainHandler.post { bridge?.onCastSeek(ms) }
                okJson()
            }

            normalized.equals("SetVolume", ignoreCase = true) -> {
                val vol = extractInt(json, "volume", "vol", "value", defaultVal = -1)
                if (vol in 0..100) {
                    setSystemVolumePercent(vol)
                }
                okJson()
            }

            normalized.equals("GetVolume", ignoreCase = true) -> {
                val vol = getSystemVolumePercent()
                JSONObject().apply {
                    put("volume", vol)
                    put("currentVolume", vol)
                    put("code", 0)
                }.toString()
            }

            normalized.equals("SetPlaySpeed", ignoreCase = true) ||
                normalized.equals("PlaySpeed", ignoreCase = true) -> {
                val speed = extractDouble(json, "speed", "playSpeed", "rate", defaultVal = 1.0).toFloat()
                if (speed in 0.25f..4.0f) {
                    mainHandler.post { bridge?.onCastSetSpeed(speed) }
                }
                okJson()
            }

            normalized.equals("SetDanmaku", ignoreCase = true) ||
                normalized.equals("DanmakuSwitch", ignoreCase = true) -> {
                val enabled = extractBool(json, "switch", "open", "enable", "danmakuSwitch", "danmaku") ?: true
                mainHandler.post { bridge?.onCastSetDanmaku(enabled) }
                okJson()
            }

            normalized.equals("SetQuality", ignoreCase = true) ||
                normalized.equals("SwitchQuality", ignoreCase = true) -> {
                val qn = extractInt(json, "qn", "quality", defaultVal = 0)
                if (qn > 0) {
                    mainHandler.post { bridge?.onCastSetQuality(qn) }
                }
                okJson()
            }

            normalized.equals("GetPlayStatus", ignoreCase = true) ||
                normalized.equals("GetPositionInfo", ignoreCase = true) ||
                normalized.equals("GetTransportInfo", ignoreCase = true) ||
                normalized.equals("GetMediaInfo", ignoreCase = true) -> {
                val state = bridge?.getCastPlaybackState() ?: CastPlaybackState()
                JSONObject().apply {
                    put("code", 0)
                    put("playStatus", state.status)
                    put("status", state.status)
                    put("state", state.dlnaTransportState)
                    put("position", state.positionMs / 1000L)
                    put("currentPosition", state.positionMs / 1000L)
                    put("duration", state.durationMs / 1000L)
                    put("speed", state.speed.toDouble())
                    put("volume", getSystemVolumePercent())
                    put("danmakuSwitch", state.danmakuEnabled)
                    put("aid", state.aid)
                    put("bvid", state.bvid)
                    put("cid", state.cid)
                    put("epId", state.epId)
                    put("title", state.title)
                }.toString()
            }

            else -> {
                CastDebugLog.log("CMD", "未识别 NVA 指令: action=$action payload=$jsonPayload (from $clientIp)")
                okJson()
            }
        }
    }

    private fun handleSoapAction(path: String, soapAction: String, body: String, clientIp: String): String {
        val actionName = soapAction.substringAfter('#', "").ifEmpty {
            Regex("<u:([A-Za-z0-9_]+)").find(body)?.groupValues?.getOrNull(1) ?: "Action"
        }
        val serviceType = soapAction.substringBefore('#', "").ifEmpty {
            when {
                path.contains("NirvanaControl", ignoreCase = true) -> CastXmlTemplates.SERVICE_NIRVANA
                path.contains("RenderingControl", ignoreCase = true) -> CastXmlTemplates.SERVICE_RENDERING
                path.contains("ConnectionManager", ignoreCase = true) -> CastXmlTemplates.SERVICE_CONNECTION
                else -> CastXmlTemplates.SERVICE_AV_TRANSPORT
            }
        }

        CastDebugLog.lastCommand = "SOAP:$actionName"

        // If the phone sends JSON inside a NirvanaControl SOAP <Message> tag, dispatch it to the same handler
        val msgMatch = Regex("<Message[^>]*>(.*?)</Message>", RegexOption.DOT_MATCHES_ALL).find(body)
        if (msgMatch != null) {
            val rawMsg = unescapeXml(msgMatch.groupValues[1]).trim()
            val json = runCatching { JSONObject(rawMsg) }.getOrNull()
            val cmd = json?.optString("action").orEmpty()
                .ifEmpty { json?.optString("command").orEmpty() }
                .ifEmpty { actionName }
            val resp = handleNvaCommand(cmd, rawMsg, clientIp)
            return CastXmlTemplates.buildSoapResponse(
                serviceType,
                actionName,
                "<Result>${CastXmlTemplates.escapeXml(resp)}</Result>"
            )
        }

        val bridge = bridgeRef?.get()
        val state = runCatching { bridge?.getCastPlaybackState() }.getOrNull() ?: CastPlaybackState()
        val bodyXml = when {
            actionName.equals("SetAVTransportURI", ignoreCase = true) -> {
                handleSetAVTransportUri(body, bridge)
                ""
            }

            actionName.equals("Seek", ignoreCase = true) -> {
                val target = Regex("<Target[^>]*>(.*?)</Target>", RegexOption.DOT_MATCHES_ALL)
                    .find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val seekMs = parseHmsToMs(target)
                CastDebugLog.log("CMD", "SOAP Seek target=$target -> ${seekMs}ms")
                if (seekMs >= 0L) {
                    mainHandler.post { bridge?.onCastSeek(seekMs) }
                }
                ""
            }

            actionName.equals("GetMediaInfo", ignoreCase = true) -> {
                val dur = formatHms(state.durationMs / 1000L)
                """
                <NrTracks>${if (lastCastUri.isEmpty()) 0 else 1}</NrTracks>
                <MediaDuration>$dur</MediaDuration>
                <CurrentURI>${CastXmlTemplates.escapeXml(lastCastUri)}</CurrentURI>
                <CurrentURIMetaData>${CastXmlTemplates.escapeXml(lastCastMeta)}</CurrentURIMetaData>
                <NextURI></NextURI>
                <NextURIMetaData></NextURIMetaData>
                <PlayMedium>NETWORK</PlayMedium>
                <RecordMedium>NOT_IMPLEMENTED</RecordMedium>
                <WriteStatus>NOT_IMPLEMENTED</WriteStatus>
                """.trimIndent()
            }

            actionName.equals("GetTransportSettings", ignoreCase = true) -> """
                <PlayMode>NORMAL</PlayMode>
                <RecQualityMode>NOT_IMPLEMENTED</RecQualityMode>
            """.trimIndent()

            actionName.equals("GetDeviceCapabilities", ignoreCase = true) -> """
                <PlayMedia>NETWORK</PlayMedia>
                <RecMedia>NOT_IMPLEMENTED</RecMedia>
                <RecQualityModes>NOT_IMPLEMENTED</RecQualityModes>
            """.trimIndent()

            actionName.equals("GetCurrentTransportActions", ignoreCase = true) ->
                "<Actions>Play,Pause,Stop,Seek</Actions>"

            actionName.equals("GetTransportInfo", ignoreCase = true) -> """
                <CurrentTransportState>${state.dlnaTransportState}</CurrentTransportState>
                <CurrentTransportStatus>OK</CurrentTransportStatus>
                <CurrentSpeed>1</CurrentSpeed>
            """.trimIndent()

            actionName.equals("GetPositionInfo", ignoreCase = true) -> {
                val dur = formatHms(state.durationMs / 1000L)
                val pos = formatHms(state.positionMs / 1000L)
                """
                <Track>1</Track>
                <TrackDuration>$dur</TrackDuration>
                <TrackMetaData>${CastXmlTemplates.escapeXml(lastCastMeta)}</TrackMetaData>
                <TrackURI>${CastXmlTemplates.escapeXml(lastCastUri)}</TrackURI>
                <RelTime>$pos</RelTime>
                <AbsTime>$pos</AbsTime>
                <RelCount>2147483647</RelCount>
                <AbsCount>2147483647</AbsCount>
                """.trimIndent()
            }

            actionName.equals("GetMute", ignoreCase = true) ->
                "<CurrentMute>0</CurrentMute>"

            actionName.equals("GetProtocolInfo", ignoreCase = true) -> """
                <Source></Source>
                <Sink>http-get:*:video/mp4:*,http-get:*:video/x-matroska:*,http-get:*:application/vnd.apple.mpegurl:*,http-get:*:application/dash+xml:*</Sink>
            """.trimIndent()

            actionName.equals("GetCurrentConnectionIDs", ignoreCase = true) ->
                "<ConnectionIDs>0</ConnectionIDs>"

            actionName.equals("GetVolume", ignoreCase = true) ->
                "<CurrentVolume>${getSystemVolumePercent()}</CurrentVolume>"

            actionName.equals("Pause", ignoreCase = true) -> {
                mainHandler.post { bridge?.onCastPause() }
                ""
            }

            actionName.equals("Play", ignoreCase = true) -> {
                mainHandler.post { bridge?.onCastResume() }
                ""
            }

            actionName.equals("Stop", ignoreCase = true) -> {
                mainHandler.post { bridge?.onCastStop() }
                ""
            }

            actionName.equals("SetVolume", ignoreCase = true) -> {
                val v = Regex("<DesiredVolume>(\\d+)</DesiredVolume>").find(body)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (v != null && v in 0..100) {
                    setSystemVolumePercent(v)
                }
                ""
            }

            else -> ""
        }
        return CastXmlTemplates.buildSoapResponse(serviceType, actionName, bodyXml)
    }

    private fun handleSetAVTransportUri(soapBody: String, bridge: CastPlayerBridge?) {
        val rawUri = Regex("<CurrentURI[^>]*>(.*?)</CurrentURI>", RegexOption.DOT_MATCHES_ALL)
            .find(soapBody)?.groupValues?.getOrNull(1)?.let { unescapeXml(it) }?.trim().orEmpty()
        val rawMeta = Regex("<CurrentURIMetaData[^>]*>(.*?)</CurrentURIMetaData>", RegexOption.DOT_MATCHES_ALL)
            .find(soapBody)?.groupValues?.getOrNull(1)?.let { unescapeXml(it) }?.trim().orEmpty()

        lastCastUri = rawUri
        lastCastMeta = rawMeta

        CastDebugLog.log("CMD", "SetAVTransportURI uri=$rawUri")
        if (rawMeta.isNotEmpty()) {
            CastDebugLog.log("CMD", "SetAVTransportURI meta=${rawMeta.take(600)}")
        }

        // Extract <dc:title> and <upnp:longDescription> (which carries encrypted _nva_ext_!)
        val dcTitle = Regex("<dc:title[^>]*>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL)
            .find(rawMeta)?.groupValues?.getOrNull(1)?.let { unescapeXml(it) }?.trim().orEmpty()
        val longDesc = (Regex("<upnp:longDescription[^>]*>(.*?)</upnp:longDescription>", RegexOption.DOT_MATCHES_ALL)
            .find(rawMeta)
            ?: Regex("<longDescription[^>]*>(.*?)</longDescription>", RegexOption.DOT_MATCHES_ALL).find(rawMeta))
            ?.groupValues?.getOrNull(1)?.let { unescapeXml(it) }?.trim().orEmpty()

        // 0. Primary path: decode Bilibili encrypted `_nva_ext_` from <upnp:longDescription> or CurrentURI
        var req: CastPlayRequest? = NvaExtDecoder.decode(longDesc, dcTitle)
            ?: NvaExtDecoder.decode(rawUri, dcTitle)

        // 1. Fallback: check for plaintext JSON object inside rawMeta or URL-decoded combined text
        val combined = "$rawUri\n$rawMeta"
        val decodedCombined = runCatching {
            java.net.URLDecoder.decode(combined, "UTF-8")
        }.getOrDefault(combined)

        if (req == null) {
            val jsonMatch = Regex("\\{[^{}]*(?:aid|bvid|cid|epId|epid|ep_id|roomId|room_id)[^{}]*\\}", RegexOption.IGNORE_CASE)
                .find(decodedCombined)
            if (jsonMatch != null) {
                runCatching { JSONObject(jsonMatch.value) }.getOrNull()?.let { obj ->
                    req = parsePlayRequest(obj, jsonMatch.value)
                }
            }
        }

        // 2. Regex extraction for query params / XML tags / key=value pairs in decodedCombined
        if (req == null || (req!!.aid == 0L && req!!.bvid.isEmpty() && req!!.epId == 0L && req!!.roomId == 0L)) {
            fun findId(pattern: String): Long =
                Regex(pattern, RegexOption.IGNORE_CASE).find(decodedCombined)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

            val aid = findId("(?:aid|avid)[\"=:>\\s]+(\\d+)")
            val cid = findId("(?:cid)[\"=:>\\s]+(\\d+)")
            val epId = findId("(?:ep_id|epid)[\"=:>\\s]+(\\d+)")
            val seasonId = findId("(?:season_id|seasonId)[\"=:>\\s]+(\\d+)")
            val roomId = findId("(?:room_id|roomId)[\"=:>\\s]+(\\d+)")
            val bvid = Regex("(BV[0-9A-Za-z]{10})").find(decodedCombined)?.groupValues?.getOrNull(1).orEmpty()
            val startPos = findId("(?:start_pos|startPos|progress|seekTs)[\"=:>\\s]+(\\d+)")

            if (aid > 0L || bvid.isNotEmpty() || epId > 0L || roomId > 0L) {
                req = CastPlayRequest(
                    aid = aid,
                    bvid = bvid,
                    cid = cid,
                    epId = epId,
                    seasonId = seasonId,
                    roomId = roomId,
                    title = dcTitle,
                    startPosSec = if (startPos > 86400L * 10) startPos / 1000L else startPos,
                    rawJson = combined
                )
            }
        }

        val finalReq = req?.let {
            if (it.title.isEmpty() && dcTitle.isNotEmpty()) it.copy(title = dcTitle) else it
        }

        if (finalReq != null && (finalReq.aid > 0L || finalReq.bvid.isNotEmpty() || finalReq.epId > 0L || finalReq.roomId > 0L)) {
            CastDebugLog.log(
                "CMD",
                "SetAVTransportURI 解析成功: aid=${finalReq.aid} bvid=${finalReq.bvid} cid=${finalReq.cid} epId=${finalReq.epId} roomId=${finalReq.roomId} title=${finalReq.title}"
            )
            mainHandler.post { bridge?.onCastPlay(finalReq) }
        } else {
            CastDebugLog.log("ERR", "SetAVTransportURI 未解析出视频ID，请查看上方 uri/meta 日志")
        }
    }

    private fun parseHmsToMs(hms: String): Long {
        val parts = hms.trim().split(":")
        if (parts.size == 3) {
            val h = parts[0].toLongOrNull() ?: return -1L
            val m = parts[1].toLongOrNull() ?: return -1L
            val s = parts[2].substringBefore('.').toLongOrNull() ?: return -1L
            return (h * 3600L + m * 60L + s) * 1000L
        }
        return hms.trim().toLongOrNull()?.let { if (it > 86400L * 10) it else it * 1000L } ?: -1L
    }

    private fun parsePlayRequest(root: JSONObject, rawJson: String): CastPlayRequest {
        // Bilibili mobile clients may nest video identifiers inside `content`, `video`, `media`, or `data`
        val candidates = buildList {
            add(root)
            listOf("content", "video", "media", "data", "playInfo").forEach { key ->
                root.optJSONObject(key)?.let { add(it) }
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
                    val v = obj.optString(k, "").trim()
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

        // Fallback: if playUrl/uri contains BV... or av...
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

    private fun extractLong(obj: JSONObject, vararg keys: String): Long {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val raw = obj.opt(k)
            val parsed = when (raw) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull() ?: 0L
                else -> 0L
            }
            if (parsed > 0L) return parsed
        }
        return 0L
    }

    private fun extractInt(obj: JSONObject, vararg keys: String, defaultVal: Int): Int {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val raw = obj.opt(k)
            val parsed = when (raw) {
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return defaultVal
    }

    private fun extractDouble(obj: JSONObject, vararg keys: String, defaultVal: Double): Double {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val raw = obj.opt(k)
            val parsed = when (raw) {
                is Number -> raw.toDouble()
                is String -> raw.trim().toDoubleOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return defaultVal
    }

    private fun extractBool(obj: JSONObject, vararg keys: String): Boolean? {
        for (k in keys) {
            if (!obj.has(k) || obj.isNull(k)) continue
            val raw = obj.opt(k)
            when (raw) {
                is Boolean -> return raw
                is Number -> return raw.toInt() != 0
                is String -> {
                    val s = raw.trim().lowercase()
                    if (s == "true" || s == "1" || s == "on") return true
                    if (s == "false" || s == "0" || s == "off") return false
                }
            }
        }
        return null
    }

    private fun getSystemVolumePercent(): Int {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            ((cur * 100f) / max).toInt().coerceIn(0, 100)
        }.getOrDefault(50)
    }

    private fun setSystemVolumePercent(percent: Int) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val target = ((percent.coerceIn(0, 100) / 100f) * max).toInt().coerceIn(0, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
    }

    private fun okJson(code: Int = 0, msg: String = "ok"): String =
        JSONObject().put("code", code).put("message", msg).toString()

    private fun formatHms(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0L)
        val h = s / 3600L
        val m = (s % 3600L) / 60L
        val sec = s % 60L
        return String.format("%02d:%02d:%02d", h, m, sec)
    }

    private fun unescapeXml(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    fun resolveLanIpv4(): String {
        val candidates = mutableListOf<String>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val ni = ifaces.nextElement()
                if (!ni.isUp || ni.isLoopback || ni.isVirtual) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress.orEmpty()
                        if (ip.isNotEmpty()) {
                            candidates.add(ip)
                        }
                    }
                }
            }
        }
        return candidates.firstOrNull { it.startsWith("192.168.") }
            ?: candidates.firstOrNull { it.startsWith("10.") }
            ?: candidates.firstOrNull { it.startsWith("172.") }
            ?: candidates.firstOrNull().orEmpty()
    }
}
