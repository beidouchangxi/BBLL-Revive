package tv.bbll.revive.ui.player

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.widget.LinearLayoutCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import com.bumptech.glide.Glide
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import com.bumptech.glide.request.RequestOptions
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.render.SimpleRenderer
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastPlaybackState
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.dm.DmModel
import tv.bbll.revive.model.live.LivePlayUrlDataModel
import tv.bbll.revive.model.player.DashMediaModel
import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.model.player.WatchingTotalNumberModel
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.model.video.quality.FnvalGenerator
import tv.bbll.revive.model.video.quality.VideoQuality
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.DanmakuSegDecoder
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.chat.WebSocketEcho
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.ChatRoomWrapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.EpisodePickerDialog
import tv.bbll.revive.ui.dialog.OwnerVideosDialog
import tv.bbll.revive.ui.dialog.VideoActionDialog
import tv.bbll.revive.ui.fragment.SettingsFragment
import tv.bbll.revive.ui.view.exoplayer.MyPlayerSettingView
import tv.bbll.revive.ui.view.exoplayer.MyPlayerView
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.PrefUtil
import org.json.JSONObject
import org.koin.android.ext.android.inject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(UnstableApi::class)
class VideoPlayerFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val extApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val appPrefs: AppPreferences by inject()

    private lateinit var playerView: MyPlayerView
    private lateinit var debugContainer: View
    private lateinit var debugText: TextView
    private lateinit var bottomProgressBar: ProgressBar

    private var exoPlayer: ExoPlayer? = null
    private var danmakuPlayer: DanmakuPlayer? = null
    private var currentDmConfig: DanmakuConfig? = null
    private var liveWebSocket: WebSocketEcho? = null
    private var highEnergyBarController: HighEnergyBarController? = null
    private var skipClipController: SkipClipController? = null
    private var subtitleController: SubtitleController? = null
    private var danmakuLoadJob: Job? = null
    private var rawSegDanmakus: List<DanmakuSegDecoder.SegDanmakuElem> = emptyList()
    private var rawXmlDanmakus: List<DanmakuItemData> = emptyList()
    private var currentPgcDetail: EpisodesDetailModel? = null

    private var currentBvid: String = ""
    private var currentAid: Long = 0L
    private var currentCid: Long = 0L
    private var currentEpId: Long = 0L
    private var currentSeasonId: Long = 0L
    private var currentTitle: String = ""
    private var currentUpName: String = ""
    private var pendingResumeMs: Long = 0L
    private var currentUpMid: String = ""
    private var currentUpFace: String = ""
    private var currentViewCount: Long = 0L
    private var currentPubDate: Long = 0L
    private var currentWatchingTotal: String = ""
    private var currentVideoDetail: VideoDetailModel? = null
    private var relatedAdapter: tv.bbll.revive.ui.adapter.VideoGridAdapter? = null
    private var relatedLoaded: Boolean = false
    private var isLive: Boolean = false
    private var liveRoomId: Long = 0L
    private var liveQuality: Int = 10000
    private val liveDmSeq = java.util.concurrent.atomic.AtomicLong(1L)
    private var wsReceivedDmCount: Int = 0
    private val seenLiveDmKeys = LinkedHashSet<String>()
    private var liveFallbackPollRunnable: Runnable? = null

    private var commentSort: Int = 2 // 2=hot, 0=new
    private var commentPage: Int = 1
    private var activeThreadRoot: CommentEntry? = null
    private var threadPage: Int = 1

    private var currentPlayInfo: PlayInfoModel? = null
    private var selectedQuality: Int = 80 // 1080P default
    private var selectedSpeed: Float = 1.0f
    private var selectedScreenRatio: String = "自适应"
    private var dmEnabled: Boolean = true
    private var repeatMode: Int = 0 // 0=order, 1=loop one, 2=stop after play
    @Volatile
    private var cachedCastState: CastPlaybackState = CastPlaybackState(status = CastPlaybackState.STATUS_LOADING)

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSeekTargetMs: Long = -1L
    private var pendingSeekDeltaSec: Int = 0
    private var seekHudContainer: FrameLayout? = null
    private var seekHudRipple: View? = null
    private var seekHudChevrons: List<TextView> = emptyList()
    private var seekHudDelta: TextView? = null
    private var seekHudTime: TextView? = null
    private val hideSeekHudRunnable = Runnable {
        seekHudContainer?.animate()?.alpha(0f)?.setDuration(200L)?.withEndAction {
            seekHudContainer?.visibility = View.GONE
        }?.start()
    }
    private val commitSeekRunnable = Runnable {
        val target = pendingSeekTargetMs
        pendingSeekTargetMs = -1L
        pendingSeekDeltaSec = 0
        if (target >= 0L) {
            exoPlayer?.seekTo(target)
            danmakuPlayer?.seekTo(target)
        }
        handler.removeCallbacks(hideSeekHudRunnable)
        handler.postDelayed(hideSeekHudRunnable, 350L)
    }
    private val bottomBarTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (p != null && p.duration > 0 && pendingSeekTargetMs < 0L) {
                val pct = ((p.currentPosition * 10000L) / p.duration).toInt().coerceIn(0, 10000)
                bottomProgressBar.progress = pct
                if (!isLive) {
                    skipClipController?.onPositionTick(p.currentPosition, p.duration)
                    subtitleController?.onPositionTick(p.currentPosition)
                }
            }
            refreshCastStateSnapshot()
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_video_player, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        playerView = view.findViewById(R.id.playerView)
        debugContainer = view.findViewById(R.id.view_debug)
        debugText = view.findViewById(R.id.text_debug)
        bottomProgressBar = view.findViewById(R.id.bottom_progress_bar)

        debugContainer.visibility = if (PrefUtil.getBoolean(requireContext(), "showDebug", false)) View.VISIBLE else View.GONE
        bottomProgressBar.max = 10000
        bottomProgressBar.visibility = if (PrefUtil.getBoolean(requireContext(), "showBottomProgressBar", true)) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.text_clock)?.visibility =
            if (PrefUtil.getBoolean(requireContext(), "showClockInPlayer", false)) View.VISIBLE else View.GONE
        dmEnabled = appPrefs.dmSwitch
        selectedQuality = appPrefs.defaultQuality
        selectedSpeed = appPrefs.defaultPlaySpeed
        repeatMode = when (appPrefs.continuationPlayType) {
            1 -> 0 // auto play next
            2 -> 1 // loop one
            else -> 2 // stop after play
        }

        val args = arguments
        currentBvid = args?.getString(ARG_BVID).orEmpty()
        currentAid = args?.getLong(ARG_AID, 0L) ?: 0L
        currentCid = args?.getLong(ARG_CID, 0L) ?: 0L
        currentEpId = args?.getLong(ARG_EP_ID, 0L) ?: 0L
        currentSeasonId = args?.getLong(ARG_SEASON_ID, 0L) ?: 0L
        currentTitle = args?.getString(ARG_TITLE).orEmpty()
        currentUpName = args?.getString(ARG_UP_NAME).orEmpty()
        currentUpMid = args?.getString(ARG_UP_MID).orEmpty()
        pendingResumeMs = (args?.getLong(ARG_RESUME_SEC, 0L) ?: 0L).coerceAtLeast(0L) * 1000L
        isLive = args?.getBoolean(ARG_IS_LIVE, false) ?: false
        liveRoomId = args?.getLong(ARG_LIVE_ROOM_ID, 0L) ?: 0L

        playerView.controller.textTitle.text = currentTitle
        playerView.controller.textSubTitle.text = currentUpName
        if (isLive) {
            bottomProgressBar.visibility = View.GONE
            playerView.controller.configureForLive(true)
        }

        initPlayer()
        initDanmaku()
        initControls()
        highEnergyBarController = HighEnergyBarController(
            curveView = playerView.controller.highEnergyProgress,
            scope = viewLifecycleOwner.lifecycleScope,
            httpClient = networkManager.httpClient
        )
        (view as? ViewGroup)?.let { root ->
            skipClipController = SkipClipController(
                rootContainer = root,
                isEnabledProvider = { appPrefs.skipIntroOutro },
                onSkipSeek = { targetMs ->
                    exoPlayer?.seekTo(targetMs)
                    danmakuPlayer?.seekTo(targetMs)
                }
            )
        }
        view.findViewById<TextView>(R.id.text_subtitle)?.let { subTv ->
            subtitleController = SubtitleController(subTv, viewLifecycleOwner.lifecycleScope, extApi).apply {
                configure(appPrefs.defaultSubtitle, appPrefs.subtitleFontSize)
            }
        }

        if (isLive && liveRoomId > 0L) {
            loadLiveStream(liveRoomId)
        } else if (currentEpId > 0L) {
            loadPgcPlayUrl(currentEpId, currentSeasonId.takeIf { it > 0L }, currentCid.takeIf { it > 0L }, currentAid.takeIf { it > 0L })
        } else if (currentCid > 0L) {
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            // Also fetch video detail & related videos in background for instant open
            loadVideoDetail(autoPlayIfMissingCid = false)
            preloadRelatedVideos()
        } else if (currentBvid.isNotEmpty() || currentAid > 0L) {
            loadVideoDetail(autoPlayIfMissingCid = true)
            preloadRelatedVideos()
        }
    }

    private fun initPlayer() {
        val player = ExoPlayer.Builder(requireContext()).build()
        player.repeatMode = if (repeatMode == 1) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exoPlayer = player
        playerView.player = player
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playerView.showError("播放失败: ${error.errorCodeName}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    if (dmEnabled) danmakuPlayer?.start()
                    if (!isLive) {
                        danmakuPlayer?.seekTo(player.currentPosition)
                    }
                } else {
                    danmakuPlayer?.pause()
                }
                refreshCastStateSnapshot()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshCastStateSnapshot()
                if (playbackState == Player.STATE_ENDED && !isLive) {
                    reportProgress(player.duration / 1000L)
                    if (repeatMode == 0 && playAdjacentEpisode(+1, silentIfNone = true)) {
                        return
                    }
                    if (appPrefs.exitPlayerAfterPlay) {
                        parentFragmentManager.popBackStack()
                    }
                }
            }
        })
        handler.post(bottomBarTicker)
    }

    private fun buildDanmakuConfig(speedChanged: Boolean = false): DanmakuConfig {
        val ctx = requireContext()
        val fontSize = PrefUtil.getInt(ctx, "dmFontSize", 43)
        val scale = SettingsFragment.dmFontSizeToScale(fontSize)
        val alpha = PrefUtil.getFloat(ctx, "dmAlpha", 1.0f)
        val area = PrefUtil.getString(ctx, "dmScreenArea", "1/4")
        val speed = PrefUtil.getInt(ctx, "dmSpeed", 4)
        val durationMs = SettingsFragment.dmSpeedToDurationMs(speed)
        val existing = currentDmConfig
        val rollingMs = when {
            existing != null && !speedChanged -> existing.rollingDurationMs
            playerView.danmakuView.width > 0 -> {
                ((playerView.danmakuView.width / 682f) * durationMs).toLong().coerceIn(3000L, 9000L)
            }
            else -> durationMs
        }
        val next = (existing ?: DanmakuConfig()).copy(
            visibility = dmEnabled,
            textSizeScale = scale,
            alpha = alpha,
            screenPart = SettingsFragment.dmAreaToScreenPart(area),
            durationMs = durationMs,
            rollingDurationMs = rollingMs
        )
        currentDmConfig = next
        return next
    }

    private fun initDanmaku() {
        val dmPlayer = DanmakuPlayer(SimpleRenderer())
        dmPlayer.bindView(playerView.danmakuView)
        dmPlayer.updateConfig(buildDanmakuConfig(speedChanged = true))
        danmakuPlayer = dmPlayer
    }

    private fun initControls() {
        val ctrl = playerView.controller
        ctrl.onVisibilityChange = { visible ->
            highEnergyBarController?.setControllerVisible(visible && !isLive)
            if (!isLive && appPrefs.showBottomProgressBar) {
                bottomProgressBar.visibility = if (visible) View.GONE else View.VISIBLE
            }
        }
        ctrl.onSeekRequested = { targetMs ->
            exoPlayer?.seekTo(targetMs)
            danmakuPlayer?.seekTo(targetMs)
            refreshCastStateSnapshot()
        }
        ctrl.buttonPrevious.setOnClickListener {
            playAdjacentEpisode(-1, silentIfNone = false)
            ctrl.resetAutoHide()
        }
        ctrl.buttonNext.setOnClickListener {
            playAdjacentEpisode(+1, silentIfNone = false)
            ctrl.resetAutoHide()
        }
        ctrl.buttonDmSwitch.setImageResource(if (dmEnabled) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable)
        ctrl.buttonDmSwitch.setOnClickListener {
            dmEnabled = !dmEnabled
            PrefUtil.putBoolean(requireContext(), "dmSwitch", dmEnabled)
            ctrl.buttonDmSwitch.setImageResource(if (dmEnabled) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable)
            danmakuPlayer?.updateConfig(buildDanmakuConfig())
            if (dmEnabled && exoPlayer?.isPlaying == true) {
                danmakuPlayer?.start()
                danmakuPlayer?.seekTo(exoPlayer?.currentPosition ?: 0L)
            } else {
                danmakuPlayer?.pause()
            }
            ctrl.resetAutoHide()
        }
        ctrl.buttonSettings.setOnClickListener {
            ctrl.hide()
            openPlayerSettings()
        }
        ctrl.buttonLiveSettings.setOnClickListener {
            ctrl.hide()
            openLiveQualitySettings()
        }
        ctrl.buttonChooseEpisode.setOnClickListener {
            ctrl.hide()
            openEpisodePicker()
        }
        ctrl.buttonComment.setOnClickListener {
            ctrl.hide()
            openCommentsPanel()
        }
        ctrl.buttonMore.setOnClickListener {
            ctrl.hide()
            VideoActionDialog(
                requireContext(),
                networkManager,
                appState,
                currentAid,
                currentBvid
            ).show()
        }
        ctrl.buttonUpInfo.setOnClickListener {
            if (currentUpMid.isNotEmpty()) {
                ctrl.hide()
                openOwnerVideosDialog()
            } else {
                Toast.makeText(requireContext(), "正在获取 UP 主信息，请稍后再试", Toast.LENGTH_SHORT).show()
            }
        }
        ctrl.buttonRelated.setOnClickListener {
            ctrl.hide()
            toggleRelatedVideos()
        }
        ctrl.buttonRepeat.setOnClickListener {
            repeatMode = (repeatMode + 1) % 3
            exoPlayer?.repeatMode = if (repeatMode == 1) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val (icon, label) = when (repeatMode) {
                1 -> R.drawable.icon_loop_one_play to "单集循环"
                2 -> R.drawable.icon_order_all_play to "播完暂停"
                else -> R.drawable.icon_order_all_play to "顺序播放"
            }
            ctrl.buttonRepeat.setImageResource(icon)
            Toast.makeText(requireContext(), label, Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
        }
        ctrl.buttonClose.setOnClickListener {
            parentFragmentManager.popBackStack()
        }
        view?.findViewById<View>(R.id.button_close_comments)?.setOnClickListener {
            activeThreadRoot = null
            view?.findViewById<View>(R.id.view_comments_panel)?.visibility = View.GONE
        }
        view?.findViewById<View>(R.id.button_comment_back_thread)?.setOnClickListener {
            exitCommentThread()
        }
        view?.findViewById<View>(R.id.button_comment_hot)?.setOnClickListener {
            activeThreadRoot = null
            commentSort = 2
            commentPage = 1
            loadComments()
        }
        view?.findViewById<View>(R.id.button_comment_new)?.setOnClickListener {
            activeThreadRoot = null
            commentSort = 0
            commentPage = 1
            loadComments()
        }
        view?.findViewById<View>(R.id.button_comment_prev_page)?.setOnClickListener {
            if (activeThreadRoot != null) {
                if (threadPage > 1) {
                    threadPage--
                    loadCommentThread(activeThreadRoot!!)
                }
            } else if (commentPage > 1) {
                commentPage--
                loadComments()
            }
        }
        view?.findViewById<View>(R.id.button_comment_next_page)?.setOnClickListener {
            if (activeThreadRoot != null) {
                threadPage++
                loadCommentThread(activeThreadRoot!!)
            } else {
                commentPage++
                loadComments()
            }
        }
        view?.findViewById<View>(R.id.button_close_related)?.setOnClickListener {
            view?.findViewById<View>(R.id.view_related)?.visibility = View.GONE
        }
        playerView.setOnClickListener {
            if (ctrl.isControllerVisible()) ctrl.hide() else ctrl.show()
        }
    }

    private fun openEpisodePicker() {
        val detail = currentVideoDetail?.view
        val pages = detail?.pages.orEmpty()
        val sections = detail?.ugc_season?.sections.orEmpty()

        val allUgcEpisodes = sections.flatMap { it.episodes.orEmpty() }
        val hasNestedPages = allUgcEpisodes.isNotEmpty() && (
            pages.size > 1 ||
                allUgcEpisodes.any { (it.pages?.size ?: 0) > 1 }
            )

        if (hasNestedPages) {
            val groups = allUgcEpisodes.map { ep ->
                val epPages = when {
                    !ep.pages.isNullOrEmpty() -> ep.pages
                    ep.aid == currentAid && pages.isNotEmpty() -> pages
                    else -> emptyList()
                }
                val children = epPages.mapIndexed { idx, p ->
                    val part = p.part.orEmpty().ifEmpty { "第 ${idx + 1} P" }
                    EpisodePickerDialog.EpisodeItem(
                        label = "P${idx + 1}  $part",
                        aid = ep.aid,
                        bvid = ep.bvid.orEmpty(),
                        cid = p.cid
                    )
                }
                EpisodePickerDialog.EpisodeGroup(
                    title = ep.title.orEmpty(),
                    aid = ep.aid,
                    bvid = ep.bvid.orEmpty(),
                    cid = ep.cid,
                    children = children
                )
            }
            val dialogTitle = detail?.ugc_season?.title?.takeIf { it.isNotEmpty() } ?: "合集选集"
            EpisodePickerDialog(
                context = requireContext(),
                title = dialogTitle,
                episodes = emptyList(),
                currentCid = currentCid,
                currentAid = currentAid,
                groups = groups,
                lazyFetchChildren = { group, onLoaded ->
                    networkManager.getVideoPv(
                        group.aid.takeIf { it > 0L },
                        group.bvid.takeIf { it.isNotEmpty() },
                        object : NetResultCallback<BaseResponse<List<tv.bbll.revive.model.video.VideoPvModel>>> {
                            override fun onResponse(response: BaseResponse<List<tv.bbll.revive.model.video.VideoPvModel>>?) {
                                if (!isAdded) return
                                val list = response?.data.orEmpty().mapIndexed { idx, p ->
                                    val part = p.part.orEmpty().ifEmpty { "第 ${idx + 1} P" }
                                    EpisodePickerDialog.EpisodeItem(
                                        label = "P${idx + 1}  $part",
                                        aid = group.aid,
                                        bvid = group.bvid,
                                        cid = p.cid
                                    )
                                }
                                onLoaded(list)
                            }

                            override fun onFailure(th: Throwable?) {
                                if (!isAdded) return
                                onLoaded(emptyList())
                            }
                        }
                    )
                }
            ) { ep ->
                val aidChanged = ep.aid != currentAid
                currentAid = ep.aid
                currentBvid = ep.bvid
                currentCid = ep.cid
                currentTitle = ep.label
                playerView.controller.textTitle.text = currentTitle
                loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                if (aidChanged) {
                    loadVideoDetail(autoPlayIfMissingCid = false)
                }
            }.show()
            return
        }

        val episodes = mutableListOf<EpisodePickerDialog.EpisodeItem>()
        if (pages.size > 1) {
            pages.forEachIndexed { idx, p ->
                val part = p.part.orEmpty().ifEmpty { "第 ${idx + 1} P" }
                episodes.add(
                    EpisodePickerDialog.EpisodeItem(
                        label = "P${idx + 1}  $part",
                        aid = currentAid,
                        bvid = currentBvid,
                        cid = p.cid
                    )
                )
            }
        }
        if (episodes.isEmpty() && allUgcEpisodes.isNotEmpty()) {
            allUgcEpisodes.forEachIndexed { idx, ep ->
                episodes.add(
                    EpisodePickerDialog.EpisodeItem(
                        label = "${idx + 1}. ${ep.title.orEmpty()}",
                        aid = ep.aid,
                        bvid = ep.bvid.orEmpty(),
                        cid = ep.cid
                    )
                )
            }
        }
        if (episodes.isEmpty()) {
            episodes.add(
                EpisodePickerDialog.EpisodeItem(
                    label = "P1  ${currentTitle.ifEmpty { "当前视频" }}",
                    aid = currentAid,
                    bvid = currentBvid,
                    cid = currentCid
                )
            )
        }
        val dialogTitle = detail?.ugc_season?.title?.takeIf { it.isNotEmpty() } ?: "选集 (${episodes.size})"
        EpisodePickerDialog(requireContext(), dialogTitle, episodes, currentCid) { ep ->
            val aidChanged = ep.aid != currentAid
            currentAid = ep.aid
            currentBvid = ep.bvid
            currentCid = ep.cid
            currentTitle = ep.label
            playerView.controller.textTitle.text = currentTitle
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            if (aidChanged) {
                loadVideoDetail(autoPlayIfMissingCid = false)
            }
        }.show()
    }

    private fun openOwnerVideosDialog() {
        val wasPlaying = exoPlayer?.isPlaying == true
        if (wasPlaying) {
            exoPlayer?.pause()
        }
        var switchedVideo = false
        val dialog = OwnerVideosDialog(
            context = requireContext(),
            networkManager = networkManager,
            appState = appState,
            upMid = currentUpMid,
            upName = currentUpName,
            upFace = currentUpFace,
            currentBvid = currentBvid,
            currentAid = currentAid
        ) { item ->
            switchedVideo = true
            (activity as? tv.bbll.revive.ui.MainActivity)?.let { act ->
                parentFragmentManager.popBackStack()
                act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            }
        }
        dialog.setOnDismissListener {
            if (!switchedVideo && wasPlaying && isAdded) {
                exoPlayer?.play()
            }
        }
        dialog.show()
    }

    private fun openCommentsPanel() {
        val root = view ?: return
        val panel = root.findViewById<View>(R.id.view_comments_panel) ?: return
        val dp = resources.displayMetrics.density
        // Floating rounded dark frosted glass card matching original BBLL style
        panel.background = GradientDrawable().apply {
            setColor(Color.parseColor("#D9181A22"))
            cornerRadius = 18f * dp
            setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
        }
        val lp = panel.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            val m = (16f * dp).toInt()
            lp.setMargins(m, m, m, m)
            panel.layoutParams = lp
        }
        panel.visibility = View.VISIBLE
        activeThreadRoot = null
        commentPage = 1
        root.findViewById<View>(R.id.button_comment_back_thread)?.visibility = View.GONE
        root.findViewById<View>(R.id.button_comment_hot)?.visibility = View.VISIBLE
        root.findViewById<View>(R.id.button_comment_new)?.visibility = View.VISIBLE
        updateCommentTabStyle()
        panel.post {
            root.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        }
        loadComments()
    }

    private fun exitCommentThread() {
        val root = view ?: return
        activeThreadRoot = null
        root.findViewById<View>(R.id.button_comment_back_thread)?.visibility = View.GONE
        root.findViewById<View>(R.id.button_comment_hot)?.visibility = View.VISIBLE
        root.findViewById<View>(R.id.button_comment_new)?.visibility = View.VISIBLE
        root.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        loadComments()
    }

    private fun updateCommentTabStyle() {
        val root = view ?: return
        val hotBtn = root.findViewById<TextView>(R.id.button_comment_hot)
        val newBtn = root.findViewById<TextView>(R.id.button_comment_new)
        hotBtn?.setTextColor(if (commentSort == 2) Color.WHITE else Color.parseColor("#99FFFFFF"))
        newBtn?.setTextColor(if (commentSort == 0) Color.WHITE else Color.parseColor("#99FFFFFF"))
    }

    private data class CommentEntry(
        val rpid: Long,
        val author: String,
        val avatar: String,
        val level: Int,
        val isTop: Boolean,
        val ctime: Long,
        var likes: Int,
        var isLiked: Boolean = false,
        val message: String,
        val pictures: List<String>,
        val subReplies: List<Pair<String, String>>,
        val subReplyCount: Int
    )

    private fun biliGlideUrl(rawUrl: String): Any {
        val norm = when {
            rawUrl.startsWith("//") -> "https:$rawUrl"
            rawUrl.startsWith("http://") -> rawUrl.replaceFirst("http://", "https://")
            else -> rawUrl
        }
        return GlideUrl(
            norm,
            LazyHeaders.Builder()
                .addHeader("Referer", "https://www.bilibili.com")
                .addHeader("User-Agent", networkManager.currentUA)
                .build()
        )
    }

    private fun showFullImageDialog(pictures: List<String>, startIndex: Int = 0) {
        val ctx = context ?: return
        if (pictures.isEmpty()) return
        val dlg = Dialog(ctx, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.parseColor("#F2000000")))

        val dp = resources.displayMetrics.density
        val zoomLevels = floatArrayOf(1.0f, 1.75f, 2.5f, 3.5f)
        var zoomIdx = 0
        var picIdx = startIndex.coerceIn(0, pictures.lastIndex)
        var panX = 0f
        var panY = 0f

        val iv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val hud = TextView(ctx).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding((18f * dp).toInt(), (8f * dp).toInt(), (18f * dp).toInt(), (8f * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#AA000000"))
                cornerRadius = 20f * dp
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = (24f * dp).toInt() }
        }

        fun updateHud() {
            val scale = zoomLevels[zoomIdx]
            val idxPart = if (pictures.size > 1) "${picIdx + 1}/${pictures.size}  ·  " else ""
            hud.text = if (scale > 1.0f) {
                "${idxPart}${scale}x  ·  方向键平移  ·  中键继续放大/还原  ·  返回关闭"
            } else {
                val navPart = if (pictures.size > 1) "左右切图  ·  " else ""
                "${idxPart}1.0x  ·  中键/上键放大  ·  ${navPart}返回关闭"
            }
        }

        fun applyTransform() {
            val scale = zoomLevels[zoomIdx]
            if (scale <= 1.0f) {
                panX = 0f
                panY = 0f
            } else {
                val maxX = (iv.width * (scale - 1f) * 0.5f).coerceAtLeast(0f)
                val maxY = (iv.height * (scale - 1f) * 0.5f).coerceAtLeast(0f)
                panX = panX.coerceIn(-maxX, maxX)
                panY = panY.coerceIn(-maxY, maxY)
            }
            iv.animate()
                .scaleX(scale)
                .scaleY(scale)
                .translationX(panX)
                .translationY(panY)
                .setDuration(140L)
                .start()
            updateHud()
        }

        fun loadCurrentPic() {
            zoomIdx = 0
            panX = 0f
            panY = 0f
            iv.scaleX = 1f
            iv.scaleY = 1f
            iv.translationX = 0f
            iv.translationY = 0f
            Glide.with(this)
                .load(biliGlideUrl(pictures[picIdx]))
                .fitCenter()
                .into(iv)
            updateHud()
        }

        val container = FrameLayout(ctx).apply {
            isFocusable = true
            isClickable = true
            setOnClickListener {
                zoomIdx = (zoomIdx + 1) % zoomLevels.size
                applyTransform()
            }
            setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val scale = zoomLevels[zoomIdx]
                val panStep = 140f * dp
                when (keyCode) {
                    KeyEvent.KEYCODE_BACK -> {
                        dlg.dismiss()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        zoomIdx = (zoomIdx + 1) % zoomLevels.size
                        applyTransform()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (scale > 1.0f) {
                            panY += panStep
                            applyTransform()
                        } else {
                            zoomIdx = (zoomIdx + 1).coerceAtMost(zoomLevels.lastIndex)
                            applyTransform()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (scale > 1.0f) {
                            panY -= panStep
                            applyTransform()
                        } else if (zoomIdx > 0) {
                            zoomIdx--
                            applyTransform()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (scale > 1.0f) {
                            panX += panStep
                            applyTransform()
                        } else if (pictures.size > 1) {
                            picIdx = (picIdx - 1 + pictures.size) % pictures.size
                            loadCurrentPic()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (scale > 1.0f) {
                            panX -= panStep
                            applyTransform()
                        } else if (pictures.size > 1) {
                            picIdx = (picIdx + 1) % pictures.size
                            loadCurrentPic()
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        container.addView(iv)
        container.addView(hud)
        dlg.setContentView(container)
        dlg.show()
        loadCurrentPic()
        container.requestFocus()
    }

    private fun parseReplyObj(r: JSONObject, pinned: Boolean): CommentEntry? {
        val member = r.optJSONObject("member")
        val content = r.optJSONObject("content")
        val msg = content?.optString("message").orEmpty()
        if (msg.isEmpty()) return null
        val pics = mutableListOf<String>()
        val picArr = content?.optJSONArray("pictures")
        if (picArr != null) {
            for (k in 0 until picArr.length().coerceAtMost(3)) {
                val src = picArr.optJSONObject(k)?.optString("img_src").orEmpty()
                if (src.isNotEmpty()) pics.add(src)
            }
        }
        val subs = mutableListOf<Pair<String, String>>()
        val subArr = r.optJSONArray("replies")
        if (subArr != null) {
            for (k in 0 until subArr.length().coerceAtMost(2)) {
                val sr = subArr.optJSONObject(k) ?: continue
                val sName = sr.optJSONObject("member")?.optString("uname").orEmpty()
                val sMsg = sr.optJSONObject("content")?.optString("message").orEmpty()
                if (sMsg.isNotEmpty()) subs.add(sName to sMsg)
            }
        }
        return CommentEntry(
            rpid = r.optLong("rpid", 0L),
            author = member?.optString("uname").orEmpty(),
            avatar = member?.optString("avatar").orEmpty(),
            level = member?.optJSONObject("level_info")?.optInt("current_level", 0) ?: 0,
            isTop = pinned,
            ctime = r.optLong("ctime", 0L),
            likes = r.optInt("like", 0),
            isLiked = r.optInt("action", 0) == 1,
            message = msg,
            pictures = pics,
            subReplies = subs,
            subReplyCount = r.optInt("rcount", subs.size)
        )
    }

    private fun loadCommentThread(rootComment: CommentEntry) {
        val rootView = view ?: return
        val listLayout = rootView.findViewById<LinearLayoutCompat>(R.id.view_comments_list) ?: return
        val titleTv = rootView.findViewById<TextView>(R.id.text_comments_title)
        val pager = rootView.findViewById<View>(R.id.view_comments_pager)
        val pageInfo = rootView.findViewById<TextView>(R.id.text_comment_page_info)
        val backBtn = rootView.findViewById<View>(R.id.button_comment_back_thread)
        val scrollView = rootView.findViewById<ScrollView>(R.id.scroll_comments)

        activeThreadRoot = rootComment
        backBtn?.visibility = View.VISIBLE
        rootView.findViewById<View>(R.id.button_comment_hot)?.visibility = View.GONE
        rootView.findViewById<View>(R.id.button_comment_new)?.visibility = View.GONE
        titleTv?.text = "回复详情 (${rootComment.subReplyCount})"
        listLayout.removeAllViews()
        listLayout.addView(makeCommentMessage("正在加载楼中楼回复..."))

        val urlStr = "https://api.bilibili.com/x/v2/reply/reply?type=1&oid=$currentAid&root=${rootComment.rpid}&pn=$threadPage&ps=20"
        val cookieHeader = buildCookieHeader()
        Thread {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://www.bilibili.com")
                    if (cookieHeader.isNotEmpty()) setRequestProperty("Cookie", cookieHeader)
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val data = JSONObject(body).optJSONObject("data")
                val replies = data?.optJSONArray("replies")
                val totalCount = data?.optJSONObject("page")?.optInt("count", 0) ?: 0
                val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)

                val parsed = mutableListOf<CommentEntry>()
                if (threadPage == 1) {
                    parsed.add(rootComment.copy(subReplies = emptyList(), subReplyCount = 0))
                }
                if (replies != null) {
                    for (i in 0 until replies.length()) {
                        val r = replies.optJSONObject(i) ?: continue
                        parseReplyObj(r, false)?.let { parsed.add(it) }
                    }
                }
                handler.post {
                    if (!isAdded || activeThreadRoot?.rpid != rootComment.rpid) return@post
                    titleTv?.text = "回复详情 (${totalCount}条)"
                    renderCommentCards(parsed, isThreadMode = true, topAnchorId = R.id.button_comment_back_thread)
                    scrollView?.scrollTo(0, 0)
                    pager?.visibility = View.VISIBLE
                    pageInfo?.text = "$threadPage / $totalPages"
                }
            } catch (e: Exception) {
                handler.post {
                    if (!isAdded) return@post
                    listLayout.removeAllViews()
                    listLayout.addView(makeCommentMessage("楼中楼加载失败: ${e.message}"))
                }
            }
        }.start()
    }

    private fun renderCommentCards(entries: List<CommentEntry>, isThreadMode: Boolean, topAnchorId: Int) {
        val rootView = view ?: return
        val listLayout = rootView.findViewById<LinearLayoutCompat>(R.id.view_comments_list) ?: return
        val prevBtn = rootView.findViewById<View>(R.id.button_comment_prev_page)
        val nextBtn = rootView.findViewById<View>(R.id.button_comment_next_page)
        listLayout.removeAllViews()
        if (entries.isEmpty()) {
            listLayout.addView(makeCommentMessage("暂无评论"))
            return
        }
        val dp = resources.displayMetrics.density
        val built = entries.map { entry -> buildCommentCard(entry, dp, isThreadMode) }
        built.forEach { (card, _) ->
            card.id = View.generateViewId()
            listLayout.addView(card)
        }
        // Deterministic vertical + horizontal (right -> image thumbnails) focus chain
        built.forEachIndexed { idx, (card, thumbViews) ->
            val upId = if (idx > 0) built[idx - 1].first.id else topAnchorId
            val downId = if (idx < built.lastIndex) built[idx + 1].first.id else R.id.button_comment_next_page
            card.nextFocusLeftId = card.id
            card.nextFocusUpId = upId
            card.nextFocusDownId = downId
            if (thumbViews.isNotEmpty()) {
                card.nextFocusRightId = thumbViews.first().id
                thumbViews.forEachIndexed { tIdx, tv ->
                    tv.nextFocusLeftId = if (tIdx == 0) card.id else thumbViews[tIdx - 1].id
                    tv.nextFocusRightId = if (tIdx < thumbViews.lastIndex) thumbViews[tIdx + 1].id else tv.id
                    tv.nextFocusUpId = upId
                    tv.nextFocusDownId = downId
                }
            } else {
                card.nextFocusRightId = card.id
            }
        }
        rootView.findViewById<View>(topAnchorId)?.nextFocusDownId = built.first().first.id
        if (!isThreadMode) {
            rootView.findViewById<View>(R.id.button_comment_new)?.nextFocusDownId = built.first().first.id
        }
        prevBtn?.nextFocusUpId = built.last().first.id
        nextBtn?.nextFocusUpId = built.last().first.id
        prevBtn?.nextFocusDownId = prevBtn?.id ?: View.NO_ID
        nextBtn?.nextFocusDownId = nextBtn?.id ?: View.NO_ID
        built.first().first.requestFocus()
    }

    private fun formatRelativeTime(ctimeSec: Long): String {
        val diff = (System.currentTimeMillis() / 1000L - ctimeSec).coerceAtLeast(0L)
        return when {
            diff < 60 -> "刚刚发布"
            diff < 3600 -> "${diff / 60}分钟前发布"
            diff < 86400 -> "${diff / 3600}小时前发布"
            diff < 86400 * 30 -> "${diff / 86400}天前发布"
            diff < 86400 * 365 -> "${diff / (86400 * 30)}个月前发布"
            else -> "${diff / (86400 * 365)}年前发布"
        }
    }

    private fun loadComments() {
        val root = view ?: return
        val listLayout = root.findViewById<LinearLayoutCompat>(R.id.view_comments_list) ?: return
        val titleTv = root.findViewById<TextView>(R.id.text_comments_title)
        val pager = root.findViewById<View>(R.id.view_comments_pager)
        val pageInfo = root.findViewById<TextView>(R.id.text_comment_page_info)
        updateCommentTabStyle()
        val oid = currentAid
        if (oid <= 0L) {
            listLayout.removeAllViews()
            listLayout.addView(makeCommentMessage("正在加载视频信息，请稍后重试..."))
            return
        }
        listLayout.removeAllViews()
        listLayout.addView(makeCommentMessage("正在加载评论..."))
        val urlStr = "https://api.bilibili.com/x/v2/reply?type=1&oid=$oid&sort=$commentSort&pn=$commentPage&ps=20"
        val cookieHeader = buildCookieHeader()
        Thread {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://www.bilibili.com")
                    if (cookieHeader.isNotEmpty()) setRequestProperty("Cookie", cookieHeader)
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val json = JSONObject(body)
                val code = json.optInt("code", 0)
                if (code != 0) {
                    val errMsg = json.optString("message", "评论加载受限 ($code)")
                    handler.post {
                        if (!isAdded || activeThreadRoot != null) return@post
                        listLayout.removeAllViews()
                        listLayout.addView(makeCommentMessage(errMsg))
                    }
                    return@Thread
                }
                val data = json.optJSONObject("data")
                val replies = data?.optJSONArray("replies")
                val upperTop = data?.optJSONObject("upper")?.optJSONObject("top")
                val totalCount = data?.optJSONObject("page")?.optInt("count", 0) ?: 0
                val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)

                val parsed = mutableListOf<CommentEntry>()
                if (commentPage == 1 && upperTop != null) {
                    parseReplyObj(upperTop, true)?.let { parsed.add(it) }
                }
                if (replies != null) {
                    for (i in 0 until replies.length()) {
                        val r = replies.optJSONObject(i) ?: continue
                        parseReplyObj(r, false)?.let { parsed.add(it) }
                    }
                }

                handler.post {
                    if (!isAdded || activeThreadRoot != null) return@post
                    titleTv?.text = "${totalCount}条回复"
                    renderCommentCards(parsed, isThreadMode = false, topAnchorId = R.id.button_comment_hot)
                    root.findViewById<ScrollView>(R.id.scroll_comments)?.scrollTo(0, 0)
                    pager?.visibility = View.VISIBLE
                    pageInfo?.text = "$commentPage / $totalPages"
                }
            } catch (e: Exception) {
                handler.post {
                    if (!isAdded) return@post
                    listLayout.removeAllViews()
                    listLayout.addView(makeCommentMessage("评论加载失败: ${e.message}"))
                }
            }
        }.start()
    }

    private fun buildCommentCard(entry: CommentEntry, dp: Float, isThreadMode: Boolean): Pair<View, List<View>> {
        val ctx = requireContext()
        val thumbViews = mutableListOf<View>()
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#99282C38"))
            cornerRadius = 14f * dp
            setStroke((1f * dp).toInt(), Color.parseColor("#22FFFFFF"))
        }
        val focusBg = GradientDrawable().apply {
            setColor(Color.parseColor("#CC34394A"))
            cornerRadius = 14f * dp
            setStroke((2f * dp).toInt(), Color.parseColor("#FFFB7299"))
        }

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (16f * dp).toInt()
            val padV = (14f * dp).toInt()
            setPadding(padH, padV, padH, padV)
            isFocusable = true
            isClickable = true
            isLongClickable = true
            background = normalBg
            layoutParams = LinearLayoutCompat.LayoutParams(
                LinearLayoutCompat.LayoutParams.MATCH_PARENT,
                LinearLayoutCompat.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, (8f * dp).toInt(), 0, (8f * dp).toInt()) }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
            }
            setOnClickListener {
                when {
                    !isThreadMode && entry.subReplyCount > 0 && entry.rpid > 0L -> {
                        threadPage = 1
                        loadCommentThread(entry)
                    }
                    entry.pictures.isNotEmpty() -> {
                        showFullImageDialog(entry.pictures, 0)
                    }
                }
            }
        }

        // Header row: Avatar + Name + LV badge + Top badge + Relative time
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatarSize = (32f * dp).toInt()
        val avatarIv = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize)
        }
        if (entry.avatar.isNotEmpty()) {
            Glide.with(this)
                .load(biliGlideUrl(entry.avatar))
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .into(avatarIv)
        } else {
            avatarIv.setImageResource(R.mipmap.default_avatar)
        }
        headerRow.addView(avatarIv)

        val nameTv = TextView(ctx).apply {
            text = entry.author
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding((10f * dp).toInt(), 0, (8f * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        }
        headerRow.addView(nameTv)

        if (entry.level > 0) {
            val lvTv = TextView(ctx).apply {
                text = "LV${entry.level}"
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#CCFB7299"))
                    cornerRadius = 4f * dp
                }
            }
            headerRow.addView(lvTv)
        }

        if (entry.isTop) {
            val topTv = TextView(ctx).apply {
                text = "置顶"
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#AAFF5252"))
                    cornerRadius = 4f * dp
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = (6f * dp).toInt() }
            }
            headerRow.addView(topTv)
        }

        val timeTv = TextView(ctx).apply {
            text = formatRelativeTime(entry.ctime)
            textSize = 11f
            setTextColor(Color.parseColor("#99FFFFFF"))
            setPadding((8f * dp).toInt(), 0, 0, 0)
        }
        headerRow.addView(timeTv)
        card.addView(headerRow)

        // Comment body
        val msgTv = TextView(ctx).apply {
            text = entry.message
            textSize = 15f
            setTextColor(Color.parseColor("#F2FFFFFF"))
            setLineSpacing(0f, 1.25f)
            setPadding(0, (10f * dp).toInt(), 0, (6f * dp).toInt())
        }
        card.addView(msgTv)

        // Comment images (if any) — focusable via RIGHT key from comment card, CENTER opens zoomable fullscreen viewer
        if (entry.pictures.isNotEmpty()) {
            val imgRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (4f * dp).toInt(), 0, (8f * dp).toInt())
            }
            val thumbW = (140f * dp).toInt()
            val thumbH = (86f * dp).toInt()
            val borderPad = (3f * dp).toInt()
            entry.pictures.forEachIndexed { picIdx, picUrl ->
                val imgNormalBg = GradientDrawable().apply {
                    setColor(Color.TRANSPARENT)
                    cornerRadius = 8f * dp
                    setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
                }
                val imgFocusBg = GradientDrawable().apply {
                    setColor(Color.parseColor("#33FB7299"))
                    cornerRadius = 8f * dp
                    setStroke((2.5f * dp).toInt(), Color.parseColor("#FFFB7299"))
                }
                val frame = FrameLayout(ctx).apply {
                    id = View.generateViewId()
                    isFocusable = true
                    isClickable = true
                    setPadding(borderPad, borderPad, borderPad, borderPad)
                    background = imgNormalBg
                    layoutParams = LinearLayout.LayoutParams(thumbW + borderPad * 2, thumbH + borderPad * 2).apply {
                        marginEnd = (8f * dp).toInt()
                    }
                    setOnFocusChangeListener { v, hasFocus ->
                        v.background = if (hasFocus) imgFocusBg else imgNormalBg
                        val s = if (hasFocus) 1.06f else 1.0f
                        v.animate().scaleX(s).scaleY(s).setDuration(100L).start()
                    }
                    setOnClickListener { showFullImageDialog(entry.pictures, picIdx) }
                }
                val iv = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                Glide.with(this)
                    .load(biliGlideUrl(picUrl))
                    .placeholder(R.drawable.video_placeholder_bg)
                    .centerCrop()
                    .into(iv)
                frame.addView(iv)
                imgRow.addView(frame)
                thumbViews.add(frame)
            }
            card.addView(imgRow)
        }

        // Sub-replies preview block
        if (entry.subReplies.isNotEmpty()) {
            val subBox = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                val sp = (10f * dp).toInt()
                setPadding(sp, sp, sp, sp)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#66000000"))
                    cornerRadius = 8f * dp
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4f * dp).toInt(); bottomMargin = (6f * dp).toInt() }
            }
            entry.subReplies.forEach { (sAuthor, sMsg) ->
                val stv = TextView(ctx).apply {
                    text = "$sAuthor: $sMsg"
                    textSize = 13f
                    setTextColor(Color.parseColor("#DDFFFFFF"))
                    maxLines = 2
                    setPadding(0, 0, 0, (4f * dp).toInt())
                }
                subBox.addView(stv)
            }
            if (entry.subReplyCount > 0) {
                val moreTv = TextView(ctx).apply {
                    text = "共${entry.subReplyCount}条回复 >"
                    textSize = 12f
                    setTextColor(Color.parseColor("#FFFB7299"))
                }
                subBox.addView(moreTv)
            }
            card.addView(subBox)
        }

        // Footer likes + hint (supports long-press DPAD_CENTER to like/unlike)
        val likeTv = TextView(ctx).apply {
            textSize = 12f
            setPadding(0, (4f * dp).toInt(), 0, 0)
        }
        fun refreshLikeFooter() {
            val likePrefix = if (entry.isLiked) "👍 ${entry.likes} (已赞)" else "👍 ${entry.likes}"
            val longHint = if (entry.isLiked) "长按取消赞" else "长按点赞"
            likeTv.text = when {
                !isThreadMode && entry.subReplyCount > 0 && entry.pictures.isNotEmpty() ->
                    "$likePrefix   ·   确定: 楼中楼  ·  右键: 选图  ·  $longHint"
                !isThreadMode && entry.subReplyCount > 0 ->
                    "$likePrefix   ·   确定: 楼中楼  ·  $longHint"
                entry.pictures.isNotEmpty() ->
                    "$likePrefix   ·   右键选图 / 确定大图  ·  $longHint"
                else -> "$likePrefix   ·   $longHint"
            }
            likeTv.setTextColor(
                if (entry.isLiked) Color.parseColor("#FFFB7299") else Color.parseColor("#AAFFFFFF")
            )
        }
        refreshLikeFooter()
        card.setOnLongClickListener {
            toggleCommentLike(entry) { refreshLikeFooter() }
            true
        }
        card.addView(likeTv)

        return card to thumbViews
    }

    private fun toggleCommentLike(entry: CommentEntry, onUpdated: () -> Unit) {
        if (entry.rpid <= 0L || currentAid <= 0L) return
        val cookies = networkManager.cookiePersistor.loadAll()
        val csrf = cookies.firstOrNull { it.name == "bili_jct" }?.value.orEmpty()
        if (csrf.isEmpty()) {
            Toast.makeText(requireContext(), "请先登录后再点赞", Toast.LENGTH_SHORT).show()
            return
        }
        val cookieHeader = cookies.joinToString("; ") { "${it.name}=${it.value}" }
        val targetAction = if (entry.isLiked) 0 else 1
        val formBody = "type=1&oid=$currentAid&rpid=${entry.rpid}&action=$targetAction&csrf=$csrf"
        Thread {
            try {
                val conn = (URL("https://api.bilibili.com/x/v2/reply/action").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://www.bilibili.com")
                    setRequestProperty("Cookie", cookieHeader)
                }
                conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val json = JSONObject(body)
                val code = json.optInt("code", -1)
                handler.post {
                    if (!isAdded) return@post
                    if (code == 0) {
                        entry.isLiked = (targetAction == 1)
                        entry.likes = (entry.likes + if (targetAction == 1) 1 else -1).coerceAtLeast(0)
                        onUpdated()
                        Toast.makeText(
                            requireContext(),
                            if (entry.isLiked) "已点赞" else "已取消点赞",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val msg = json.optString("message", "操作失败 ($code)")
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    if (!isAdded) return@post
                    Toast.makeText(requireContext(), "点赞失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun makeCommentMessage(text: String): TextView = TextView(requireContext()).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.parseColor("#CCFFFFFF"))
        setPadding(16, 24, 16, 24)
    }

    private fun ensureRelatedAdapter(): tv.bbll.revive.ui.adapter.VideoGridAdapter? {
        relatedAdapter?.let { return it }
        val relatedContainer = view?.findViewById<View>(R.id.view_related) ?: return null
        val rv = view?.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerViewRelated) ?: return null
        rv.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            requireContext(),
            androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL,
            false
        )
        rv.setHasFixedSize(true)
        rv.setItemViewCacheSize(10)
        val cardWidth = (resources.displayMetrics.widthPixels * 0.24f).toInt()
        val adapter = tv.bbll.revive.ui.adapter.VideoGridAdapter(itemWidthPx = cardWidth) { item ->
            relatedContainer.visibility = View.GONE
            (activity as? tv.bbll.revive.ui.MainActivity)?.let { act ->
                parentFragmentManager.popBackStack()
                act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            }
        }
        rv.adapter = adapter
        relatedAdapter = adapter
        return adapter
    }

    private fun preloadRelatedVideos() {
        if (isLive || relatedLoaded) return
        if (currentAid <= 0L && currentBvid.isEmpty()) return
        val adapter = ensureRelatedAdapter() ?: return
        networkManager.getRelatedVideo(
            currentAid.takeIf { it > 0L },
            currentBvid.takeIf { it.isNotEmpty() },
            object : NetResultCallback<BaseResponse<List<VideoModel>>> {
                override fun onResponse(response: BaseResponse<List<VideoModel>>?) {
                    if (!isAdded) return
                    val cards = response?.data.orEmpty()
                        .filter { !it.title.isNullOrBlank() }
                        .map { v ->
                            tv.bbll.revive.ui.adapter.MediaCardItem(
                                title = v.title.orEmpty(),
                                coverUrl = if (!v.pic.isNullOrEmpty()) v.pic else v.cover.orEmpty(),
                                upName = v.owner?.name.orEmpty(),
                                pubTimeText = tv.bbll.revive.ui.adapter.VideoGridAdapter.formatRelativeTime(if (v.pubdate > 0L) v.pubdate else v.pub_time),
                                playCountText = tv.bbll.revive.ui.adapter.VideoGridAdapter.formatCount(v.stat?.view ?: 0L),
                                danmakuText = tv.bbll.revive.ui.adapter.VideoGridAdapter.formatCount(v.stat?.danmaku ?: 0L),
                                durationText = tv.bbll.revive.ui.adapter.VideoGridAdapter.formatDuration(v.duration),
                                bvid = v.bvid.orEmpty(),
                                aid = v.aid,
                                cid = v.cid
                            )
                        }
                    if (cards.isNotEmpty()) {
                        relatedLoaded = true
                        adapter.submitList(cards, false)
                        // Pre-warm first 5 thumbnails into Glide cache respecting imageQualityLevel
                        cards.take(5).forEach { c ->
                            val thumb = ImageUrlUtils.videoThumb(requireContext(), c.coverUrl)
                            if (thumb.url.isNotEmpty()) {
                                Glide.with(this@VideoPlayerFragment).load(thumb.url).override(thumb.width, thumb.height).preload()
                            }
                        }
                        val relatedContainer = view?.findViewById<View>(R.id.view_related)
                        if (relatedContainer?.visibility == View.VISIBLE) {
                            val rv = view?.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerViewRelated)
                            rv?.post { rv.getChildAt(0)?.requestFocus() }
                        }
                    }
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    private fun toggleRelatedVideos() {
        val relatedContainer = view?.findViewById<View>(R.id.view_related) ?: return
        if (relatedContainer.visibility == View.VISIBLE) {
            relatedContainer.visibility = View.GONE
            return
        }
        ensureRelatedAdapter()
        relatedContainer.alpha = 0f
        relatedContainer.translationY = 24f
        relatedContainer.visibility = View.VISIBLE
        relatedContainer.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(140L)
            .withLayer()
            .start()
        val rv = view?.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerViewRelated)
        if (relatedLoaded) {
            rv?.post {
                rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    ?: rv.getChildAt(0)?.requestFocus()
            }
        } else {
            preloadRelatedVideos()
        }
    }

    private fun openLiveQualitySettings() {
        val qualities = listOf(10000 to "原画", 400 to "蓝光", 250 to "超清", 150 to "高清")
        val curIdx = qualities.indexOfFirst { it.first == liveQuality }.coerceAtLeast(0)
        val opts = qualities.map { (qn, label) ->
            MyPlayerSettingView.Option(
                title = label,
                isChecked = (qn == liveQuality)
            ) {
                liveQuality = qn
                playerView.settingView.hide()
                if (liveRoomId > 0L) {
                    loadLiveStream(liveRoomId)
                }
            }
        }
        playerView.settingView.showRootMenu("画质", opts, curIdx)
    }

    private fun buildMainPlayerSettings(): List<MyPlayerSettingView.Option> {
        val ctx = requireContext()
        val subtitleOn = PrefUtil.getBoolean(ctx, "defaultSubtitle", false)
        val codec = PrefUtil.getString(ctx, "videoCodec", "HEVC")
        val audio = PrefUtil.getString(ctx, "defaultAudioQuality", "192Kbps")
        val skipIntro = PrefUtil.getBoolean(ctx, "skipIntroOutro", true)
        return listOf(
            MyPlayerSettingView.Option(
                title = "画质",
                value = qualityLabel(selectedQuality),
                iconRes = R.drawable.icon_video_play_count,
                hasSubmenu = true
            ) { showQualitySubMenu() },
            MyPlayerSettingView.Option(
                title = "播放速度",
                value = "${selectedSpeed}x",
                iconRes = R.drawable.exo_styled_controls_speed,
                hasSubmenu = true
            ) { showSpeedSubMenu() },
            MyPlayerSettingView.Option(
                title = "字幕",
                value = if (subtitleOn) "开" else "关",
                iconRes = R.drawable.icon_subtitles,
                hasSubmenu = true
            ) { showSubtitleSubMenu() },
            MyPlayerSettingView.Option(
                title = "视频编码",
                value = codec,
                iconRes = R.drawable.icon_setting,
                hasSubmenu = true
            ) { showCodecSubMenu() },
            MyPlayerSettingView.Option(
                title = "音轨",
                value = audio,
                iconRes = R.drawable.exo_styled_controls_audiotrack,
                hasSubmenu = true
            ) { showAudioSubMenu() },
            MyPlayerSettingView.Option(
                title = "画面缩放",
                value = selectedScreenRatio,
                iconRes = R.drawable.icon_screen_ratio,
                hasSubmenu = true
            ) { showScreenRatioSubMenu() },
            MyPlayerSettingView.Option(
                title = "弹幕设置",
                value = "",
                iconRes = R.drawable.icon_dm_enable,
                hasSubmenu = true
            ) { showDanmakuSubMenu(push = true) },
            MyPlayerSettingView.Option(
                title = "自动跳过片头片尾",
                value = if (skipIntro) "已开启" else "已关闭",
                iconRes = R.drawable.icon_fast_forward,
                hasSubmenu = true
            ) { showSkipIntroSubMenu() }
        )
    }

    private fun openPlayerSettings(focusIndex: Int = 0) {
        playerView.settingView.showRootMenu("设置", buildMainPlayerSettings(), focusIndex)
    }

    private fun showQualitySubMenu() {
        val qualities = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
        val curIdx = qualities.indexOf(selectedQuality).coerceAtLeast(0)
        val items = qualities.map { qn ->
            MyPlayerSettingView.Option(
                title = qualityLabel(qn),
                isChecked = (qn == selectedQuality)
            ) {
                selectedQuality = qn
                appPrefs.defaultQuality = qn
                playerView.settingView.hide()
                reloadCurrentStreamPreservingPosition()
            }
        }
        playerView.settingView.pushSubMenu("画质", items, curIdx)
    }

    private fun showSpeedSubMenu() {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - selectedSpeed) < 0.05f }.coerceAtLeast(0)
        val items = speeds.map { sp ->
            MyPlayerSettingView.Option(
                title = "${sp}x",
                isChecked = kotlin.math.abs(sp - selectedSpeed) < 0.05f
            ) {
                selectedSpeed = sp
                exoPlayer?.setPlaybackParameters(PlaybackParameters(selectedSpeed))
                openPlayerSettings(focusIndex = 1)
            }
        }
        playerView.settingView.pushSubMenu("播放速度", items, curIdx)
    }

    private fun showSubtitleSubMenu() {
        val cur = appPrefs.defaultSubtitle
        val items = listOf(
            MyPlayerSettingView.Option(title = "关", isChecked = !cur) {
                appPrefs.defaultSubtitle = false
                subtitleController?.configure(false, appPrefs.subtitleFontSize)
                openPlayerSettings(focusIndex = 2)
            },
            MyPlayerSettingView.Option(title = "开", isChecked = cur) {
                appPrefs.defaultSubtitle = true
                subtitleController?.configure(true, appPrefs.subtitleFontSize)
                subtitleController?.load(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                openPlayerSettings(focusIndex = 2)
            }
        )
        playerView.settingView.pushSubMenu("字幕", items, if (cur) 1 else 0)
    }

    private fun showCodecSubMenu() {
        val codecs = listOf("HEVC", "AVC", "AV1")
        val cur = appPrefs.videoCodec
        val curIdx = codecs.indexOf(cur).coerceAtLeast(0)
        val items = codecs.map { c ->
            MyPlayerSettingView.Option(title = c, isChecked = (c == cur)) {
                appPrefs.videoCodec = c
                playerView.settingView.hide()
                reloadCurrentStreamPreservingPosition()
            }
        }
        playerView.settingView.pushSubMenu("视频编码", items, curIdx)
    }

    private fun showAudioSubMenu() {
        val audios = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
        val cur = appPrefs.defaultAudioQuality
        val curIdx = audios.indexOf(cur).coerceAtLeast(0)
        val items = audios.map { a ->
            MyPlayerSettingView.Option(title = a, isChecked = (a == cur)) {
                appPrefs.defaultAudioQuality = a
                playerView.settingView.hide()
                reloadCurrentStreamPreservingPosition()
            }
        }
        playerView.settingView.pushSubMenu("音轨", items, curIdx)
    }

    private fun showScreenRatioSubMenu() {
        val ratios = listOf("自适应", "填充", "拉伸", "16:9", "4:3")
        val curIdx = ratios.indexOf(selectedScreenRatio).coerceAtLeast(0)
        val items = ratios.map { r ->
            MyPlayerSettingView.Option(title = r, isChecked = (r == selectedScreenRatio)) {
                selectedScreenRatio = r
                when (r) {
                    "自适应" -> playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    "填充" -> playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    "拉伸" -> playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                    "16:9" -> {
                        playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        playerView.contentFrame.setAspectRatio(16f / 9f)
                    }
                    "4:3" -> {
                        playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        playerView.contentFrame.setAspectRatio(4f / 3f)
                    }
                }
                openPlayerSettings(focusIndex = 5)
            }
        }
        playerView.settingView.pushSubMenu("画面缩放", items, curIdx)
    }

    private fun showDanmakuSubMenu(push: Boolean, focusIndex: Int = 0) {
        val ctx = requireContext()
        val alpha = PrefUtil.getFloat(ctx, "dmAlpha", 1.0f)
        val fontSize = PrefUtil.getInt(ctx, "dmFontSize", 43)
        val area = PrefUtil.getString(ctx, "dmScreenArea", "1/4")
        val speed = PrefUtil.getInt(ctx, "dmSpeed", 4)
        val allowTop = PrefUtil.getBoolean(ctx, "dmAllowTop", false)
        val allowBottom = PrefUtil.getBoolean(ctx, "dmAllowBottom", false)
        val items = listOf(
            MyPlayerSettingView.Option("弹幕开关", if (dmEnabled) "开" else "关", hasSubmenu = true) {
                dmEnabled = !dmEnabled
                PrefUtil.putBoolean(ctx, "dmSwitch", dmEnabled)
                playerView.controller.buttonDmSwitch.setImageResource(
                    if (dmEnabled) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable
                )
                danmakuPlayer?.updateConfig(buildDanmakuConfig())
                if (dmEnabled && exoPlayer?.isPlaying == true) {
                    danmakuPlayer?.start()
                    danmakuPlayer?.seekTo(exoPlayer?.currentPosition ?: 0L)
                } else {
                    danmakuPlayer?.pause()
                }
                showDanmakuSubMenu(push = false, focusIndex = 0)
            },
            MyPlayerSettingView.Option("弹幕透明度", String.format(Locale.US, "%.2f", alpha), hasSubmenu = true) {
                val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                val curIdx = opts.indexOfFirst { kotlin.math.abs(it - alpha) < 0.05f }.coerceAtLeast(0)
                playerView.settingView.pushSubMenu("弹幕透明度", opts.map { v ->
                    MyPlayerSettingView.Option(String.format(Locale.US, "%.2f", v), isChecked = kotlin.math.abs(v - alpha) < 0.05f) {
                        PrefUtil.putFloat(ctx, "dmAlpha", v)
                        danmakuPlayer?.updateConfig(buildDanmakuConfig())
                        playerView.settingView.popOrHide()
                        showDanmakuSubMenu(push = false, focusIndex = 1)
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕字体大小", fontSize.toString(), hasSubmenu = true) {
                val opts = (30..55).toList()
                val curIdx = opts.indexOf(fontSize.coerceIn(30, 55)).coerceAtLeast(0)
                playerView.settingView.pushSubMenu("弹幕字体大小", opts.map { sz ->
                    MyPlayerSettingView.Option(sz.toString(), isChecked = (sz == fontSize)) {
                        PrefUtil.putInt(ctx, "dmFontSize", sz)
                        PrefUtil.putFloat(ctx, "dmTextScale", SettingsFragment.dmFontSizeToScale(sz))
                        danmakuPlayer?.updateConfig(buildDanmakuConfig())
                        playerView.settingView.popOrHide()
                        showDanmakuSubMenu(push = false, focusIndex = 2)
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕占屏比", area, hasSubmenu = true) {
                val opts = listOf("1/4", "1/2", "3/4", "全屏")
                val curIdx = opts.indexOf(area).coerceAtLeast(0)
                playerView.settingView.pushSubMenu("弹幕占屏比", opts.map { a ->
                    MyPlayerSettingView.Option(a, isChecked = (a == area)) {
                        PrefUtil.putString(ctx, "dmScreenArea", a)
                        danmakuPlayer?.updateConfig(buildDanmakuConfig())
                        playerView.settingView.popOrHide()
                        showDanmakuSubMenu(push = false, focusIndex = 3)
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕速度", speed.toString(), hasSubmenu = true) {
                val opts = listOf(1, 2, 3, 4, 5)
                val curIdx = opts.indexOf(speed).coerceAtLeast(0)
                playerView.settingView.pushSubMenu("弹幕速度", opts.map { sp ->
                    MyPlayerSettingView.Option(sp.toString(), isChecked = (sp == speed)) {
                        PrefUtil.putInt(ctx, "dmSpeed", sp)
                        danmakuPlayer?.updateConfig(buildDanmakuConfig(speedChanged = true))
                        playerView.settingView.popOrHide()
                        showDanmakuSubMenu(push = false, focusIndex = 4)
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("允许顶部悬停弹幕", if (allowTop) "开" else "关", hasSubmenu = true) {
                appPrefs.dmAllowTop = !allowTop
                applyFilteredDanmakuToPlayer()
                showDanmakuSubMenu(push = false, focusIndex = 5)
            },
            MyPlayerSettingView.Option("允许底部悬停弹幕", if (allowBottom) "开" else "关", hasSubmenu = true) {
                appPrefs.dmAllowBottom = !allowBottom
                applyFilteredDanmakuToPlayer()
                showDanmakuSubMenu(push = false, focusIndex = 6)
            }
        )
        if (push) {
            playerView.settingView.pushSubMenu("弹幕设置", items, focusIndex)
        } else {
            playerView.settingView.replaceCurrentMenu("弹幕设置", items, focusIndex)
        }
    }

    private fun showSkipIntroSubMenu() {
        val cur = PrefUtil.getBoolean(requireContext(), "skipIntroOutro", true)
        val items = listOf(
            MyPlayerSettingView.Option("已开启", isChecked = cur) {
                PrefUtil.putBoolean(requireContext(), "skipIntroOutro", true)
                openPlayerSettings(focusIndex = 7)
            },
            MyPlayerSettingView.Option("已关闭", isChecked = !cur) {
                PrefUtil.putBoolean(requireContext(), "skipIntroOutro", false)
                openPlayerSettings(focusIndex = 7)
            }
        )
        playerView.settingView.pushSubMenu("自动跳过片头片尾", items, if (cur) 0 else 1)
    }

    private fun qualityLabel(qn: Int): String = when (qn) {
        127 -> "8K"
        126 -> "杜比视界"
        125 -> "HDR"
        120 -> "4K"
        116 -> "1080P60"
        112 -> "1080P+"
        80 -> "1080P"
        64 -> "720P"
        32 -> "480P"
        else -> "${qn}P"
    }

    private fun loadVideoDetail(autoPlayIfMissingCid: Boolean) {
        networkManager.getVideoDetail(
            currentAid.takeIf { it > 0L },
            currentBvid.takeIf { it.isNotEmpty() },
            object : NetResultCallback<BaseResponse<VideoDetailModel>> {
                override fun onResponse(response: BaseResponse<VideoDetailModel>?) {
                    if (!isAdded) return
                    val detail = response?.data ?: return
                    currentVideoDetail = detail
                    val viewInfo = detail.view
                    if (viewInfo != null) {
                        if (currentTitle.isEmpty()) currentTitle = viewInfo.title
                        if (currentAid == 0L) currentAid = viewInfo.aid
                        if (currentBvid.isEmpty()) currentBvid = viewInfo.bvid
                        if (currentCid == 0L) currentCid = viewInfo.cid
                        viewInfo.owner?.let { owner ->
                            if (currentUpName.isEmpty()) currentUpName = owner.name.orEmpty()
                            if (!owner.mid.isNullOrEmpty()) currentUpMid = owner.mid
                            if (!owner.face.isNullOrEmpty()) currentUpFace = owner.face
                        }
                        currentViewCount = viewInfo.stat?.view ?: 0L
                        currentPubDate = viewInfo.pubdate
                        playerView.controller.textTitle.text = currentTitle
                        updatePlayerSubtitle()
                        if (currentCid > 0L) {
                            fetchWatchingNumber()
                        }
                    }
                    if (autoPlayIfMissingCid) {
                        if (currentCid > 0L) {
                            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                        } else {
                            playerView.showError("无法获取视频 CID")
                        }
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    if (autoPlayIfMissingCid) {
                        playerView.showError("获取视频详情失败: ${th?.message}")
                    }
                }
            }
        )
    }

    private fun fetchWatchingNumber() {
        if (currentCid <= 0L) return
        networkManager.getWatchingNumber(
            currentAid.takeIf { it > 0L },
            currentBvid.takeIf { it.isNotEmpty() },
            currentCid,
            object : NetResultCallback<BaseResponse<WatchingTotalNumberModel>> {
                override fun onResponse(response: BaseResponse<WatchingTotalNumberModel>?) {
                    if (!isAdded) return
                    val total = response?.data?.total.orEmpty()
                    if (total.isNotEmpty()) {
                        currentWatchingTotal = total
                        updatePlayerSubtitle()
                    }
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    private fun updatePlayerSubtitle() {
        val parts = mutableListOf<String>()
        if (currentUpName.isNotEmpty()) parts.add(currentUpName)
        if (currentViewCount > 0L) parts.add("${VideoGridAdapter.formatCount(currentViewCount)}次观看")
        if (currentPubDate > 0L) {
            val fmt = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(currentPubDate * 1000L))
            parts.add("发布于: $fmt")
        }
        if (currentWatchingTotal.isNotEmpty()) parts.add("${currentWatchingTotal}人正在看")
        playerView.controller.textSubTitle.text = parts.joinToString(" · ")
    }

    private fun loadVideoPlayUrl(aid: Long?, bvid: String?, cid: Long) {
        if (currentEpId > 0L) {
            loadPgcPlayUrl(currentEpId, currentSeasonId.takeIf { it > 0L }, cid.takeIf { it > 0L }, aid)
            return
        }
        val vq = VideoQuality.entries.firstOrNull { it.code == selectedQuality } ?: VideoQuality.Q1080P
        val fnval = FnvalGenerator.INSTANCE.getFnval(vq)
        networkManager.getVideoPlayInfo(
            aid,
            bvid,
            cid,
            selectedQuality,
            fnval,
            1,
            object : NetResultCallback<BaseResponse<PlayInfoModel>> {
                override fun onResponse(response: BaseResponse<PlayInfoModel>?) {
                    if (!isAdded) return
                    val info = response?.data
                    if (info == null) {
                        playerView.showError("获取播放地址失败: ${response?.message ?: "空响应"}")
                        return
                    }
                    currentPlayInfo = info
                    playDashOrDurl(info)
                    loadDanmaku(cid)
                    subtitleController?.load(aid, bvid, cid)
                    highEnergyBarController?.load(cid, appPrefs.showHighEnergyProgress)
                    skipClipController?.bindVideo(cid, info.getClip_info_list())
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    playerView.showError("获取播放地址失败: ${th?.message}")
                }
            }
        )
    }

    private fun loadPgcPlayUrl(epId: Long, seasonId: Long?, cid: Long?, aid: Long?) {
        val vq = VideoQuality.entries.firstOrNull { it.code == selectedQuality } ?: VideoQuality.Q1080P
        val fnval = FnvalGenerator.INSTANCE.getFnval(vq)
        networkManager.getVideoPlayPgcInfo(
            aid,
            currentBvid.takeIf { it.isNotEmpty() },
            epId,
            cid,
            selectedQuality,
            fnval,
            1,
            object : NetResultCallback<tv.bbll.revive.network.response.Base2Response<PlayInfoModel>> {
                override fun onResponse(response: tv.bbll.revive.network.response.Base2Response<PlayInfoModel>?) {
                    if (!isAdded) return
                    val info = response?.result
                    if (info == null) {
                        playerView.showError("获取番剧播放地址失败: ${response?.message ?: "空响应"}")
                        return
                    }
                    currentPlayInfo = info
                    playDashOrDurl(info)
                    if (cid != null && cid > 0L) {
                        loadDanmaku(cid)
                        subtitleController?.load(aid, currentBvid.takeIf { it.isNotEmpty() }, cid)
                        highEnergyBarController?.load(cid, appPrefs.showHighEnergyProgress)
                        skipClipController?.bindVideo(cid, info.getClip_info_list())
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    playerView.showError("获取番剧播放地址失败: ${th?.message}")
                }
            }
        )
        // Fetch episode metadata in background to fill title / cid if missing
        networkManager.getVideoEpisodes(
            seasonId,
            epId,
            object : NetResultCallback<tv.bbll.revive.network.response.Base2Response<tv.bbll.revive.model.series.EpisodesDetailModel>> {
                override fun onResponse(response: tv.bbll.revive.network.response.Base2Response<tv.bbll.revive.model.series.EpisodesDetailModel>?) {
                    if (!isAdded) return
                    val detail = response?.result ?: return
                    currentPgcDetail = detail
                    val ep = detail.episodes?.firstOrNull { it.id == epId } ?: return
                    if (currentAid == 0L) currentAid = ep.aid
                    if (currentBvid.isEmpty()) currentBvid = ep.bvid.orEmpty()
                    val hadCid = currentCid > 0L
                    if (currentCid == 0L) currentCid = ep.cid
                    if (currentTitle.isEmpty()) {
                        val seasonTitle = detail.season_title.orEmpty()
                        val epTitle = ep.long_title.orEmpty().ifEmpty { ep.title.orEmpty() }
                        currentTitle = listOf(seasonTitle, epTitle).filter { it.isNotEmpty() }.joinToString(" - ")
                        playerView.controller.textTitle.text = currentTitle
                    }
                    if (!hadCid && currentCid > 0L) {
                        loadDanmaku(currentCid)
                        highEnergyBarController?.load(
                            currentCid,
                            PrefUtil.getBoolean(requireContext(), "showHighEnergyProgress", true)
                        )
                        skipClipController?.bindVideo(currentCid, currentPlayInfo?.getClip_info_list())
                    }
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    fun castPause() {
        exoPlayer?.pause()
        refreshCastStateSnapshot()
    }

    fun castResume() {
        exoPlayer?.play()
        refreshCastStateSnapshot()
    }

    fun castSeekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        val clamped = if (player.duration > 0L) positionMs.coerceIn(0L, player.duration) else positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        danmakuPlayer?.seekTo(clamped)
        refreshCastStateSnapshot()
    }

    fun castSetSpeed(speed: Float) {
        selectedSpeed = speed
        exoPlayer?.setPlaybackParameters(PlaybackParameters(speed))
        currentDmConfig = buildDanmakuConfig(speedChanged = true)
        currentDmConfig?.let { danmakuPlayer?.updateConfig(it) }
        refreshCastStateSnapshot()
    }

    fun castSetDanmaku(enabled: Boolean) {
        dmEnabled = enabled
        if (enabled) {
            if (exoPlayer?.isPlaying == true) {
                danmakuPlayer?.start()
                if (!isLive) {
                    danmakuPlayer?.seekTo(exoPlayer?.currentPosition ?: 0L)
                }
            }
        } else {
            danmakuPlayer?.pause()
        }
        refreshCastStateSnapshot()
    }

    fun castSetQuality(qn: Int) {
        if (qn <= 0 || qn == selectedQuality) return
        selectedQuality = qn
        if (isLive && liveRoomId > 0L) {
            liveQuality = qn
            loadLiveStream(liveRoomId)
        } else if (currentEpId > 0L) {
            pendingResumeMs = exoPlayer?.currentPosition ?: 0L
            loadPgcPlayUrl(currentEpId, currentSeasonId.takeIf { it > 0L }, currentCid.takeIf { it > 0L }, currentAid.takeIf { it > 0L })
        } else if (currentCid > 0L) {
            pendingResumeMs = exoPlayer?.currentPosition ?: 0L
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
        }
    }

    private fun refreshCastStateSnapshot() {
        val p = exoPlayer
        val status = when {
            p == null -> CastPlaybackState.STATUS_STOPPED
            p.playbackState == Player.STATE_ENDED -> CastPlaybackState.STATUS_ENDED
            p.playbackState == Player.STATE_BUFFERING -> CastPlaybackState.STATUS_LOADING
            p.isPlaying -> CastPlaybackState.STATUS_PLAYING
            p.playbackState == Player.STATE_READY -> CastPlaybackState.STATUS_PAUSED
            else -> CastPlaybackState.STATUS_LOADING
        }
        cachedCastState = CastPlaybackState(
            status = status,
            positionMs = p?.currentPosition?.coerceAtLeast(0L) ?: 0L,
            durationMs = p?.duration?.coerceAtLeast(0L) ?: 0L,
            speed = selectedSpeed,
            danmakuEnabled = dmEnabled,
            aid = currentAid,
            bvid = currentBvid,
            cid = currentCid,
            epId = currentEpId,
            title = currentTitle
        )
    }

    fun getCastPlaybackState(): CastPlaybackState = cachedCastState

    private fun playDashOrDurl(info: PlayInfoModel) {
        val player = exoPlayer ?: return
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(networkManager.currentUA)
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
                appPrefs.videoCodec
            ) ?: dash.video.first()
            val videoUrl = videoStream.playableURLs().firstOrNull() ?: videoStream.base_url
            val audioStream = StreamSelector.selectAudioStream(dash, appPrefs.defaultAudioQuality)
            val videoSource = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(videoUrl)))

            if (audioStream != null) {
                val audioUrl = audioStream.playableURLs().firstOrNull() ?: audioStream.base_url
                val audioSource = ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(audioUrl)))
                player.setMediaSource(MergingMediaSource(videoSource, audioSource))
            } else {
                player.setMediaSource(videoSource)
            }
            debugText.text = "DASH ${videoStream.width}x${videoStream.height} ${videoStream.codecs} / audio=${audioStream?.id ?: 0}"
        } else if (!info.durl.isNullOrEmpty()) {
            val url = info.durl.first().url
            val source = ProgressiveMediaSource.Factory(httpFactory)
                .createMediaSource(MediaItem.fromUri(Uri.parse(url)))
            player.setMediaSource(source)
            debugText.text = "DURL qn=${info.quality}"
        } else {
            playerView.showError("未找到可用的视频流")
            return
        }

        playerView.hideError()
        player.setPlaybackParameters(PlaybackParameters(selectedSpeed))
        val resumeMs = pendingResumeMs
        if (resumeMs > 0L) {
            pendingResumeMs = 0L
            player.seekTo(resumeMs)
            danmakuPlayer?.seekTo(resumeMs)
            Toast.makeText(
                requireContext(),
                "已从上次观看位置 ${VideoGridAdapter.formatDuration(resumeMs / 1000L)} 继续播放",
                Toast.LENGTH_SHORT
            ).show()
        }
        player.prepare()
        player.playWhenReady = true
    }

    private fun reloadCurrentStreamPreservingPosition() {
        if (isLive) return
        val pos = exoPlayer?.currentPosition ?: 0L
        if (pos > 0L) pendingResumeMs = pos
        if (currentEpId > 0L) {
            loadPgcPlayUrl(currentEpId, currentSeasonId.takeIf { it > 0L }, currentCid.takeIf { it > 0L }, currentAid.takeIf { it > 0L })
        } else if (currentCid > 0L) {
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
        }
    }

    private fun playAdjacentEpisode(delta: Int, silentIfNone: Boolean): Boolean {
        if (isLive) return false
        val pgcEps = currentPgcDetail?.episodes.orEmpty()
        if (currentEpId > 0L && pgcEps.size > 1) {
            val idx = pgcEps.indexOfFirst { it.id == currentEpId }
            val next = pgcEps.getOrNull(idx + delta)
            if (next != null) {
                currentEpId = next.id
                currentAid = next.aid
                currentBvid = next.bvid.orEmpty()
                currentCid = next.cid
                val seasonTitle = currentPgcDetail?.season_title.orEmpty()
                val epTitle = next.long_title.orEmpty().ifEmpty { next.title.orEmpty() }
                currentTitle = listOf(seasonTitle, epTitle).filter { it.isNotEmpty() }.joinToString(" - ")
                playerView.controller.textTitle.text = currentTitle
                loadPgcPlayUrl(currentEpId, currentSeasonId.takeIf { it > 0L }, currentCid.takeIf { it > 0L }, currentAid.takeIf { it > 0L })
                return true
            }
        }
        val pages = currentVideoDetail?.view?.pages.orEmpty()
        if (pages.size > 1) {
            val idx = pages.indexOfFirst { it.cid == currentCid }
            val next = pages.getOrNull(idx + delta)
            if (next != null) {
                currentCid = next.cid
                currentTitle = "P${idx + delta + 1}  ${next.part.orEmpty()}"
                playerView.controller.textTitle.text = currentTitle
                loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                return true
            }
        }
        val ugcEps = currentVideoDetail?.view?.ugc_season?.sections.orEmpty().flatMap { it.episodes.orEmpty() }
        if (ugcEps.size > 1) {
            val idx = ugcEps.indexOfFirst { it.cid == currentCid || (it.aid > 0L && it.aid == currentAid) }
            val next = ugcEps.getOrNull(idx + delta)
            if (next != null) {
                currentAid = next.aid
                currentBvid = next.bvid.orEmpty()
                currentCid = next.cid
                currentTitle = next.title.orEmpty()
                playerView.controller.textTitle.text = currentTitle
                loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                loadVideoDetail(autoPlayIfMissingCid = false)
                return true
            }
        }
        if (!silentIfNone) {
            Toast.makeText(requireContext(), if (delta > 0) "已是最后一集" else "已是第一集", Toast.LENGTH_SHORT).show()
        }
        return false
    }

    private fun loadDanmaku(cid: Long) {
        danmakuLoadJob?.cancel()
        rawSegDanmakus = emptyList()
        rawXmlDanmakus = emptyList()
        danmakuLoadJob = viewLifecycleOwner.lifecycleScope.launch {
            val segs = extApi.fetchSegDanmaku(cid, currentAid, 1)
            if (!isAdded) return@launch
            if (segs.isNotEmpty()) {
                rawSegDanmakus = segs
                applyFilteredDanmakuToPlayer()
                val durMs = ((currentVideoDetail?.view?.duration ?: 0L) * 1000L)
                    .coerceAtLeast(exoPlayer?.duration ?: 0L)
                val segCount = ((durMs / 360_000L).toInt() + 1).coerceIn(1, 12)
                if (segCount > 1) {
                    val all = segs.toMutableList()
                    for (idx in 2..segCount) {
                        val more = extApi.fetchSegDanmaku(cid, currentAid, idx)
                        if (more.isEmpty()) break
                        all.addAll(more)
                    }
                    if (isAdded) {
                        rawSegDanmakus = all
                        applyFilteredDanmakuToPlayer()
                    }
                }
            } else {
                networkManager.getDm(cid, object : NetResultCallback<List<DanmakuItemData>> {
                    override fun onResponse(list: List<DanmakuItemData>?) {
                        if (!isAdded || list.isNullOrEmpty()) return
                        rawXmlDanmakus = list
                        applyFilteredDanmakuToPlayer()
                    }

                    override fun onFailure(th: Throwable?) {}
                })
            }
        }
    }

    private fun applyFilteredDanmakuToPlayer() {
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
        if (dmEnabled && exoPlayer?.isPlaying == true) {
            danmakuPlayer?.start()
            danmakuPlayer?.seekTo(exoPlayer?.currentPosition ?: 0L)
        }
    }

    private fun loadLiveStream(roomId: Long) {
        networkManager.getLiveUrl(roomId, liveQuality, object : NetResultCallback<BaseResponse<LivePlayUrlDataModel>> {
            override fun onResponse(response: BaseResponse<LivePlayUrlDataModel>?) {
                if (!isAdded) return
                val durl = response?.data?.durl?.firstOrNull()?.url
                if (durl.isNullOrEmpty()) {
                    playerView.showError("无法获取直播流地址")
                    return
                }
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(networkManager.currentUA)
                    .setDefaultRequestProperties(mapOf("Referer" to "https://live.bilibili.com"))
                val source = ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(durl)))
                exoPlayer?.setMediaSource(source)
                exoPlayer?.prepare()
                exoPlayer?.playWhenReady = true
                danmakuPlayer?.updateData(emptyList())
                if (dmEnabled) {
                    danmakuPlayer?.start()
                }
                connectLiveDanmaku(roomId)
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded) return
                playerView.showError("获取直播流失败: ${th?.message}")
            }
        })
    }

    private fun buildCookieHeader(): String = runCatching {
        networkManager.cookiePersistor.loadAll().joinToString("; ") { "${it.name}=${it.value}" }
    }.getOrDefault("")

    private fun injectLiveDanmaku(content: String, color: Int = 0xFFFFFF, delayOffsetMs: Long = 50L) {
        if (!isAdded || !dmEnabled || content.isEmpty()) return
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

    private fun connectLiveDanmaku(roomId: Long) {
        liveWebSocket?.release()
        liveWebSocket = null
        liveFallbackPollRunnable?.let { handler.removeCallbacks(it) }
        liveFallbackPollRunnable = null
        wsReceivedDmCount = 0
        seenLiveDmKeys.clear()

        // Fetch initial & fallback live history danmaku so comments appear immediately
        pollLiveHistoryDanmaku(roomId, isInitial = true)
        val pollTask = object : Runnable {
            override fun run() {
                if (!isAdded || !isLive || wsReceivedDmCount > 0) return
                pollLiveHistoryDanmaku(roomId, isInitial = false)
                handler.postDelayed(this, 4500L)
            }
        }
        liveFallbackPollRunnable = pollTask
        handler.postDelayed(pollTask, 4500L)

        // Ensure we have buvid3 before requesting getDanmuInfo & opening WebSocket
        viewLifecycleOwner.lifecycleScope.launch {
            val buvid = extApi.ensureBuvidCookies()
            if (!isAdded) return@launch
            requestDanmuInfoAndConnect(roomId, buvid)
        }
    }

    private fun pollLiveHistoryDanmaku(roomId: Long, isInitial: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            val history = extApi.fetchLiveHistoryDanmaku(roomId)
            if (!isAdded || !dmEnabled || history.isEmpty()) return@launch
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
                if (!isAdded) return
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
                if (!isAdded) return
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

    private fun reportProgress(seconds: Long) {
        if (!appState.isLogin || currentAid <= 0L || currentCid <= 0L) return
        val vm = VideoModel().apply {
            aid = currentAid
            bvid = currentBvid
            cid = currentCid
            title = currentTitle
        }
        val durSec = (exoPlayer?.duration ?: 0L) / 1000L
        networkManager.playHeartbeat(vm, currentCid, seconds, 0, durSec, 0, object : NetResultCallback<BaseResponse<String>> {
            override fun onResponse(response: BaseResponse<String>?) {}
            override fun onFailure(th: Throwable?) {}
        })
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (playerView.settingView.visibility == View.VISIBLE) {
            return playerView.settingView.dispatchKeyEvent(event)
        }
        val ctrl = playerView.controller
        val related = view?.findViewById<View>(R.id.view_related)
        val comments = view?.findViewById<View>(R.id.view_comments_panel)

        // When related videos overlay is visible: LEFT/RIGHT/CENTER navigate & play cards; UP/DOWN/BACK return to controls
        if (related?.visibility == View.VISIBLE) {
            return when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BACK -> {
                    related.visibility = View.GONE
                    ctrl.show()
                    true
                }
                else -> false
            }
        }

        // When comments panel is visible: BACK exits thread first, then closes panel
        if (comments?.visibility == View.VISIBLE) {
            return if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (activeThreadRoot != null) {
                    exitCommentThread()
                } else {
                    comments.visibility = View.GONE
                    ctrl.show()
                }
                true
            } else {
                false
            }
        }

        if (ctrl.isControllerVisible()) {
            ctrl.resetAutoHide()
        }
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!ctrl.isControllerVisible()) {
                    val p = exoPlayer
                    if (p != null) {
                        if (p.isPlaying) {
                            p.pause()
                        } else {
                            p.play()
                        }
                    }
                    ctrl.show()
                    true
                } else false
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                val p = exoPlayer
                if (p != null) {
                    if (p.isPlaying) p.pause() else p.play()
                }
                ctrl.show()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!ctrl.isControllerVisible()) {
                    ctrl.show()
                    true
                } else if (!isLive && !appPrefs.simpleKeyPress) {
                    val focused = activity?.currentFocus
                    if (focused != null && focused.id != R.id.exo_progress) {
                        ctrl.hide()
                        toggleRelatedVideos()
                        true
                    } else {
                        false
                    }
                } else false
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!ctrl.isControllerVisible()) {
                    ctrl.show()
                    true
                } else false
            }
            KeyEvent.KEYCODE_MENU -> {
                if (ctrl.isControllerVisible()) ctrl.hide()
                if (isLive) openLiveQualitySettings() else openPlayerSettings()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    val stepSec = PrefUtil.getInt(requireContext(), "seekIntervalSec", 10)
                    triggerSmoothSeek(-stepSec)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    val stepSec = PrefUtil.getInt(requireContext(), "seekIntervalSec", 10)
                    triggerSmoothSeek(stepSec)
                    true
                } else false
            }
            KeyEvent.KEYCODE_BACK -> {
                if (skipClipController?.handleBackKey() == true) {
                    true
                } else if (ctrl.isControllerVisible()) {
                    ctrl.hide()
                    true
                } else false
            }
            else -> false
        }
    }

    private fun triggerSmoothSeek(deltaSec: Int) {
        val player = exoPlayer ?: return
        val dur = player.duration.coerceAtLeast(0L)
        if (dur <= 0L) return
        val base = if (pendingSeekTargetMs >= 0L) pendingSeekTargetMs else player.currentPosition
        val target = (base + deltaSec * 1000L).coerceIn(0L, dur)
        pendingSeekTargetMs = target
        pendingSeekDeltaSec += deltaSec

        val pct = ((target * 10000L) / dur).toInt().coerceIn(0, 10000)
        bottomProgressBar.progress = pct
        showSeekHud(deltaSec > 0, pendingSeekDeltaSec, target, dur)

        handler.removeCallbacks(hideSeekHudRunnable)
        handler.removeCallbacks(commitSeekRunnable)
        handler.postDelayed(commitSeekRunnable, 420L)
    }

    private fun showSeekHud(forward: Boolean, totalDeltaSec: Int, targetMs: Long, durationMs: Long) {
        val root = view as? ViewGroup ?: return
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val halfW = (resources.displayMetrics.widthPixels * 0.44f).toInt()
        val arcR = resources.displayMetrics.heightPixels * 0.55f

        val hud = seekHudContainer ?: FrameLayout(ctx).apply {
            clipChildren = true
            val ripple = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#55FFFFFF"))
                }
                alpha = 0f
                val sz = (240f * dp).toInt()
                layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.CENTER)
            }
            addView(ripple)
            seekHudRipple = ripple

            val contentCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            val chevronRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val chevrons = List(3) {
                TextView(ctx).apply {
                    textSize = 36f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    setPadding((4f * dp).toInt(), 0, (4f * dp).toInt(), 0)
                    alpha = 0.35f
                }
            }
            chevrons.forEach { chevronRow.addView(it) }
            seekHudChevrons = chevrons

            val delta = TextView(ctx).apply {
                textSize = 24f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, (8f * dp).toInt(), 0, (4f * dp).toInt())
            }
            val time = TextView(ctx).apply {
                textSize = 16f
                setTextColor(Color.parseColor("#DDFFFFFF"))
                gravity = Gravity.CENTER
            }
            contentCol.addView(chevronRow)
            contentCol.addView(delta)
            contentCol.addView(time)
            addView(contentCol)

            seekHudDelta = delta
            seekHudTime = time
            seekHudContainer = this
            root.addView(
                this,
                FrameLayout.LayoutParams(
                    halfW,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.END
                )
            )
        }

        // Half-screen curved arc background (curved inner edge, flat outer edge — classic YouTube/BBLL style)
        hud.background = GradientDrawable().apply {
            setColor(Color.parseColor("#66000000"))
            cornerRadii = if (forward) {
                floatArrayOf(arcR, arcR, 0f, 0f, 0f, 0f, arcR, arcR)
            } else {
                floatArrayOf(0f, 0f, arcR, arcR, arcR, arcR, 0f, 0f)
            }
        }
        val lp = hud.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            val desiredGravity = if (forward) Gravity.END else Gravity.START
            if (lp.gravity != desiredGravity) {
                lp.gravity = desiredGravity
                hud.layoutParams = lp
            }
        }

        val arrowChar = if (forward) "▸" else "◂"
        seekHudChevrons.forEach { it.text = arrowChar }
        val sign = if (totalDeltaSec >= 0) "+" else ""
        seekHudDelta?.text = "${sign}${totalDeltaSec} 秒"
        seekHudTime?.text = "${VideoGridAdapter.formatDuration(targetMs / 1000L)} / ${VideoGridAdapter.formatDuration(durationMs / 1000L)}"

        hud.animate().cancel()
        if (hud.visibility != View.VISIBLE) {
            hud.alpha = 0f
            hud.visibility = View.VISIBLE
            hud.animate().alpha(1f).setDuration(120L).withLayer().start()
        } else {
            hud.alpha = 1f
        }

        // Expanding press-impact ripple on every single keypress
        seekHudRipple?.let { r ->
            r.animate().cancel()
            r.scaleX = 0.25f
            r.scaleY = 0.25f
            r.alpha = 0.65f
            r.animate()
                .scaleX(2.6f)
                .scaleY(2.6f)
                .alpha(0f)
                .setDuration(320L)
                .withLayer()
                .start()
        }

        // Staggered 3-chevron directional wave
        val ordered = if (forward) seekHudChevrons else seekHudChevrons.reversed()
        ordered.forEachIndexed { idx, tv ->
            tv.animate().cancel()
            tv.alpha = 0.3f
            tv.animate()
                .alpha(1f)
                .setStartDelay(idx * 55L)
                .setDuration(110L)
                .withEndAction {
                    tv.animate().alpha(0.35f).setDuration(140L).start()
                }
                .start()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cachedCastState = CastPlaybackState(status = CastPlaybackState.STATUS_STOPPED)
        handler.removeCallbacksAndMessages(null)
        exoPlayer?.let {
            if (!isLive && it.currentPosition > 5000L) {
                reportProgress(it.currentPosition / 1000L)
            }
            it.release()
        }
        exoPlayer = null
        danmakuPlayer?.release()
        danmakuPlayer = null
        liveWebSocket?.release()
        liveWebSocket = null
        highEnergyBarController?.release()
        highEnergyBarController = null
        skipClipController?.release()
        skipClipController = null
        subtitleController?.release()
        subtitleController = null
        danmakuLoadJob?.cancel()
        danmakuLoadJob = null
    }

    companion object {
        private const val ARG_BVID = "bvid"
        private const val ARG_AID = "aid"
        private const val ARG_CID = "cid"
        private const val ARG_EP_ID = "ep_id"
        private const val ARG_SEASON_ID = "season_id"
        private const val ARG_TITLE = "title"
        private const val ARG_UP_NAME = "up_name"
        private const val ARG_UP_MID = "up_mid"
        private const val ARG_RESUME_SEC = "resume_sec"
        private const val ARG_IS_LIVE = "is_live"
        private const val ARG_LIVE_ROOM_ID = "live_room_id"

        fun forVideo(video: VideoModel): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_BVID, video.bvid)
                putLong(ARG_AID, video.aid)
                putLong(ARG_CID, video.cid)
                putString(ARG_TITLE, video.title)
                putString(ARG_UP_NAME, video.owner?.name.orEmpty())
            }
        }

        fun forVideo(
            bvid: String,
            aid: Long = 0L,
            cid: Long = 0L,
            title: String = "",
            upName: String = "",
            resumeSec: Long = 0L
        ): VideoPlayerFragment =
            VideoPlayerFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_BVID, bvid)
                    putLong(ARG_AID, aid)
                    putLong(ARG_CID, cid)
                    putString(ARG_TITLE, title)
                    putString(ARG_UP_NAME, upName)
                    putLong(ARG_RESUME_SEC, resumeSec)
                }
            }

        fun forPgc(
            epId: Long,
            seasonId: Long = 0L,
            cid: Long = 0L,
            aid: Long = 0L,
            title: String = "",
            resumeSec: Long = 0L
        ): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putLong(ARG_EP_ID, epId)
                putLong(ARG_SEASON_ID, seasonId)
                putLong(ARG_CID, cid)
                putLong(ARG_AID, aid)
                putString(ARG_TITLE, title)
                putLong(ARG_RESUME_SEC, resumeSec)
            }
        }

        fun forLive(roomId: Long, title: String, upName: String = "", upMid: String = ""): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_IS_LIVE, true)
                putLong(ARG_LIVE_ROOM_ID, roomId)
                putString(ARG_TITLE, title)
                putString(ARG_UP_NAME, upName)
                putString(ARG_UP_MID, upMid)
            }
        }
    }
}
