package tv.bbll.revive.ui.player

import android.os.Handler
import android.view.View
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.render.SimpleRenderer
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import com.kuaishou.akdanmaku.ui.DanmakuView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.dm.DmModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.DanmakuSegDecoder
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.chat.WebSocketEcho
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.ChatRoomWrapper
import java.util.TreeMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Self-contained controller for AkDanmaku lifecycle, VOD segmented protobuf / XML danmaku
 * loading & filtering, and Live room WebSocket + history fallback polling.
 */
class PlayerDanmakuController(
    private val danmakuView: DanmakuView,
    private val scope: CoroutineScope,
    private val handler: Handler,
    private val appPrefs: AppPreferences,
    private val appState: AppState,
    private val networkManager: NetworkManager,
    private val extApi: BiliExtApi,
    private val isLive: Boolean,
    private val isHostAlive: () -> Boolean,
    private val isPlayerPlaying: () -> Boolean,
    private val currentPositionMs: () -> Long,
    private val onSwitchUiChanged: (Boolean) -> Unit
) {
    private var danmakuPlayer: DanmakuPlayer? = null
    private var currentDmConfig: DanmakuConfig? = null
    private var liveWebSocket: WebSocketEcho? = null
    private var currentVodCid: Long = 0L
    private var currentVodAid: Long = 0L
    private var currentVodDurationMs: Long = 0L
    private var currentPlaybackSpeed: Float = 1.0f
    private var vodLoadGeneration: Int = 0
    private val segmentJobs = HashMap<Int, Job>()
    private val loadedSegments = TreeMap<Int, List<DanmakuSegDecoder.SegDanmakuElem>>()
    private val failedSegmentRetryAfterMs = HashMap<Int, Long>()
    private var xmlFallbackRequested: Boolean = false
    private var rawXmlDanmakus: List<DanmakuItemData> = emptyList()
    private var hasVodDanmaku: Boolean = false
    private var lastDriftCheckWallMs: Long = 0L

    private val liveDmSeq = AtomicLong(1L)
    private var wsReceivedDmCount: Int = 0
    private val seenLiveDmKeys = LinkedHashSet<String>()
    private var liveFallbackPollRunnable: Runnable? = null

    var isEnabled: Boolean = appPrefs.dmSwitch
        private set

    fun init() {
        val dmPlayer = DanmakuPlayer(SimpleRenderer())
        dmPlayer.bindView(danmakuView)
        dmPlayer.updateConfig(buildConfig(speedChanged = true))
        dmPlayer.updatePlaySpeed(currentPlaybackSpeed)
        danmakuPlayer = dmPlayer
        syncPlaybackState()
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.25f, 4.0f)
        currentPlaybackSpeed = safeSpeed
        danmakuPlayer?.updatePlaySpeed(safeSpeed)
    }

    fun setEnabled(enabled: Boolean, persist: Boolean) {
        isEnabled = enabled
        if (persist) {
            appPrefs.dmSwitch = enabled
        }
        onSwitchUiChanged(enabled)
        danmakuPlayer?.updateConfig(buildConfig())
        syncPlaybackState(seekToPlayer = true)
    }

    fun refreshConfig(speedChanged: Boolean = false) {
        danmakuPlayer?.updateConfig(buildConfig(speedChanged = speedChanged))
    }

    fun syncPlaybackState(seekToPlayer: Boolean = false) {
        val active = isEnabled && (isLive || hasVodDanmaku)
        danmakuView.visibility = if (active) View.VISIBLE else View.GONE
        if (active && isPlayerPlaying()) {
            danmakuPlayer?.updatePlaySpeed(currentPlaybackSpeed)
            danmakuPlayer?.start()
            if (seekToPlayer && !isLive) {
                danmakuPlayer?.seekTo(currentPositionMs())
            }
        } else {
            danmakuPlayer?.pause()
        }
    }

    fun pause() {
        danmakuPlayer?.pause()
    }

    fun seekTo(positionMs: Long) {
        danmakuPlayer?.seekTo(positionMs)
        if (!isLive && currentVodCid > 0L) {
            onPositionTick(positionMs, currentVodDurationMs)
        }
    }

    fun loadVodDanmaku(cid: Long, aid: Long, initialDurationMs: Long = 0L) {
        cancelSegmentJobs()
        vodLoadGeneration++
        currentVodCid = cid
        currentVodAid = aid
        currentVodDurationMs = initialDurationMs.coerceAtLeast(0L)
        loadedSegments.clear()
        failedSegmentRetryAfterMs.clear()
        xmlFallbackRequested = false
        rawXmlDanmakus = emptyList()
        hasVodDanmaku = false
        syncPlaybackState()
        if (cid <= 0L) return

        val startPosMs = currentPositionMs().coerceAtLeast(0L)
        val startSeg = segmentIndexForMs(startPosMs)
        ensureSegmentLoaded(startSeg, prefetchNextOnSuccess = true)
    }

    /**
     * Called periodically (e.g. every 250ms) from the player ticker to:
     * 1. Lazily load the current 6-minute danmaku segment and prefetch the next segment.
     * 2. Re-sync AkDanmaku's internal clock if it drifts away from ExoPlayer (e.g. after buffering
     *    or playback speed changes).
     */
    fun onPositionTick(positionMs: Long, durationMs: Long) {
        if (isLive || currentVodCid <= 0L || !isHostAlive()) return
        if (durationMs > currentVodDurationMs) {
            currentVodDurationMs = durationMs
        }
        val safePos = positionMs.coerceAtLeast(0L)
        val curSeg = segmentIndexForMs(safePos)
        ensureSegmentLoaded(curSeg, prefetchNextOnSuccess = true)

        val nextSeg = curSeg + 1
        val maxSeg = maxSegmentIndex()
        val withinKnownDuration = maxSeg > 0 && nextSeg <= maxSeg
        val nearBoundary = (safePos % SEG_DURATION_MS) >= (SEG_DURATION_MS - PREFETCH_LEAD_MS)
        if (loadedSegments.containsKey(curSeg) && (withinKnownDuration || nearBoundary) && nextSeg <= MAX_SEGMENTS) {
            ensureSegmentLoaded(nextSeg, prefetchNextOnSuccess = false)
        }

        if (isEnabled && hasVodDanmaku && isPlayerPlaying()) {
            val nowWall = android.os.SystemClock.elapsedRealtime()
            if (nowWall - lastDriftCheckWallMs >= DRIFT_CHECK_INTERVAL_MS) {
                lastDriftCheckWallMs = nowWall
                val dmPlayer = danmakuPlayer ?: return
                val drift = abs(dmPlayer.getCurrentTimeMs() - safePos)
                if (drift > MAX_ALLOWED_DRIFT_MS) {
                    dmPlayer.seekTo(safePos)
                }
            }
        }
    }

    private fun segmentIndexForMs(posMs: Long): Int =
        ((posMs.coerceAtLeast(0L) / SEG_DURATION_MS).toInt() + 1).coerceIn(1, MAX_SEGMENTS)

    private fun maxSegmentIndex(): Int {
        val dur = currentVodDurationMs
        if (dur <= 0L) return 0
        return (((dur - 1L) / SEG_DURATION_MS).toInt() + 1).coerceIn(1, MAX_SEGMENTS)
    }

    private fun cancelSegmentJobs() {
        segmentJobs.values.forEach { it.cancel() }
        segmentJobs.clear()
    }

    private fun ensureSegmentLoaded(segIndex: Int, prefetchNextOnSuccess: Boolean) {
        if (segIndex !in 1..MAX_SEGMENTS) return
        if (loadedSegments.containsKey(segIndex) || segmentJobs.containsKey(segIndex)) return
        val retryAfter = failedSegmentRetryAfterMs[segIndex] ?: 0L
        val nowWall = android.os.SystemClock.elapsedRealtime()
        if (retryAfter > nowWall) return

        val gen = vodLoadGeneration
        val cid = currentVodCid
        val aid = currentVodAid
        val job = scope.launch {
            val result = extApi.fetchSegDanmakuResult(cid, aid, segIndex)
            if (!isHostAlive() || gen != vodLoadGeneration) return@launch
            segmentJobs.remove(segIndex)
            if (!result.ok) {
                failedSegmentRetryAfterMs[segIndex] =
                    android.os.SystemClock.elapsedRealtime() + FAILED_SEG_RETRY_COOLDOWN_MS
                if (segIndex == 1 && loadedSegments.isEmpty() && !xmlFallbackRequested) {
                    triggerXmlFallback(cid, gen)
                }
                return@launch
            }
            failedSegmentRetryAfterMs.remove(segIndex)
            loadedSegments[segIndex] = result.elems
            if (result.elems.isNotEmpty()) {
                applyFilters()
            } else if (segIndex == 1 && loadedSegments.size == 1 && !xmlFallbackRequested) {
                triggerXmlFallback(cid, gen)
            }
            if (prefetchNextOnSuccess) {
                val nextSeg = segIndex + 1
                val maxSeg = maxSegmentIndex()
                if (nextSeg <= MAX_SEGMENTS && (maxSeg == 0 || nextSeg <= maxSeg)) {
                    ensureSegmentLoaded(nextSeg, prefetchNextOnSuccess = false)
                }
            }
        }
        segmentJobs[segIndex] = job
    }

    private fun triggerXmlFallback(cid: Long, gen: Int) {
        xmlFallbackRequested = true
        networkManager.getDm(cid, object : NetResultCallback<List<DanmakuItemData>> {
            override fun onResponse(list: List<DanmakuItemData>?) {
                if (!isHostAlive() || gen != vodLoadGeneration || list.isNullOrEmpty()) return
                rawXmlDanmakus = list
                if (loadedSegments.values.all { it.isEmpty() }) {
                    applyFilters()
                }
            }

            override fun onFailure(th: Throwable?) {}
        })
    }

    fun applyFilters() {
        val allowTop = appPrefs.dmAllowTop
        val allowBottom = appPrefs.dmAllowBottom
        val blockLevel = appPrefs.dmBlockLevel
        val allowVipColor = appPrefs.dmAllowColor

        val hasSegDanmakus = loadedSegments.values.any { it.isNotEmpty() }
        val filtered: List<DanmakuItemData> = if (hasSegDanmakus) {
            buildList {
                for (segList in loadedSegments.values) {
                    for (elem in segList) {
                        if (blockLevel in 1..10 && elem.weight < blockLevel) continue
                        val mappedMode = when (elem.mode) {
                            4 -> {
                                if (!allowBottom) continue
                                DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
                            }
                            5 -> {
                                if (!allowTop) continue
                                DanmakuItemData.DANMAKU_MODE_CENTER_TOP
                            }
                            else -> DanmakuItemData.DANMAKU_MODE_ROLLING
                        }
                        val color = if (elem.isVipGradualColor && !allowVipColor) 0xFFFFFF else elem.color
                        add(
                            DanmakuItemData(
                                elem.id,
                                elem.progressMs,
                                elem.content,
                                mappedMode,
                                elem.fontSize,
                                color,
                                0, 0, 0, null, 0
                            )
                        )
                    }
                }
            }
        } else {
            rawXmlDanmakus.filter { item ->
                when (item.mode) {
                    DanmakuItemData.DANMAKU_MODE_CENTER_TOP -> allowTop
                    DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM -> allowBottom
                    else -> true
                }
            }
        }

        danmakuPlayer?.updateData(filtered)
        hasVodDanmaku = filtered.isNotEmpty()
        syncPlaybackState(seekToPlayer = true)
    }

    fun connectLiveDanmaku(roomId: Long) {
        danmakuPlayer?.updateData(emptyList())
        syncPlaybackState()

        liveWebSocket?.release()
        liveWebSocket = null
        liveFallbackPollRunnable?.let { handler.removeCallbacks(it) }
        liveFallbackPollRunnable = null
        wsReceivedDmCount = 0
        seenLiveDmKeys.clear()

        pollLiveHistoryDanmaku(roomId, isInitial = true)
        val pollTask = object : Runnable {
            override fun run() {
                if (!isHostAlive() || !isLive || wsReceivedDmCount > 0) return
                pollLiveHistoryDanmaku(roomId, isInitial = false)
                handler.postDelayed(this, 4500L)
            }
        }
        liveFallbackPollRunnable = pollTask
        handler.postDelayed(pollTask, 4500L)

        scope.launch {
            val buvid = extApi.ensureBuvidCookies()
            if (!isHostAlive()) return@launch
            requestDanmuInfoAndConnect(roomId, buvid)
        }
    }

    fun release() {
        liveFallbackPollRunnable?.let { handler.removeCallbacks(it) }
        liveFallbackPollRunnable = null
        cancelSegmentJobs()
        liveWebSocket?.release()
        liveWebSocket = null
        danmakuPlayer?.release()
        danmakuPlayer = null
    }

    companion object {
        private const val SEG_DURATION_MS = 360_000L
        private const val PREFETCH_LEAD_MS = 60_000L
        private const val MAX_SEGMENTS = 120
        private const val FAILED_SEG_RETRY_COOLDOWN_MS = 5_000L
        private const val DRIFT_CHECK_INTERVAL_MS = 2_000L
        private const val MAX_ALLOWED_DRIFT_MS = 1_500L
    }

    private fun buildConfig(speedChanged: Boolean = false): DanmakuConfig {
        val fontSize = appPrefs.dmFontSize
        val scale = AppPreferences.dmFontSizeToScale(fontSize)
        val alpha = appPrefs.dmAlpha
        val area = appPrefs.dmScreenArea
        val speed = appPrefs.dmSpeed
        val durationMs = AppPreferences.dmSpeedToDurationMs(speed)
        val existing = currentDmConfig
        val rollingMs = when {
            existing != null && !speedChanged -> existing.rollingDurationMs
            danmakuView.width > 0 -> {
                ((danmakuView.width / 682f) * durationMs).toLong().coerceIn(3000L, 9000L)
            }
            else -> durationMs
        }
        val next = (existing ?: DanmakuConfig()).copy(
            visibility = isEnabled,
            textSizeScale = scale,
            alpha = alpha,
            screenPart = AppPreferences.dmAreaToScreenPart(area),
            durationMs = durationMs,
            rollingDurationMs = rollingMs
        )
        currentDmConfig = next
        return next
    }

    private fun injectLiveDanmaku(content: String, color: Int = 0xFFFFFF, delayOffsetMs: Long = 50L) {
        if (!isHostAlive() || !isEnabled || content.isEmpty()) return
        val dmPlayer = danmakuPlayer ?: return
        val nowMs = dmPlayer.getCurrentTimeMs()
        val item = DanmakuItemData(
            liveDmSeq.incrementAndGet(),
            (nowMs + delayOffsetMs).coerceAtLeast(100L),
            content,
            DanmakuItemData.DANMAKU_MODE_ROLLING,
            25,
            color,
            0, 0, 0, null, 0
        )
        dmPlayer.send(item)
    }

    private fun pollLiveHistoryDanmaku(roomId: Long, isInitial: Boolean) {
        scope.launch {
            val history = extApi.fetchLiveHistoryDanmaku(roomId)
            if (!isHostAlive() || !isEnabled || history.isEmpty()) return@launch
            val startIdx = if (isInitial) (history.size - 6).coerceAtLeast(0) else 0
            val newItems = mutableListOf<String>()
            for (i in startIdx until history.size) {
                val item = history[i]
                val key = "${item.uid}|${item.timeline}|${item.text}"
                if (seenLiveDmKeys.add(key)) {
                    if (seenLiveDmKeys.size > 200) {
                        seenLiveDmKeys.iterator().let { it.next(); it.remove() }
                    }
                    newItems.add(item.text)
                }
            }
            newItems.forEachIndexed { idx, text ->
                injectLiveDanmaku(text, 0xFFFFFF, 100L + idx * 350L)
            }
        }
    }

    private fun requestDanmuInfoAndConnect(roomId: Long, buvid: String) {
        networkManager.getLiveChatRoomUrl(roomId, object : NetResultCallback<BaseResponse<ChatRoomWrapper>> {
            override fun onResponse(response: BaseResponse<ChatRoomWrapper>?) {
                if (!isHostAlive()) return
                val data = response?.data
                val host = data?.host_list?.firstOrNull()
                val wsUrl = if (host != null) {
                    "wss://${host.host}:${host.wss_port}/sub"
                } else {
                    "wss://broadcastlv.chat.bilibili.com:443/sub"
                }
                val token = data?.token.orEmpty()
                startLiveWebSocket(wsUrl, token, roomId, buvid)
            }

            override fun onFailure(th: Throwable?) {
                if (!isHostAlive()) return
                startLiveWebSocket("wss://broadcastlv.chat.bilibili.com:443/sub", "", roomId, buvid)
            }
        })
    }

    private fun startLiveWebSocket(wsUrl: String, token: String, roomId: Long, buvid: String) {
        liveWebSocket = WebSocketEcho.build(wsUrl, token, roomId, appState.userMid, buvid, networkManager.httpClient).apply {
            setOnDmListener { dm: DmModel ->
                wsReceivedDmCount++
                injectLiveDanmaku(dm.content, dm.color, 50L)
            }
        }
    }
}
