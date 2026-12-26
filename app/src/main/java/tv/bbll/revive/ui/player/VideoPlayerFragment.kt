package tv.bbll.revive.ui.player

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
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
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastPlaybackState
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.common.CheckGiveCoinModel
import tv.bbll.revive.model.common.CollectionResultModel
import tv.bbll.revive.model.common.GiveCoinResultModel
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
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.FavoriteFoldersWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.dialog.UserProfileDialog
import tv.bbll.revive.ui.dialog.VideoActionDialog
import tv.bbll.revive.ui.view.exoplayer.MyPlayerView
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette
import org.koin.android.ext.android.inject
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
    private var danmakuController: PlayerDanmakuController? = null
    private var settingsMenuController: PlayerSettingsMenuController? = null
    private var highEnergyBarController: HighEnergyBarController? = null
    private var skipClipController: SkipClipController? = null
    private var subtitleController: SubtitleController? = null
    private var commentsController: PlayerCommentsController? = null
    private var seekHudOverlay: SeekHudOverlay? = null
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
    private var currentLiked = false
    private var currentCoined = false
    private var currentCollected = false
    private var currentLikeCount = 0L
    private var currentCoinCount = 0L
    private var currentFavoriteCount = 0L
    private var currentShareCount = 0L
    private var relatedAdapter: tv.bbll.revive.ui.adapter.VideoGridAdapter? = null
    private var relatedCards: List<tv.bbll.revive.ui.adapter.MediaCardItem> = emptyList()
    private var relatedLoaded: Boolean = false
    private var isLive: Boolean = false
    private var liveRoomId: Long = 0L
    private var liveQuality: Int = 10000

    private var currentPlayInfo: PlayInfoModel? = null
    private var selectedQuality: Int = 80 // 1080P default
    private var selectedSpeed: Float = 1.0f
    private var selectedScreenRatio: String = "自适应"
    private var repeatMode: Int = 0 // 0=order, 1=loop one, 2=stop after play
    @Volatile
    private var cachedCastState: CastPlaybackState = CastPlaybackState(status = CastPlaybackState.STATUS_LOADING)

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSeekTargetMs: Long = -1L
    private var pendingSeekDeltaSec: Int = 0
    private var playStartTsSec: Long = System.currentTimeMillis() / 1000L
    private var initialHistoryReportedForCid: Long = 0L
    private var lastHeartbeatElapsedMs: Long = 0L
    private val heartbeatTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (!isLive && p != null && p.isPlaying) {
                reportProgress(p.currentPosition / 1000L, force = false)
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
                reportProgress(target / 1000L, force = false)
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

        debugContainer.visibility = if (appPrefs.showDebug) View.VISIBLE else View.GONE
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
                    danmakuController?.syncPlaybackState(seekToPlayer = true)
                    if (!isLive) {
                        if (currentCid > 0L && initialHistoryReportedForCid != currentCid) {
                            initialHistoryReportedForCid = currentCid
                            playStartTsSec = System.currentTimeMillis() / 1000L
                            reportProgress(player.currentPosition / 1000L, force = true)
                        }
                    }
                } else {
                    danmakuController?.pause()
                    if (!isLive && player.currentPosition > 0L) {
                        reportProgress(player.currentPosition / 1000L, force = false)
                    }
                }
                refreshCastStateSnapshot()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                refreshCastStateSnapshot()
                if (playbackState == Player.STATE_ENDED && !isLive) {
                    reportProgress(player.duration / 1000L, force = true)
                    if (repeatMode == 0 && handleContinuationOnEnded()) {
                        return
                    }
                    if (appPrefs.exitPlayerAfterPlay) {
                        parentFragmentManager.popBackStack()
                    }
                }
            }
        })
        handler.post(bottomBarTicker)
        handler.postDelayed(heartbeatTicker, 15_000L)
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
                    selectedSpeed = speed
                    exoPlayer?.setPlaybackParameters(PlaybackParameters(selectedSpeed))
                    danmakuController?.setPlaybackSpeed(selectedSpeed)
                    playerView.controller.updateSpeedButton(selectedSpeed)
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
                override fun onCodecOrAudioChanged() {
                    reloadCurrentStreamPreservingPosition()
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
                reportProgress(targetMs / 1000L, force = false)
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
        val quickSpeeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f, 0.75f)
        ctrl.updateSpeedButton(selectedSpeed)
        ctrl.buttonSpeed.setOnClickListener {
            val curIdx = quickSpeeds.indexOfFirst { kotlin.math.abs(it - selectedSpeed) < 0.01f }
            val nextSpeed = quickSpeeds[(curIdx + 1) % quickSpeeds.size]
            selectedSpeed = nextSpeed
            exoPlayer?.setPlaybackParameters(PlaybackParameters(selectedSpeed))
            danmakuController?.setPlaybackSpeed(selectedSpeed)
            danmakuController?.refreshConfig(speedChanged = true)
            ctrl.updateSpeedButton(selectedSpeed)
            Toast.makeText(requireContext(), "倍速: ${ctrl.textSpeedBadge.text}", Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
        }
        ctrl.buttonSpeed.setOnLongClickListener {
            selectedSpeed = 1.0f
            exoPlayer?.setPlaybackParameters(PlaybackParameters(1.0f))
            danmakuController?.setPlaybackSpeed(1.0f)
            danmakuController?.refreshConfig(speedChanged = true)
            ctrl.updateSpeedButton(1.0f)
            Toast.makeText(requireContext(), "已恢复原速 (1.0x)", Toast.LENGTH_SHORT).show()
            ctrl.resetAutoHide()
            true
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
        view?.findViewById<View>(R.id.button_close_related)?.setOnClickListener {
            view?.findViewById<View>(R.id.view_related)?.visibility = View.GONE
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

    private fun openOwnerVideosDialog(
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
        val dialog = UserProfileDialog(
            context = requireContext(),
            networkManager = networkManager,
            biliExtApi = extApi,
            appState = appState,
            targetMid = midLong,
            initialName = targetName,
            initialFace = targetFace,
            isSelf = false,
            currentBvid = if (targetMid == currentUpMid) currentBvid else "",
            currentAid = if (targetMid == currentUpMid) currentAid else 0L,
            onSelectVideo = { item ->
                switchedVideo = true
                (activity as? tv.bbll.revive.ui.MainActivity)?.let { act ->
                    parentFragmentManager.popBackStack()
                    act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, bypassDetail = true)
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
                act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, bypassDetail = true)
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
                        .map { MediaCardMapper.fromVideo(it) }
                    if (cards.isNotEmpty()) {
                        relatedLoaded = true
                        relatedCards = cards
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
                        updatePlayerMetadata()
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
        val ctrl = playerView.controller
        val ctx = context
        if (currentUpName.isNotEmpty() && ctx != null) {
            val dp = resources.displayMetrics.density
            val normalBg = ColorDrawable(Color.TRANSPARENT)
            val focusBg = GradientDrawable().apply {
                setColor(ThemePalette.focusHighlightColor(ctx))
                cornerRadius = 8f * dp
            }
            ctrl.textUpName.text = currentUpName
            ctrl.textUpName.background = if (ctrl.textUpName.hasFocus()) focusBg else normalBg
            ctrl.textUpName.visibility = View.VISIBLE
            ctrl.textUpName.setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
                if (hasFocus) ctrl.resetAutoHide()
            }
            ctrl.textUpName.setOnClickListener {
                if (currentUpMid.isNotEmpty()) {
                    ctrl.hide()
                    openOwnerVideosDialog()
                } else {
                    Toast.makeText(ctx, "正在获取 UP 主信息，请稍后再试", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            ctrl.textUpName.visibility = View.GONE
            ctrl.textUpName.setOnClickListener(null)
        }

        val parts = mutableListOf<String>()
        if (currentViewCount > 0L) parts.add("${VideoGridAdapter.formatCount(currentViewCount)}次观看")
        if (currentPubDate > 0L) {
            val fmt = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(currentPubDate * 1000L))
            parts.add("发布于: $fmt")
        }
        if (currentWatchingTotal.isNotEmpty()) parts.add("${currentWatchingTotal}人正在看")
        val suffix = parts.joinToString(" · ")
        ctrl.textSubTitle.text = if (currentUpName.isNotEmpty() && suffix.isNotEmpty()) {
            " · $suffix"
        } else {
            suffix
        }
        ctrl.updateTopMetadataFocusChain()
    }

    private fun updatePlayerMetadata() {
        val ctrl = playerView.controller
        val detail = currentVideoDetail
        val viewInfo = detail?.view
        if (isLive || viewInfo == null) {
            ctrl.viewStatsRow.visibility = View.GONE
            ctrl.scrollVideoTags.visibility = View.GONE
            ctrl.viewVideoTags.removeAllViews()
            ctrl.textVideoDesc.visibility = View.GONE
            ctrl.updateTopMetadataFocusChain()
            return
        }

        val ctx = context ?: return
        val dp = resources.displayMetrics.density
        val focusColor = ThemePalette.focusHighlightColor(ctx)
        val accentColor = ThemePalette.accentTextColor(ctx)

        currentLiked = false
        currentCoined = false
        currentCollected = false
        viewInfo.stat?.let { st ->
            currentLikeCount = st.like
            currentCoinCount = st.coin
            currentFavoriteCount = st.favorite
            currentShareCount = st.share
        }

        val iconSize = (18f * dp).toInt()
        val iconPad = (6f * dp).toInt()
        fun applyStatIconAndText(btn: TextView, iconRes: Int, count: Long, active: Boolean) {
            val tint = if (active) accentColor else Color.parseColor("#E6FFFFFF")
            val rawDrawable = ContextCompat.getDrawable(ctx, iconRes)?.mutate()
            if (rawDrawable != null) {
                val wrapped = DrawableCompat.wrap(rawDrawable)
                DrawableCompat.setTint(wrapped, tint)
                wrapped.setBounds(0, 0, iconSize, iconSize)
                btn.setCompoundDrawablesRelative(wrapped, null, null, null)
                btn.compoundDrawablePadding = iconPad
            }
            btn.gravity = Gravity.CENTER_VERTICAL
            btn.text = VideoGridAdapter.formatCount(count)
            btn.setTextColor(tint)
        }

        fun refreshStatButtons() {
            if (!isAdded) return
            applyStatIconAndText(ctrl.buttonStatLike, R.drawable.icon_like, currentLikeCount, currentLiked)
            applyStatIconAndText(ctrl.buttonStatCoin, R.drawable.icon_coin, currentCoinCount, currentCoined)
            applyStatIconAndText(ctrl.buttonStatFavorite, R.drawable.icon_favorite, currentFavoriteCount, currentCollected)
            applyStatIconAndText(ctrl.buttonStatShare, R.drawable.icon_share, currentShareCount, false)
        }

        fun styleStatButton(btn: TextView, onClick: () -> Unit) {
            val normalBg = ColorDrawable(Color.TRANSPARENT)
            val focusBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 10f * dp
            }
            btn.background = if (btn.hasFocus()) focusBg else normalBg
            btn.setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
                if (hasFocus) ctrl.resetAutoHide()
            }
            btn.setOnClickListener {
                ctrl.resetAutoHide()
                onClick()
            }
        }

        val aidArg = currentAid.takeIf { it > 0L }
        val bvidArg = currentBvid.takeIf { it.isNotEmpty() }

        styleStatButton(ctrl.buttonStatLike) {
            if (!appState.isLogin) {
                Toast.makeText(ctx, "请先登录", Toast.LENGTH_SHORT).show()
                return@styleStatButton
            }
            val op = if (currentLiked) 2 else 1
            networkManager.like(aidArg, bvidArg, op, object : NetResultCallback<BaseResponse<Int>> {
                override fun onResponse(response: BaseResponse<Int>?) {
                    if (!isAdded) return
                    if (response?.code == 0) {
                        currentLiked = (op == 1)
                        currentLikeCount = (currentLikeCount + if (currentLiked) 1 else -1).coerceAtLeast(0L)
                        refreshStatButtons()
                        Toast.makeText(ctx, if (currentLiked) "已点赞" else "已取消点赞", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, response?.message ?: "点赞失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isAdded) Toast.makeText(ctx, "点赞失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        styleStatButton(ctrl.buttonStatCoin) {
            if (!appState.isLogin) {
                Toast.makeText(ctx, "请先登录", Toast.LENGTH_SHORT).show()
                return@styleStatButton
            }
            val coinNum = appPrefs.defaultCoinCount
            networkManager.giveCoin(aidArg, bvidArg, coinNum, object : NetResultCallback<BaseResponse<GiveCoinResultModel>> {
                override fun onResponse(response: BaseResponse<GiveCoinResultModel>?) {
                    if (!isAdded) return
                    if (response?.code == 0) {
                        currentCoined = true
                        currentCoinCount += coinNum
                        refreshStatButtons()
                        Toast.makeText(ctx, "投币成功 (+$coinNum)", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, response?.message ?: "投币失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isAdded) Toast.makeText(ctx, "投币失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        fun performFavoriteWithFolder(folderId: String) {
            if (currentAid <= 0L) return
            val add = !currentCollected
            networkManager.collection(currentAid, add, folderId, object : NetResultCallback<BaseResponse<CollectionResultModel>> {
                override fun onResponse(response: BaseResponse<CollectionResultModel>?) {
                    if (!isAdded) return
                    if (response?.code == 0) {
                        currentCollected = add
                        currentFavoriteCount = (currentFavoriteCount + if (add) 1 else -1).coerceAtLeast(0L)
                        refreshStatButtons()
                        Toast.makeText(ctx, if (add) "已收藏到默认收藏夹" else "已取消收藏", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, response?.message ?: "收藏失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isAdded) Toast.makeText(ctx, "收藏失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        styleStatButton(ctrl.buttonStatFavorite) {
            if (!appState.isLogin) {
                Toast.makeText(ctx, "请先登录", Toast.LENGTH_SHORT).show()
                return@styleStatButton
            }
            val cachedFid = appState.defaultFavoriteId.takeIf { it > 0L }?.toString()
            if (!cachedFid.isNullOrEmpty()) {
                performFavoriteWithFolder(cachedFid)
            } else if (appState.userMid > 0L) {
                networkManager.getFavoriteFolders(appState.userMid, object : NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> {
                    override fun onResponse(response: BaseResponse<FavoriteFoldersWrapper>?) {
                        if (!isAdded) return
                        val firstId = response?.data?.list?.firstOrNull()?.id ?: 0L
                        if (firstId > 0L) {
                            appState.defaultFavoriteId = firstId
                            performFavoriteWithFolder(firstId.toString())
                        } else {
                            Toast.makeText(ctx, "未找到默认收藏夹", Toast.LENGTH_SHORT).show()
                        }
                    }

                    override fun onFailure(th: Throwable?) {
                        if (isAdded) Toast.makeText(ctx, "获取收藏夹失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                    }
                })
            }
        }

        styleStatButton(ctrl.buttonStatShare) {
            ctrl.resetAutoHide(60_000L)
            showShareQrDialog()
        }

        refreshStatButtons()

        if (appState.isLogin) {
            networkManager.hasLike(aidArg, bvidArg, object : NetResultCallback<BaseResponse<Int>> {
                override fun onResponse(response: BaseResponse<Int>?) {
                    currentLiked = (response?.data ?: 0) == 1
                    refreshStatButtons()
                }
                override fun onFailure(th: Throwable?) {}
            })
            networkManager.hasGiveCoin(aidArg, bvidArg, object : NetResultCallback<BaseResponse<CheckGiveCoinModel>> {
                override fun onResponse(response: BaseResponse<CheckGiveCoinModel>?) {
                    currentCoined = (response?.data?.multiply ?: 0) > 0
                    refreshStatButtons()
                }
                override fun onFailure(th: Throwable?) {}
            })
        }

        val origFileName = (viewInfo.pages
            ?.firstOrNull { it.cid == currentCid }?.part?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: viewInfo.pages?.firstOrNull()?.part?.trim()?.takeIf { it.isNotEmpty() })
            ?.takeIf { it != currentTitle.trim() && it != viewInfo.title.orEmpty().trim() }
        if (!origFileName.isNullOrEmpty()) {
            ctrl.textOrigFilename.text = "|   原始名: $origFileName"
            ctrl.textOrigFilename.visibility = View.VISIBLE
        } else {
            ctrl.textOrigFilename.visibility = View.GONE
        }
        ctrl.viewStatsRow.visibility = View.VISIBLE

        val tagNames = detail.tag.orEmpty()
            .mapNotNull { it.tag_name?.trim()?.trim('#')?.trim()?.takeIf { name -> name.isNotEmpty() } }
            .distinct()
        ctrl.viewVideoTags.removeAllViews()
        if (tagNames.isNotEmpty()) {
            tagNames.forEach { tagName ->
                val normalBg = GradientDrawable().apply {
                    setColor(Color.parseColor("#38FFFFFF"))
                    cornerRadius = 14f * dp
                    setStroke((1f * dp).toInt().coerceAtLeast(1), Color.parseColor("#44FFFFFF"))
                }
                val focusBg = GradientDrawable().apply {
                    setColor(focusColor)
                    cornerRadius = 14f * dp
                }
                val chip = TextView(ctx).apply {
                    id = View.generateViewId()
                    text = tagName
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    isFocusable = true
                    isClickable = true
                    maxLines = 1
                    background = normalBg
                    setPadding((12f * dp).toInt(), (4f * dp).toInt(), (12f * dp).toInt(), (4f * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = (8f * dp).toInt()
                    }
                    setOnFocusChangeListener { v, hasFocus ->
                        v.background = if (hasFocus) focusBg else normalBg
                        if (hasFocus) ctrl.resetAutoHide()
                    }
                    setOnClickListener {
                        ctrl.hide()
                        (activity as? MainActivity)?.openSearch(tagName)
                    }
                }
                ctrl.viewVideoTags.addView(chip)
            }
            ctrl.scrollVideoTags.visibility = View.VISIBLE
        } else {
            ctrl.scrollVideoTags.visibility = View.GONE
        }

        val mentions = mutableListOf<Pair<String, String>>()
        val seenMentionMids = hashSetOf<String>()
        val descV2 = viewInfo.desc_v2.orEmpty()
        val formattedFullDesc: CharSequence = if (descV2.isNotEmpty()) {
            val ssb = SpannableStringBuilder()
            descV2.forEach { seg ->
                val raw = seg.raw_text.orEmpty().replace("\r", "")
                if (seg.type == 2 && seg.biz_id > 0L) {
                    val cleanName = raw.trim().removePrefix("@").ifEmpty { "UID ${seg.biz_id}" }
                    val midStr = seg.biz_id.toString()
                    if (seenMentionMids.add(midStr)) {
                        mentions.add(midStr to cleanName)
                    }
                    val start = ssb.length
                    ssb.append("@").append(cleanName).append(" ")
                    val end = ssb.length - 1
                    ssb.setSpan(ForegroundColorSpan(accentColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else {
                    ssb.append(raw)
                }
            }
            ssb.trim()
        } else {
            viewInfo.desc.orEmpty().replace("\r", "").trim()
        }
        val rawDescPlain = formattedFullDesc.toString().trim()
        val compactDesc = rawDescPlain.replace(Regex("\\s*\n+\\s*"), "  ").trim()
        if (compactDesc.isNotEmpty() && compactDesc != "-") {
            val isLong = rawDescPlain.length > 55 || rawDescPlain.contains('\n')
            ctrl.textVideoDesc.text = when {
                mentions.isNotEmpty() -> "简介 (点击展开 / @${mentions.first().second}): $compactDesc"
                isLong -> "简介 (点击查看完整): $compactDesc"
                else -> "简介: $compactDesc"
            }
            val descNormalBg = ColorDrawable(Color.TRANSPARENT)
            val descFocusBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 8f * dp
            }
            ctrl.textVideoDesc.background = descNormalBg
            ctrl.textVideoDesc.setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) descFocusBg else descNormalBg
                if (hasFocus) ctrl.resetAutoHide()
            }
            ctrl.textVideoDesc.setOnClickListener {
                ctrl.resetAutoHide(60_000L)
                val hint = if (mentions.isNotEmpty()) {
                    "上键滚动简介 · 左右选 @UP主 · 确认打开个人卡片"
                } else {
                    "遥控器上下键滚动 · 确认/返回键关闭"
                }
                TvDialogs.showScrollableText(
                    context = ctx,
                    title = "视频简介",
                    body = formattedFullDesc,
                    hintText = hint,
                    mentions = mentions,
                    onMentionClick = if (mentions.isNotEmpty()) {
                        { mid, name ->
                            ctrl.hide()
                            openOwnerVideosDialog(targetMid = mid, targetName = name, targetFace = "")
                        }
                    } else null
                )
            }
            ctrl.textVideoDesc.visibility = View.VISIBLE
        } else {
            ctrl.textVideoDesc.visibility = View.GONE
            ctrl.textVideoDesc.setOnClickListener(null)
        }

        ctrl.updateTopMetadataFocusChain()
    }

    private fun showShareQrDialog() {
        val ctx = context ?: return
        val shareUrl = when {
            currentBvid.isNotEmpty() -> "https://www.bilibili.com/video/$currentBvid"
            currentAid > 0L -> "https://www.bilibili.com/video/av$currentAid"
            else -> return
        }
        val dp = resources.displayMetrics.density
        val dialog = TvDialogs.createDialog(ctx)
        val panel = TvDialogs.createPanel(ctx, cornerRadiusDp = 16f, padHDp = 28f, padVDp = 22f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        panel.addView(TextView(ctx).apply {
            text = "分享 / 扫码观看"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (14f * dp).toInt())
        })
        val qrSize = (220f * dp).toInt()
        val qrBitmap = runCatching {
            val matrix = MultiFormatWriter().encode(shareUrl, BarcodeFormat.QR_CODE, qrSize, qrSize)
            Bitmap.createBitmap(qrSize, qrSize, Bitmap.Config.RGB_565).apply {
                for (x in 0 until qrSize) {
                    for (y in 0 until qrSize) {
                        setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
                    }
                }
            }
        }.getOrNull()
        if (qrBitmap != null) {
            panel.addView(ImageView(ctx).apply {
                setImageBitmap(qrBitmap)
                setPadding((10f * dp).toInt(), (10f * dp).toInt(), (10f * dp).toInt(), (10f * dp).toInt())
                setBackgroundColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(qrSize + (20f * dp).toInt(), qrSize + (20f * dp).toInt()).apply {
                    bottomMargin = (14f * dp).toInt()
                }
            })
        }
        panel.addView(TextView(ctx).apply {
            text = shareUrl
            textSize = 14f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (16f * dp).toInt())
        })
        val closeBtn = TvDialogs.makeActionButton(
            context = ctx,
            label = "关闭",
            normalColor = ThemePalette.focusHighlightColor(ctx),
            focusColor = ThemePalette.focusHighlightColor(ctx),
            padHDp = 32f,
            padVDp = 10f
        ) { dialog.dismiss() }
        panel.addView(closeBtn)
        TvDialogs.showWithWidthRatio(dialog, panel, widthRatio = 0.42f, minWidthDp = 420f)
        closeBtn.requestFocus()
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
                            appPrefs.showHighEnergyProgress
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
        danmakuController?.seekTo(clamped)
        refreshCastStateSnapshot()
    }

    fun castSetSpeed(speed: Float) {
        selectedSpeed = speed
        exoPlayer?.setPlaybackParameters(PlaybackParameters(speed))
        danmakuController?.setPlaybackSpeed(speed)
        danmakuController?.refreshConfig(speedChanged = true)
        if (::playerView.isInitialized) {
            playerView.controller.updateSpeedButton(speed)
        }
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
            danmakuEnabled = danmakuController?.isEnabled ?: appPrefs.dmSwitch,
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
        danmakuController?.setPlaybackSpeed(selectedSpeed)
        val resumeMs = pendingResumeMs
        if (resumeMs > 0L) {
            pendingResumeMs = 0L
            player.seekTo(resumeMs)
            danmakuController?.seekTo(resumeMs)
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
            relatedCards = relatedCards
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
            val act = activity as? tv.bbll.revive.ui.MainActivity ?: return false
            Toast.makeText(requireContext(), "即将播放推荐: ${action.title}", Toast.LENGTH_SHORT).show()
            parentFragmentManager.popBackStack()
            act.openVideoPlayer(
                bvid = action.bvid,
                aid = action.aid,
                cid = action.cid,
                title = action.title,
                upName = action.upName,
                bypassDetail = true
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
                danmakuController?.connectLiveDanmaku(roomId)
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded) return
                playerView.showError("获取直播流失败: ${th?.message}")
            }
        })
    }

    private fun reportProgress(seconds: Long, force: Boolean = false) {
        if (isLive || !appState.isLogin) return
        if ((currentAid <= 0L && currentBvid.isEmpty()) || currentCid <= 0L) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastHeartbeatElapsedMs < 2500L) return
        lastHeartbeatElapsedMs = now
        val vm = VideoModel().apply {
            aid = currentAid
            bvid = currentBvid
            cid = currentCid
            epid = currentEpId
            sid = currentSeasonId
            title = currentTitle
        }
        val posSec = seconds.coerceAtLeast(0L)
        networkManager.playHeartbeat(vm, appState.userMid, posSec, 0, playStartTsSec, 0, object : NetResultCallback<BaseResponse<String>> {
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
        if (commentsController?.isVisible() == true) {
            return if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                commentsController?.handleBackKey() == true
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
                    ctrl.show(preferTopMetadata = false)
                    true
                } else if (!isLive && !appPrefs.simpleKeyPress) {
                    val focused = activity?.currentFocus
                    if (focused != null && ctrl.isBottomControlButton(focused)) {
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
                    ctrl.show(preferTopMetadata = true)
                    true
                } else false
            }
            KeyEvent.KEYCODE_MENU -> {
                if (ctrl.isControllerVisible()) ctrl.hide()
                if (isLive) settingsMenuController?.openLiveQualityMenu() else settingsMenuController?.openMainMenu()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    triggerSmoothSeek(-appPrefs.seekIntervalSec)
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    triggerSmoothSeek(appPrefs.seekIntervalSec)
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
        seekHudOverlay?.show(deltaSec > 0, pendingSeekDeltaSec, target, dur)

        handler.removeCallbacks(hideSeekHudRunnable)
        handler.removeCallbacks(commitSeekRunnable)
        handler.postDelayed(commitSeekRunnable, 420L)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        cachedCastState = CastPlaybackState(status = CastPlaybackState.STATUS_STOPPED)
        handler.removeCallbacksAndMessages(null)
        exoPlayer?.let {
            if (!isLive && it.currentPosition >= 1000L) {
                reportProgress(it.currentPosition / 1000L, force = true)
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
        seekHudOverlay = null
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
