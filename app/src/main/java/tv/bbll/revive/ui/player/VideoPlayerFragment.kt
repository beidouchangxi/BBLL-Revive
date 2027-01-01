package tv.bbll.revive.ui.player

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastPlaybackState
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.player.PlayInfoModel
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.dialog.UserProfileDialog
import tv.bbll.revive.ui.dialog.VideoActionDialog
import tv.bbll.revive.ui.view.exoplayer.MyPlayerView
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.VideoStaffHelper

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
    private lateinit var streamLoader: PlayerStreamLoader
    private lateinit var heartbeatReporter: PlayerHeartbeatReporter
    private val castStateController = PlayerCastStateController()

    private var exoPlayer: ExoPlayer? = null
    private var debugOverlayController: PlayerDebugOverlayController? = null
    private var danmakuController: PlayerDanmakuController? = null
    private var settingsMenuController: PlayerSettingsMenuController? = null
    private var highEnergyBarController: HighEnergyBarController? = null
    private var skipClipController: SkipClipController? = null
    private var subtitleController: SubtitleController? = null
    private var commentsController: PlayerCommentsController? = null
    private var relatedController: PlayerRelatedController? = null
    private var keyDispatcher: PlayerKeyDispatcher? = null
    private var seekHudOverlay: SeekHudOverlay? = null
    private var metadataController: PlayerMetadataController? = null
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
    private var currentStaff: List<VideoStaffHelper.StaffEntry> = emptyList()
    private var currentViewCount: Long = 0L
    private var currentPubDate: Long = 0L
    private var currentWatchingTotal: String = ""
    private var currentVideoDetail: VideoDetailModel? = null
    private var isLive: Boolean = false
    private var liveRoomId: Long = 0L
    private var liveQuality: Int = 10000

    private var currentPlayInfo: PlayInfoModel? = null
    private var selectedQuality: Int = 80 // 1080P default
    private var selectedSpeed: Float = 1.0f
    private var selectedScreenRatio: String = "自适应"
    private var repeatMode: Int = 0 // 0=order, 1=loop one, 2=stop after play

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSeekTargetMs: Long = -1L
    private var pendingSeekDeltaSec: Int = 0
    private var liveOnlineRefreshTick = 0
    private val heartbeatTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (isLive && liveRoomId > 0L) {
                liveOnlineRefreshTick++
                if (liveOnlineRefreshTick % 2 == 0) {
                    refreshLiveOnlineCount(liveRoomId)
                }
            } else if (!isLive && p != null && p.isPlaying) {
                heartbeatReporter.reportProgress(p.currentPosition / 1000L, force = false)
            }
            handler.postDelayed(this, 15_000L)
        }
    }
    private val hideSeekHudRunnable = Runnable {
        seekHudOverlay?.hideAnimated()
    }
    private val commitSeekRunnable = Runnable {
        val target = pendingSeekTargetMs
        pendingSeekTargetMs = -1L
        pendingSeekDeltaSec = 0
        if (target >= 0L) {
            exoPlayer?.seekTo(target)
            danmakuController?.seekTo(target)
            if (!isLive) {
                heartbeatReporter.reportProgress(target / 1000L, force = false)
            }
        }
        handler.removeCallbacks(hideSeekHudRunnable)
        handler.postDelayed(hideSeekHudRunnable, 350L)
    }
    private val bottomBarTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (p != null && p.duration > 0 && pendingSeekTargetMs < 0L) {
                if (bottomProgressBar.visibility == View.VISIBLE) {
                    val pct = ((p.currentPosition * 10000L) / p.duration).toInt().coerceIn(0, 10000)
                    if (pct != bottomProgressBar.progress) {
                        bottomProgressBar.progress = pct
                    }
                }
                if (!isLive) {
                    skipClipController?.onPositionTick(p.currentPosition, p.duration)
                    subtitleController?.onPositionTick(p.currentPosition)
                    danmakuController?.onPositionTick(p.currentPosition, p.duration)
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

        streamLoader = PlayerStreamLoader(
            networkManager = networkManager,
            isHostAlive = { isAdded }
        )
        heartbeatReporter = PlayerHeartbeatReporter(
            networkManager = networkManager,
            appState = appState,
            isLiveProvider = { isLive },
            mediaProvider = {
                PlayerHeartbeatReporter.MediaSnapshot(
                    aid = currentAid,
                    bvid = currentBvid,
                    cid = currentCid,
                    epId = currentEpId,
                    seasonId = currentSeasonId,
                    title = currentTitle
                )
            }
        )

        debugOverlayController = PlayerDebugOverlayController(
            container = debugContainer,
            textView = debugText,
            handler = handler
        ).apply {
            setVisible(appPrefs.showDebug)
        }
        bottomProgressBar.max = 10000
        bottomProgressBar.visibility = if (appPrefs.showBottomProgressBar) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.text_clock)?.visibility =
            if (appPrefs.showClockInPlayer) View.VISIBLE else View.GONE
        selectedQuality = appPrefs.defaultQuality
        selectedSpeed = appPrefs.defaultPlaySpeed
        repeatMode = if (appPrefs.continuationPlayType == AppPreferences.CONTINUATION_NONE) 2 else 0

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
        updatePlayerSubtitle()
        if (isLive) {
            bottomProgressBar.visibility = View.GONE
            playerView.controller.configureForLive(true)
        }

        initPlayer()
        initDanmaku()
        initSettingsMenu()
        initControls()
        initSubControllers(view)
        startInitialPlayback()
    }

    private fun initSubControllers(view: View) {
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
                    danmakuController?.seekTo(targetMs)
                }
            )
            seekHudOverlay = SeekHudOverlay(root)
        }
        commentsController = PlayerCommentsController(
            rootView = view,
            context = requireContext(),
            scope = viewLifecycleOwner.lifecycleScope,
            extApi = extApi,
            userAgentProvider = { networkManager.currentUA },
            aidProvider = { currentAid },
            isHostAlive = { isAdded },
            onPanelClosed = { playerView.controller.show() }
        )
        relatedController = PlayerRelatedController(
            rootView = view,
            context = requireContext(),
            networkManager = networkManager,
            isLiveProvider = { isLive },
            aidProvider = { currentAid },
            bvidProvider = { currentBvid },
            isHostAlive = { isAdded },
            onSelectVideo = { item ->
                (activity as? MainActivity)?.let { act ->
                    parentFragmentManager.popBackStack()
                    act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
                }
            },
            onDismissToControls = { playerView.controller.show() }
        )
        keyDispatcher = PlayerKeyDispatcher(
            playerViewProvider = { playerView },
            appPrefs = appPrefs,
            isLiveProvider = { isLive },
            currentFocusProvider = { activity?.currentFocus },
            relatedControllerProvider = { relatedController },
            commentsControllerProvider = { commentsController },
            skipClipControllerProvider = { skipClipController },
            onTogglePlayPause = {
                exoPlayer?.let { p -> if (p.isPlaying) p.pause() else p.play() }
            },
            onOpenSettingsMenu = {
                if (isLive) settingsMenuController?.openLiveQualityMenu() else settingsMenuController?.openMainMenu()
            },
            onToggleRelated = { relatedController?.toggle() },
            onSmoothSeek = { delta -> triggerSmoothSeek(delta) }
        )
        view.findViewById<TextView>(R.id.text_subtitle)?.let { subTv ->
            subtitleController = SubtitleController(subTv, viewLifecycleOwner.lifecycleScope, extApi).apply {
                configure(appPrefs.defaultSubtitle, appPrefs.subtitleFontSize)
            }
        }
    }

    private fun startInitialPlayback() {
        if (isLive && liveRoomId > 0L) {
            loadLiveStream(liveRoomId)
        } else if (currentEpId > 0L) {
            loadPgcPlayUrl(
                currentEpId,
                currentSeasonId.takeIf { it > 0L },
                currentCid.takeIf { it > 0L },
                currentAid.takeIf { it > 0L }
            )
        } else if (currentCid > 0L) {
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            loadVideoDetail(autoPlayIfMissingCid = false)
            relatedController?.preload()
        } else if (currentBvid.isNotEmpty() || currentAid > 0L) {
            loadVideoDetail(autoPlayIfMissingCid = true)
            relatedController?.preload()
        }
    }

    private fun initPlayer() {
        val player = ExoPlayer.Builder(requireContext())
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.repeatMode = if (repeatMode == 1) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exoPlayer = player
        playerView.player = player
        debugOverlayController?.attachPlayer(player)
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                updateKeepScreenOn()
                playerView.showError("播放失败: ${error.errorCodeName}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateKeepScreenOn()
                if (isPlaying) {
                    danmakuController?.syncPlaybackState(seekToPlayer = true)
                    heartbeatReporter.reportInitialIfNeeded(currentCid, player.currentPosition / 1000L)
                } else {
                    danmakuController?.pause()
                    if (!isLive && player.currentPosition > 0L) {
                        heartbeatReporter.reportProgress(player.currentPosition / 1000L, force = false)
                    }
                }
                refreshCastStateSnapshot()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateKeepScreenOn()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                updateKeepScreenOn()
                refreshCastStateSnapshot()
                if (playbackState == Player.STATE_ENDED && !isLive) {
                    heartbeatReporter.reportProgress(player.duration / 1000L, force = true)
                    if (repeatMode == 0 && handleContinuationOnEnded()) {
                        return
                    }
                    if (appPrefs.exitPlayerAfterPlay) {
                        parentFragmentManager.popBackStack()
                    }
                }
            }
        })
        updateKeepScreenOn()
        handler.post(bottomBarTicker)
        handler.postDelayed(heartbeatTicker, 15_000L)
    }

    private fun updateKeepScreenOn() {
        val player = exoPlayer
        val keepOn = player != null && shouldKeepScreenOn(
            isPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady,
            playbackState = player.playbackState
        )
        applyKeepScreenOn(keepOn)
    }

    private fun applyKeepScreenOn(keepOn: Boolean) {
        if (::playerView.isInitialized) {
            playerView.keepScreenOn = keepOn
            playerView.surfaceView.keepScreenOn = keepOn
        }
        val window = activity?.window ?: return
        if (keepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun initDanmaku() {
        danmakuController = PlayerDanmakuController(
            danmakuView = playerView.danmakuView,
            scope = viewLifecycleOwner.lifecycleScope,
            handler = handler,
            appPrefs = appPrefs,
            appState = appState,
            networkManager = networkManager,
            extApi = extApi,
            isLive = isLive,
            isHostAlive = { isAdded },
            isPlayerPlaying = { exoPlayer?.isPlaying == true },
            currentPositionMs = { exoPlayer?.currentPosition ?: 0L },
            onSwitchUiChanged = { enabled ->
                playerView.controller.buttonDmSwitch.setImageResource(
                    if (enabled) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable
                )
            }
        ).also {
            it.init()
            it.setPlaybackSpeed(selectedSpeed)
        }
    }

    private fun initSettingsMenu() {
        settingsMenuController = PlayerSettingsMenuController(
            settingView = playerView.settingView,
            appPrefs = appPrefs,
            callbacks = object : PlayerSettingsMenuController.Callbacks {
                override fun getSelectedQuality(): Int = selectedQuality
                override fun onQualitySelected(qn: Int) {
                    selectedQuality = qn
                    reloadCurrentStreamPreservingPosition()
                }
                override fun getLiveQuality(): Int = liveQuality
                override fun onLiveQualitySelected(qn: Int) {
                    liveQuality = qn
                    if (liveRoomId > 0L) loadLiveStream(liveRoomId)
                }
                override fun getSelectedSpeed(): Float = selectedSpeed
                override fun onSpeedSelected(speed: Float) {
                    applyPlaybackSpeed(speed, refreshDanmakuConfig = false)
                }
                override fun getSelectedScreenRatio(): String = selectedScreenRatio
                override fun onScreenRatioSelected(ratio: String) {
                    selectedScreenRatio = ratio
                    applyScreenRatio(ratio)
                }
                override fun onSubtitleToggled(enabled: Boolean) {
                    subtitleController?.configure(enabled, appPrefs.subtitleFontSize)
                    if (enabled) {
                        subtitleController?.load(
                            currentAid.takeIf { it > 0L },
                            currentBvid.takeIf { it.isNotEmpty() },
                            currentCid
                        )
                    }
                }
                override fun onSubtitleFontSizeChanged(size: Int) {
                    subtitleController?.configure(appPrefs.defaultSubtitle, size)
                }
                override fun onCodecOrAudioChanged() {
                    reloadCurrentStreamPreservingPosition()
                }
                override fun onPlaySettingsChanged() {
                    debugOverlayController?.setVisible(appPrefs.showDebug)
                    view?.findViewById<View>(R.id.text_clock)?.visibility =
                        if (appPrefs.showClockInPlayer) View.VISIBLE else View.GONE
                    bottomProgressBar.visibility =
                        if (!isLive && appPrefs.showBottomProgressBar && !playerView.controller.isControllerVisible()) {
                            View.VISIBLE
                        } else {
                            View.GONE
                        }
                    playerView.controller.refreshOptionalButtons(appPrefs)
                    repeatMode = if (appPrefs.continuationPlayType == AppPreferences.CONTINUATION_NONE) 2 else 0
                    if (!isLive && currentCid > 0L) {
                        highEnergyBarController?.load(
                            cid = currentCid,
                            aid = currentAid.takeIf { it > 0L },
                            bvid = currentBvid.takeIf { it.isNotEmpty() },
                            isEnabled = appPrefs.showHighEnergyProgress
                        )
                    }
                }
                override fun isDanmakuEnabled(): Boolean = danmakuController?.isEnabled ?: appPrefs.dmSwitch
                override fun onDanmakuToggled(enabled: Boolean) {
                    danmakuController?.setEnabled(enabled, persist = true)
                }
                override fun onDanmakuConfigChanged(speedChanged: Boolean) {
                    danmakuController?.refreshConfig(speedChanged = speedChanged)
                }
                override fun onDanmakuFilterChanged() {
                    danmakuController?.applyFilters()
                }
            }
        )
    }

    private fun applyPlaybackSpeed(speed: Float, refreshDanmakuConfig: Boolean) {
        selectedSpeed = speed
        exoPlayer?.setPlaybackParameters(PlaybackParameters(selectedSpeed))
        danmakuController?.setPlaybackSpeed(selectedSpeed)
        if (refreshDanmakuConfig) {
            danmakuController?.refreshConfig(speedChanged = true)
        }
        if (::playerView.isInitialized) {
            playerView.controller.updateSpeedButton(selectedSpeed)
        }
    }

    private fun applyScreenRatio(ratio: String) {
        when (ratio) {
            "自适应" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerView.setForcedAspectRatio(null)
            }
            "填充" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                playerView.setForcedAspectRatio(null)
            }
            "拉伸" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                playerView.setForcedAspectRatio(null)
            }
            "16:9" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerView.setForcedAspectRatio(16f / 9f)
            }
            "4:3" -> {
                playerView.contentFrame.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                playerView.setForcedAspectRatio(4f / 3f)
            }
        }
    }

    private fun initControls() {
        val ctrl = playerView.controller
        val ctx = requireContext()
        val dp = ctx.resources.displayMetrics.density
        val titleNormalBg = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        val titleFocusBg = ThemePalette.roundedDrawable(ThemePalette.focusHighlightColor(ctx), 8f * dp)
        ThemePalette.bindFocusBackground(ctrl.textTitle, titleNormalBg, titleFocusBg) { hasFocus ->
            if (hasFocus) ctrl.resetAutoHide()
        }
        ctrl.textTitle.setOnClickListener {
            val fullTitle = ctrl.textTitle.text?.toString().orEmpty().trim()
            if (fullTitle.isEmpty()) return@setOnClickListener
            ctrl.resetAutoHide(60_000L)
            TvDialogs.showScrollableText(
                context = ctx,
                title = "视频标题",
                body = fullTitle,
                hintText = "遥控器上下键滚动 · 确认/返回键关闭"
            )
        }
        ctrl.updateTopMetadataFocusChain()
        ctrl.onVisibilityChange = { visible ->
            highEnergyBarController?.setControllerVisible(visible && !isLive)
            if (!isLive && appPrefs.showBottomProgressBar) {
                bottomProgressBar.visibility = if (visible) View.GONE else View.VISIBLE
            }
        }
        ctrl.onSeekRequested = { targetMs ->
            exoPlayer?.seekTo(targetMs)
            danmakuController?.seekTo(targetMs)
            if (!isLive) {
                heartbeatReporter.reportProgress(targetMs / 1000L, force = false)
            }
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
        val initialDm = danmakuController?.isEnabled ?: appPrefs.dmSwitch
        ctrl.buttonDmSwitch.setImageResource(if (initialDm) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable)
        ctrl.buttonDmSwitch.setOnClickListener {
            val next = !(danmakuController?.isEnabled ?: appPrefs.dmSwitch)
            danmakuController?.setEnabled(next, persist = true)
            ctrl.resetAutoHide()
        }
        ctrl.buttonSettings.setOnClickListener {
            ctrl.hide()
            settingsMenuController?.openMainMenu()
        }
        ctrl.buttonLiveSettings.setOnClickListener {
            ctrl.hide()
            settingsMenuController?.openLiveQualityMenu()
        }
        ctrl.buttonChooseEpisode.setOnClickListener {
            ctrl.hide()
            openEpisodePicker()
        }
        ctrl.buttonComment.setOnClickListener {
            ctrl.hide()
            commentsController?.open()
        }
        ctrl.buttonMore.setOnClickListener {
            ctrl.hide()
            VideoActionDialog(
                requireContext(),
                networkManager,
                appState,
                currentAid,
                currentBvid,
                appPrefs
            ).show()
        }
        ctrl.buttonUpInfo.setOnClickListener {
            openUpInfoOrStaffPicker()
        }
        val quickSpeeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
        ctrl.updateSpeedButton(selectedSpeed)
        ctrl.buttonSpeed.setOnClickListener {
            val curIdx = quickSpeeds.indexOfFirst { kotlin.math.abs(it - selectedSpeed) < 0.01f }
            val nextSpeed = quickSpeeds[(curIdx + 1) % quickSpeeds.size]
            applyPlaybackSpeed(nextSpeed, refreshDanmakuConfig = true)
            Toast.makeText(requireContext(), "倍速: ${ctrl.textSpeedBadge.text}", Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
        }
        ctrl.buttonSpeed.setOnLongClickListener {
            applyPlaybackSpeed(1.0f, refreshDanmakuConfig = true)
            Toast.makeText(requireContext(), "已恢复原速 (1.0x)", Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
            true
        }
        ctrl.buttonRelated.setOnClickListener {
            ctrl.hide()
            relatedController?.toggle()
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
        playerView.setOnClickListener {
            if (ctrl.isControllerVisible()) ctrl.hide() else ctrl.show()
        }
    }

    private fun openEpisodePicker() {
        EpisodeTreeBuilder.showPickerDialog(
            context = requireContext(),
            detail = currentVideoDetail?.view,
            currentAid = currentAid,
            currentBvid = currentBvid,
            currentCid = currentCid,
            currentTitle = currentTitle,
            networkManager = networkManager,
            isHostAlive = { isAdded }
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
        }
    }

    private fun openUserProfileDialog(
        targetMid: String = currentUpMid,
        targetName: String = currentUpName,
        targetFace: String = currentUpFace
    ) {
        val midLong = targetMid.toLongOrNull() ?: return
        val wasPlaying = exoPlayer?.isPlaying == true
        if (wasPlaying) {
            exoPlayer?.pause()
        }
        var switchedVideo = false
        val isSameVideoOwner = targetMid == currentUpMid || currentStaff.any { it.mid == targetMid }
        val dialog = UserProfileDialog(
            context = requireContext(),
            networkManager = networkManager,
            biliExtApi = extApi,
            appState = appState,
            targetMid = midLong,
            initialName = targetName,
            initialFace = targetFace,
            isSelf = false,
            currentBvid = if (isSameVideoOwner) currentBvid else "",
            currentAid = if (isSameVideoOwner) currentAid else 0L,
            currentPubDateSec = if (isSameVideoOwner) currentPubDate else 0L,
            onSelectVideo = { item ->
                switchedVideo = true
                (activity as? MainActivity)?.let { act ->
                    parentFragmentManager.popBackStack()
                    act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
                }
            }
        )
        dialog.setOnDismissListener {
            if (!switchedVideo && wasPlaying && isAdded) {
                exoPlayer?.play()
            }
        }
        dialog.show()
    }

    private fun loadVideoDetail(autoPlayIfMissingCid: Boolean) {
        val requestAid = currentAid
        val requestBvid = currentBvid
        streamLoader.loadVideoDetail(
            aid = currentAid.takeIf { it > 0L },
            bvid = currentBvid.takeIf { it.isNotEmpty() },
            onDetail = { detail ->
                if ((requestAid > 0L && currentAid != requestAid) ||
                    (requestBvid.isNotEmpty() && currentBvid != requestBvid)
                ) {
                    return@loadVideoDetail
                }
                currentVideoDetail = detail
                val viewInfo = detail.view
                var cidResolution = VideoCidResolver.Resolution(cid = currentCid, wasStale = false)
                if (viewInfo != null) {
                    if (currentTitle.isEmpty()) currentTitle = viewInfo.title
                    if (currentAid == 0L) currentAid = viewInfo.aid
                    if (currentBvid.isEmpty()) currentBvid = viewInfo.bvid
                    cidResolution = VideoCidResolver.resolve(currentCid, viewInfo)
                    if (cidResolution.cid > 0L) {
                        currentCid = cidResolution.cid
                    }
                    viewInfo.owner?.let { owner ->
                        if (currentUpName.isEmpty()) currentUpName = owner.name.orEmpty()
                        if (!owner.mid.isNullOrEmpty()) currentUpMid = owner.mid
                        if (!owner.face.isNullOrEmpty()) currentUpFace = owner.face
                    }
                    currentStaff = VideoStaffHelper.resolveStaff(viewInfo)
                    currentViewCount = viewInfo.stat?.view ?: 0L
                    currentPubDate = viewInfo.pubdate
                    playerView.controller.textTitle.text = currentTitle
                    updatePlayerSubtitle()
                    updatePlayerMetadata()
                    if (currentCid > 0L) {
                        streamLoader.fetchWatchingNumber(
                            aid = currentAid.takeIf { it > 0L },
                            bvid = currentBvid.takeIf { it.isNotEmpty() },
                            cid = currentCid
                        ) { total ->
                            currentWatchingTotal = total
                            updatePlayerSubtitle()
                        }
                    }
                }
                if (cidResolution.wasStale && currentCid > 0L) {
                    AppLog.w(
                        "Player",
                        "Stale CID detected: ${cidResolution.staleCid} -> $currentCid (bvid=$currentBvid), retrying playurl"
                    )
                    Toast.makeText(requireContext(), VideoCidResolver.STALE_CID_TOAST, Toast.LENGTH_LONG).show()
                    loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                } else if (autoPlayIfMissingCid) {
                    if (currentCid > 0L) {
                        loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
                    } else {
                        playerView.showError("无法获取视频 CID")
                    }
                }
            },
            onError = { msg ->
                if (autoPlayIfMissingCid) {
                    playerView.showError(msg)
                }
            }
        )
    }

    private fun openUpInfoOrStaffPicker() {
        val ctx = context ?: return
        val ctrl = playerView.controller
        if (!isLive && currentStaff.size > 1) {
            ctrl.hide()
            val labels = currentStaff.map { it.pickerLabel() }
            TvDialogs.showOptionList(ctx, "选择合作 UP 主", labels, 0) { idx ->
                val member = currentStaff.getOrNull(idx) ?: return@showOptionList
                openUserProfileDialog(
                    targetMid = member.mid,
                    targetName = member.name,
                    targetFace = member.face
                )
            }
        } else if (currentUpMid.isNotEmpty()) {
            ctrl.hide()
            openUserProfileDialog()
        } else {
            Toast.makeText(ctx, "正在获取 UP 主信息，请稍后再试", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updatePlayerSubtitle() {
        PlayerSubtitleBinder.bind(
            ctrl = playerView.controller,
            ctx = context,
            isLive = isLive,
            upName = currentUpName,
            upMid = currentUpMid,
            staff = currentStaff,
            viewCount = currentViewCount,
            pubDateSec = currentPubDate,
            watchingTotal = currentWatchingTotal
        ) { mid, name, face ->
            openUserProfileDialog(targetMid = mid, targetName = name, targetFace = face.ifEmpty { currentUpFace })
        }
    }

    private fun updatePlayerMetadata() {
        val controller = metadataController ?: PlayerMetadataController(
            contextProvider = { context },
            controllerProvider = { playerView.controller },
            networkManager = networkManager,
            appState = appState,
            appPrefs = appPrefs,
            isHostAlive = { isAdded },
            onSearchTag = { tagName -> (activity as? MainActivity)?.openSearch(tagName) },
            onOpenMentionProfile = { mid, name ->
                openUserProfileDialog(targetMid = mid, targetName = name, targetFace = "")
            }
        ).also { metadataController = it }
        controller.bind(
            isLive = isLive,
            detail = currentVideoDetail,
            aid = currentAid,
            bvid = currentBvid,
            cid = currentCid,
            currentTitle = currentTitle
        )
    }

    private fun loadVideoPlayUrl(aid: Long?, bvid: String?, cid: Long) {
        if (currentEpId > 0L) {
            loadPgcPlayUrl(currentEpId, currentSeasonId.takeIf { it > 0L }, cid.takeIf { it > 0L }, aid)
            return
        }
        streamLoader.loadVodPlayInfo(
            aid = aid,
            bvid = bvid,
            cid = cid,
            selectedQuality = selectedQuality,
            onSuccess = { info ->
                if (cid != currentCid) return@loadVodPlayInfo
                currentPlayInfo = info
                playDashOrDurl(info)
                loadDanmaku(cid)
                subtitleController?.load(aid, bvid, cid)
                highEnergyBarController?.load(
                    cid = cid,
                    aid = aid ?: currentAid.takeIf { it > 0L },
                    bvid = bvid ?: currentBvid.takeIf { it.isNotEmpty() },
                    isEnabled = appPrefs.showHighEnergyProgress
                )
                skipClipController?.bindVideo(cid, info.getClip_info_list())
            },
            onError = { msg ->
                if (cid != currentCid) return@loadVodPlayInfo
                debugOverlayController?.reportExternalError(msg)
                playerView.showError(msg)
            }
        )
    }

    private fun loadPgcPlayUrl(epId: Long, seasonId: Long?, cid: Long?, aid: Long?) {
        streamLoader.loadPgcPlayInfo(
            epId = epId,
            seasonId = seasonId,
            cid = cid,
            aid = aid,
            bvid = currentBvid.takeIf { it.isNotEmpty() },
            selectedQuality = selectedQuality,
            onPlayInfo = { info ->
                currentPlayInfo = info
                playDashOrDurl(info)
                if (cid != null && cid > 0L) {
                    loadDanmaku(cid)
                    subtitleController?.load(aid, currentBvid.takeIf { it.isNotEmpty() }, cid)
                    highEnergyBarController?.load(
                        cid = cid,
                        aid = aid ?: currentAid.takeIf { it > 0L },
                        bvid = currentBvid.takeIf { it.isNotEmpty() },
                        isEnabled = appPrefs.showHighEnergyProgress
                    )
                    skipClipController?.bindVideo(cid, info.getClip_info_list())
                }
            },
            onEpisodesDetail = { detail ->
                currentPgcDetail = detail
                val ep = detail.episodes?.firstOrNull { it.id == epId } ?: return@loadPgcPlayInfo
                val hadAid = currentAid > 0L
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
                    skipClipController?.bindVideo(currentCid, currentPlayInfo?.getClip_info_list())
                }
                if ((!hadCid || !hadAid) && currentCid > 0L && currentAid > 0L) {
                    highEnergyBarController?.load(
                        cid = currentCid,
                        aid = currentAid,
                        bvid = currentBvid.takeIf { it.isNotEmpty() },
                        isEnabled = appPrefs.showHighEnergyProgress
                    )
                }
            },
            onError = { msg ->
                debugOverlayController?.reportExternalError(msg)
                playerView.showError(msg)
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
        danmakuController?.seekTo(clamped)
        refreshCastStateSnapshot()
    }

    fun castSetSpeed(speed: Float) {
        applyPlaybackSpeed(speed, refreshDanmakuConfig = true)
        refreshCastStateSnapshot()
    }

    fun castSetDanmaku(enabled: Boolean) {
        danmakuController?.setEnabled(enabled, persist = false)
        refreshCastStateSnapshot()
    }

    fun castSetQuality(qn: Int) {
        if (qn <= 0 || qn == selectedQuality) return
        selectedQuality = qn
        if (isLive && liveRoomId > 0L) {
            liveQuality = qn
            loadLiveStream(liveRoomId)
        } else {
            reloadCurrentStreamPreservingPosition()
        }
    }

    private fun refreshCastStateSnapshot() {
        castStateController.refresh(
            player = exoPlayer,
            speed = selectedSpeed,
            danmakuEnabled = danmakuController?.isEnabled ?: appPrefs.dmSwitch,
            aid = currentAid,
            bvid = currentBvid,
            cid = currentCid,
            epId = currentEpId,
            title = currentTitle
        )
    }

    fun getCastPlaybackState(): CastPlaybackState = castStateController.getState()

    private fun playDashOrDurl(info: PlayInfoModel) {
        val player = exoPlayer ?: return
        val built = PlayerMediaSourceBuilder.buildVodSource(
            info = info,
            userAgent = networkManager.currentUA,
            selectedQuality = selectedQuality,
            preferredCodec = appPrefs.videoCodec,
            preferredAudioQuality = appPrefs.defaultAudioQuality
        )
        if (built == null) {
            debugOverlayController?.reportExternalError("未找到可用的视频流")
            playerView.showError("未找到可用的视频流")
            return
        }
        player.setMediaSource(built.mediaSource)
        playerView.controller.updateStreamQualityBadge(
            videoLabel = AppPreferences.qualityLabel(built.qualityId),
            audioLabel = AppPreferences.audioQualityLabel(built.audioQualityId, built.audioBandwidthBps)
        )
        debugOverlayController?.setSourceMeta(
            PlayerDebugOverlayController.StreamSourceMeta(
                streamType = built.streamType,
                qualityId = built.qualityId,
                videoHost = built.videoHost,
                audioHost = built.audioHost,
                videoBandwidthBps = built.videoBandwidthBps,
                audioBandwidthBps = built.audioBandwidthBps,
                isLive = false
            )
        )

        playerView.hideError()
        player.setPlaybackParameters(PlaybackParameters(selectedSpeed))
        danmakuController?.setPlaybackSpeed(selectedSpeed)
        val resumeMs = pendingResumeMs
        if (resumeMs > 0L) {
            pendingResumeMs = 0L
            player.seekTo(resumeMs)
            danmakuController?.seekTo(resumeMs)
            Toast.makeText(
                requireContext(),
                "已从上次观看位置 ${FormatUtils.formatDuration(resumeMs / 1000L)} 继续播放",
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
            loadPgcPlayUrl(
                currentEpId,
                currentSeasonId.takeIf { it > 0L },
                currentCid.takeIf { it > 0L },
                currentAid.takeIf { it > 0L }
            )
        } else if (currentCid > 0L) {
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
        }
    }

    private fun currentContinuationContext(): ContinuationPlanner.CurrentContext =
        ContinuationPlanner.CurrentContext(
            isLive = isLive,
            aid = currentAid,
            bvid = currentBvid,
            cid = currentCid,
            epId = currentEpId,
            seasonId = currentSeasonId,
            pgcDetail = currentPgcDetail,
            videoDetail = currentVideoDetail,
            relatedCards = relatedController?.cards.orEmpty()
        )

    private fun handleContinuationOnEnded(): Boolean {
        val action = ContinuationPlanner.resolveOnEnded(appPrefs.continuationPlayType, currentContinuationContext())
            ?: return false
        return executeContinuationAction(action)
    }

    private fun playAdjacentEpisode(
        delta: Int,
        silentIfNone: Boolean,
        includePvSections: Boolean = (appPrefs.continuationPlayType == AppPreferences.CONTINUATION_EPISODE_AND_PV)
    ): Boolean {
        val action = ContinuationPlanner.resolveAdjacent(currentContinuationContext(), delta, includePvSections)
        if (action != null) {
            return executeContinuationAction(action)
        }
        if (!silentIfNone) {
            Toast.makeText(requireContext(), if (delta > 0) "已是最后一集" else "已是第一集", Toast.LENGTH_SHORT).show()
        }
        return false
    }

    private fun executeContinuationAction(action: ContinuationPlanner.NextAction): Boolean = when (action) {
        is ContinuationPlanner.NextAction.OpenRecommended -> {
            val act = activity as? MainActivity ?: return false
            Toast.makeText(requireContext(), "即将播放推荐: ${action.title}", Toast.LENGTH_SHORT).show()
            parentFragmentManager.popBackStack()
            act.openVideoPlayer(
                bvid = action.bvid,
                aid = action.aid,
                cid = action.cid,
                title = action.title,
                upName = action.upName
            )
            true
        }
        is ContinuationPlanner.NextAction.PlayPgcEpisode -> {
            currentEpId = action.epId
            currentAid = action.aid
            currentBvid = action.bvid
            currentCid = action.cid
            currentTitle = action.title
            playerView.controller.textTitle.text = currentTitle
            if (action.isPgcEp && action.epId > 0L) {
                loadPgcPlayUrl(
                    currentEpId,
                    currentSeasonId.takeIf { it > 0L },
                    currentCid.takeIf { it > 0L },
                    currentAid.takeIf { it > 0L }
                )
            } else {
                loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            }
            true
        }
        is ContinuationPlanner.NextAction.PlayVideoPage -> {
            currentAid = action.aid
            currentBvid = action.bvid
            currentCid = action.cid
            currentTitle = action.title
            playerView.controller.textTitle.text = currentTitle
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            if (action.reloadDetail) {
                loadVideoDetail(autoPlayIfMissingCid = false)
            }
            true
        }
    }

    private fun loadDanmaku(cid: Long) {
        val detailMs = (currentVideoDetail?.view?.duration ?: 0L) * 1000L
        val dashMs = (currentPlayInfo?.dash?.duration ?: 0L) * 1000L
        val playerMs = (exoPlayer?.duration ?: 0L).coerceAtLeast(0L)
        val initialDurationMs = maxOf(detailMs, dashMs, playerMs)
        danmakuController?.loadVodDanmaku(cid, currentAid, initialDurationMs)
    }

    private fun loadLiveStream(roomId: Long) {
        refreshLiveOnlineCount(roomId)
        streamLoader.loadLiveStreamUrl(
            roomId = roomId,
            liveQuality = liveQuality,
            onDurl = { durl ->
                val source = PlayerMediaSourceBuilder.buildLiveSource(durl, networkManager.currentUA)
                playerView.controller.updateStreamQualityBadge(
                    videoLabel = AppPreferences.liveQualityLabel(liveQuality)
                )
                debugOverlayController?.setSourceMeta(
                    PlayerDebugOverlayController.StreamSourceMeta(
                        streamType = "LIVE",
                        qualityId = liveQuality,
                        videoHost = PlayerDebugOverlayController.extractHost(durl),
                        isLive = true
                    )
                )
                exoPlayer?.setMediaSource(source)
                exoPlayer?.prepare()
                exoPlayer?.playWhenReady = true
                danmakuController?.connectLiveDanmaku(roomId)
            },
            onError = { msg ->
                debugOverlayController?.reportExternalError(msg)
                playerView.showError(msg)
            }
        )
    }

    private fun refreshLiveOnlineCount(roomId: Long) {
        if (roomId <= 0L) return
        val uid = currentUpMid.toLongOrNull() ?: 0L
        viewLifecycleOwner.lifecycleScope.launch {
            val count = extApi.fetchLiveOnlineCount(roomId, uid)
            if (!isAdded || !isLive || liveRoomId != roomId || count <= 0L) return@launch
            val formatted = FormatUtils.formatCount(count)
            if (formatted != currentWatchingTotal) {
                currentWatchingTotal = formatted
                updatePlayerSubtitle()
            }
        }
    }

    fun handleKeyEvent(event: KeyEvent): Boolean =
        keyDispatcher?.dispatch(event) == true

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
        seekHudOverlay?.show(deltaSec > 0, pendingSeekDeltaSec, target, dur)

        handler.removeCallbacks(hideSeekHudRunnable)
        handler.removeCallbacks(commitSeekRunnable)
        handler.postDelayed(commitSeekRunnable, 420L)
    }

    override fun onResume() {
        super.onResume()
        updateKeepScreenOn()
    }

    override fun onPause() {
        super.onPause()
        applyKeepScreenOn(false)
    }

    override fun onDestroyView() {
        applyKeepScreenOn(false)
        super.onDestroyView()
        castStateController.markStopped()
        handler.removeCallbacksAndMessages(null)
        debugOverlayController?.release()
        debugOverlayController = null
        exoPlayer?.let {
            if (!isLive && it.currentPosition >= 1000L) {
                heartbeatReporter.reportProgress(it.currentPosition / 1000L, force = true)
            }
            it.release()
        }
        exoPlayer = null
        danmakuController?.release()
        danmakuController = null
        settingsMenuController = null
        highEnergyBarController?.release()
        highEnergyBarController = null
        skipClipController?.release()
        skipClipController = null
        subtitleController?.release()
        subtitleController = null
        commentsController?.release()
        commentsController = null
        relatedController = null
        keyDispatcher = null
        seekHudOverlay = null
        metadataController = null
    }

    companion object {
        internal fun shouldKeepScreenOn(
            isPlaying: Boolean,
            playWhenReady: Boolean,
            playbackState: Int
        ): Boolean {
            if (isPlaying) return true
            return playWhenReady && (
                playbackState == Player.STATE_BUFFERING ||
                    playbackState == Player.STATE_READY
                )
        }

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
