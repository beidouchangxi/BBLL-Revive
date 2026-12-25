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
import java.util.concurrent.atomic.AtomicLong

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
    private var danmakuLoadJob: Job? = null
    private var rawSegDanmakus: List<DanmakuSegDecoder.SegDanmakuElem> = emptyList()
    private var rawXmlDanmakus: List<DanmakuItemData> = emptyList()
    private var hasVodDanmaku: Boolean = false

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
        danmakuPlayer = dmPlayer
        syncPlaybackState()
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
    }

    fun loadVodDanmaku(cid: Long, aid: Long, durationMsProvider: () -> Long) {
        danmakuLoadJob?.cancel()
        rawSegDanmakus = emptyList()
        rawXmlDanmakus = emptyList()
        hasVodDanmaku = false
        syncPlaybackState()
        danmakuLoadJob = scope.launch {
            val segs = extApi.fetchSegDanmaku(cid, aid, 1)
            if (!isHostAlive()) return@launch
            if (segs.isNotEmpty()) {
                rawSegDanmakus = segs
                applyFilters()
                val durMs = durationMsProvider()
                val segCount = ((durMs / 360_000L).toInt() + 1).coerceIn(1, 12)
                if (segCount > 1) {
                    val all = segs.toMutableList()
                    for (idx in 2..segCount) {
                        val more = extApi.fetchSegDanmaku(cid, aid, idx)
                        if (more.isEmpty()) break
                        all.addAll(more)
                    }
                    if (isHostAlive()) {
                        rawSegDanmakus = all
                        applyFilters()
                    }
                }
            } else {
                networkManager.getDm(cid, object : NetResultCallback<List<DanmakuItemData>> {
                    override fun onResponse(list: List<DanmakuItemData>?) {
                        if (!isHostAlive() || list.isNullOrEmpty()) return
                        rawXmlDanmakus = list
                        applyFilters()
                    }

                    override fun onFailure(th: Throwable?) {}
                })
            }
        }
    }

    fun applyFilters() {
        val allowTop = appPrefs.dmAllowTop
        val allowBottom = appPrefs.dmAllowBottom
        val blockLevel = appPrefs.dmBlockLevel
        val allowVipColor = appPrefs.dmAllowColor

        val filtered: List<DanmakuItemData> = if (rawSegDanmakus.isNotEmpty()) {
            rawSegDanmakus.mapNotNull { elem ->
                if (blockLevel in 1..10 && elem.weight < blockLevel) return@mapNotNull null
                val mappedMode = when (elem.mode) {
                    4 -> {
                        if (!allowBottom) return@mapNotNull null
                        DanmakuItemData.DANMAKU_MODE_CENTER_BOTTOM
                    }
                    5 -> {
                        if (!allowTop) return@mapNotNull null
                        DanmakuItemData.DANMAKU_MODE_CENTER_TOP
                    }
                    else -> DanmakuItemData.DANMAKU_MODE_ROLLING
                }
                val color = if (elem.isVipGradualColor && !allowVipColor) 0xFFFFFF else elem.color
                DanmakuItemData(
                    elem.id,
                    elem.progressMs,
                    elem.content,
                    mappedMode,
                    elem.fontSize,
                    color,
                    0, 0, 0, null, 0
                )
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
        danmakuLoadJob?.cancel()
        danmakuLoadJob = null
        liveWebSocket?.release()
        liveWebSocket = null
        danmakuPlayer?.release()
        danmakuPlayer = null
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
