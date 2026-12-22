package com.xx.blbl.ui.player

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.widget.LinearLayoutCompat
import androidx.fragment.app.Fragment
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.kuaishou.akdanmaku.DanmakuConfig
import com.kuaishou.akdanmaku.data.DanmakuItemData
import com.kuaishou.akdanmaku.render.SimpleRenderer
import com.kuaishou.akdanmaku.ui.DanmakuPlayer
import com.xx.blbl.AppState
import com.xx.blbl.R
import com.xx.blbl.fix.HighEnergyProgressBridge
import com.xx.blbl.fix.SkipIntroOutroBridge
import com.xx.blbl.model.dm.DmModel
import com.xx.blbl.model.live.LivePlayUrlDataModel
import com.xx.blbl.model.player.DashMediaModel
import com.xx.blbl.model.player.PlayInfoModel
import com.xx.blbl.model.video.VideoModel
import com.xx.blbl.model.video.detail.VideoDetailModel
import com.xx.blbl.model.video.quality.FnvalGenerator
import com.xx.blbl.model.video.quality.VideoQuality
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.chat.WebSocketEcho
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.network.response.ChatRoomWrapper
import com.xx.blbl.ui.dialog.EpisodePickerDialog
import com.xx.blbl.ui.dialog.VideoActionDialog
import com.xx.blbl.ui.view.exoplayer.MyPlayerSettingView
import com.xx.blbl.ui.view.exoplayer.MyPlayerView
import com.xx.blbl.util.PrefUtil
import org.json.JSONObject
import org.koin.android.ext.android.inject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

@OptIn(UnstableApi::class)
class VideoPlayerFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    private lateinit var playerView: MyPlayerView
    private lateinit var debugContainer: View
    private lateinit var debugText: TextView
    private lateinit var bottomProgressBar: ProgressBar

    private var exoPlayer: ExoPlayer? = null
    private var danmakuPlayer: DanmakuPlayer? = null
    private var liveWebSocket: WebSocketEcho? = null

    private var currentBvid: String = ""
    private var currentAid: Long = 0L
    private var currentCid: Long = 0L
    private var currentTitle: String = ""
    private var currentUpName: String = ""
    private var currentUpMid: String = ""
    private var currentUpFace: String = ""
    private var currentVideoDetail: VideoDetailModel? = null
    private var isLive: Boolean = false
    private var liveRoomId: Long = 0L

    private var commentSort: Int = 2 // 2=hot, 0=new
    private var commentPage: Int = 1

    private var currentPlayInfo: PlayInfoModel? = null
    private var selectedQuality: Int = 80 // 1080P default
    private var selectedSpeed: Float = 1.0f
    private var dmEnabled: Boolean = true
    private var repeatMode: Int = 0 // 0=order, 1=loop one, 2=stop after play

    private val handler = Handler(Looper.getMainLooper())
    private val bottomBarTicker = object : Runnable {
        override fun run() {
            val p = exoPlayer
            if (p != null && p.duration > 0) {
                val pct = ((p.currentPosition * 100L) / p.duration).toInt().coerceIn(0, 100)
                bottomProgressBar.progress = pct
            }
            handler.postDelayed(this, 1000L)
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
        dmEnabled = PrefUtil.getBoolean(requireContext(), "dmSwitch", true)
        selectedQuality = PrefUtil.getInt(requireContext(), "defaultQuality", 80)

        val args = arguments
        currentBvid = args?.getString(ARG_BVID).orEmpty()
        currentAid = args?.getLong(ARG_AID, 0L) ?: 0L
        currentCid = args?.getLong(ARG_CID, 0L) ?: 0L
        currentTitle = args?.getString(ARG_TITLE).orEmpty()
        currentUpName = args?.getString(ARG_UP_NAME).orEmpty()
        isLive = args?.getBoolean(ARG_IS_LIVE, false) ?: false
        liveRoomId = args?.getLong(ARG_LIVE_ROOM_ID, 0L) ?: 0L

        playerView.controller.textTitle.text = currentTitle
        playerView.controller.textSubTitle.text = currentUpName

        initPlayer()
        initDanmaku()
        initControls()

        if (isLive && liveRoomId > 0L) {
            loadLiveStream(liveRoomId)
        } else if (currentCid > 0L) {
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            // Also fetch video detail in background for episodes, UP mid, and triple action
            loadVideoDetail(autoPlayIfMissingCid = false)
        } else if (currentBvid.isNotEmpty() || currentAid > 0L) {
            loadVideoDetail(autoPlayIfMissingCid = true)
        }
    }

    private fun initPlayer() {
        val player = ExoPlayer.Builder(requireContext()).build()
        exoPlayer = player
        playerView.player = player
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playerView.showError("播放失败: ${error.errorCodeName}")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    if (dmEnabled) danmakuPlayer?.start()
                    danmakuPlayer?.seekTo(player.currentPosition)
                } else {
                    danmakuPlayer?.pause()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !isLive) {
                    reportProgress(player.duration / 1000L)
                }
            }
        })
        handler.post(bottomBarTicker)
    }

    private fun initDanmaku() {
        val dmPlayer = DanmakuPlayer(SimpleRenderer())
        dmPlayer.bindView(playerView.danmakuView)
        val config = DanmakuConfig(
            visibility = dmEnabled,
            textSizeScale = PrefUtil.getFloat(requireContext(), "dmTextScale", 1.0f)
        )
        dmPlayer.updateConfig(config)
        danmakuPlayer = dmPlayer
    }

    private fun initControls() {
        val ctrl = playerView.controller
        ctrl.buttonDmSwitch.setImageResource(if (dmEnabled) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable)
        ctrl.buttonDmSwitch.setOnClickListener {
            dmEnabled = !dmEnabled
            PrefUtil.putBoolean(requireContext(), "dmSwitch", dmEnabled)
            ctrl.buttonDmSwitch.setImageResource(if (dmEnabled) R.drawable.icon_dm_enable else R.drawable.icon_dm_disable)
            danmakuPlayer?.updateConfig(DanmakuConfig(visibility = dmEnabled))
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
                (activity as? com.xx.blbl.ui.MainActivity)?.openUpSpace(currentUpMid, currentUpName, currentUpFace)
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
            view?.findViewById<View>(R.id.view_comments_panel)?.visibility = View.GONE
        }
        view?.findViewById<View>(R.id.button_comment_hot)?.setOnClickListener {
            commentSort = 2
            commentPage = 1
            loadComments()
        }
        view?.findViewById<View>(R.id.button_comment_new)?.setOnClickListener {
            commentSort = 0
            commentPage = 1
            loadComments()
        }
        view?.findViewById<View>(R.id.button_comment_prev_page)?.setOnClickListener {
            if (commentPage > 1) {
                commentPage--
                loadComments()
            }
        }
        view?.findViewById<View>(R.id.button_comment_next_page)?.setOnClickListener {
            commentPage++
            loadComments()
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
        val episodes = mutableListOf<EpisodePickerDialog.EpisodeItem>()
        val pages = detail?.pages.orEmpty()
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
        val sections = detail?.ugc_season?.sections.orEmpty()
        if (episodes.isEmpty() && sections.isNotEmpty()) {
            sections.forEach { sec ->
                sec.episodes.orEmpty().forEachIndexed { idx, ep ->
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
            currentAid = ep.aid
            currentBvid = ep.bvid
            currentCid = ep.cid
            currentTitle = ep.label
            playerView.controller.textTitle.text = currentTitle
            loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
        }.show()
    }

    private fun openCommentsPanel() {
        val panel = view?.findViewById<View>(R.id.view_comments_panel) ?: return
        panel.setBackgroundColor(Color.parseColor("#E614161E"))
        panel.visibility = View.VISIBLE
        commentPage = 1
        view?.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        loadComments()
    }

    private fun loadComments() {
        val root = view ?: return
        val listLayout = root.findViewById<LinearLayoutCompat>(R.id.view_comments_list) ?: return
        val pager = root.findViewById<View>(R.id.view_comments_pager)
        val pageInfo = root.findViewById<TextView>(R.id.text_comment_page_info)
        val oid = currentAid
        if (oid <= 0L) {
            listLayout.removeAllViews()
            listLayout.addView(makeCommentMessage("正在加载视频信息，请稍后重试..."))
            return
        }
        listLayout.removeAllViews()
        listLayout.addView(makeCommentMessage("正在加载评论..."))
        val urlStr = "https://api.bilibili.com/x/v2/reply?type=1&oid=$oid&sort=$commentSort&pn=$commentPage&ps=20"
        Thread {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://www.bilibili.com")
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val data = JSONObject(body).optJSONObject("data")
                val replies = data?.optJSONArray("replies")
                val totalCount = data?.optJSONObject("page")?.optInt("count", 0) ?: 0
                val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)
                val parsed = mutableListOf<Triple<String, Int, String>>()
                if (replies != null) {
                    for (i in 0 until replies.length()) {
                        val r = replies.optJSONObject(i) ?: continue
                        val author = r.optJSONObject("member")?.optString("uname").orEmpty()
                        val likes = r.optInt("like", 0)
                        val msg = r.optJSONObject("content")?.optString("message").orEmpty()
                        if (msg.isNotEmpty()) {
                            parsed.add(Triple(author, likes, msg))
                        }
                    }
                }
                handler.post {
                    if (!isAdded) return@post
                    listLayout.removeAllViews()
                    if (parsed.isEmpty()) {
                        listLayout.addView(makeCommentMessage("暂无评论"))
                    } else {
                        parsed.forEach { (author, likes, msg) ->
                            val card = LinearLayout(requireContext()).apply {
                                orientation = LinearLayout.VERTICAL
                                setPadding(18, 14, 18, 14)
                                isFocusable = true
                                setBackgroundResource(R.drawable.cell_background)
                                layoutParams = LinearLayoutCompat.LayoutParams(
                                    LinearLayoutCompat.LayoutParams.MATCH_PARENT,
                                    LinearLayoutCompat.LayoutParams.WRAP_CONTENT
                                ).apply { setMargins(0, 6, 0, 6) }
                            }
                            val headerTv = TextView(requireContext()).apply {
                                text = "$author  ·  👍 $likes"
                                textSize = 14f
                                setTextColor(Color.parseColor("#FFFB7299"))
                            }
                            val msgTv = TextView(requireContext()).apply {
                                text = msg
                                textSize = 16f
                                setTextColor(Color.WHITE)
                                setPadding(0, 6, 0, 0)
                            }
                            card.addView(headerTv)
                            card.addView(msgTv)
                            listLayout.addView(card)
                        }
                    }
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

    private fun makeCommentMessage(text: String): TextView = TextView(requireContext()).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.parseColor("#CCFFFFFF"))
        setPadding(16, 24, 16, 24)
    }

    private fun toggleRelatedVideos() {
        val relatedContainer = view?.findViewById<View>(R.id.view_related) ?: return
        if (relatedContainer.visibility == View.VISIBLE) {
            relatedContainer.visibility = View.GONE
            return
        }
        relatedContainer.visibility = View.VISIBLE
        val rv = view?.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerViewRelated) ?: return
        rv.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(
            requireContext(),
            androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL,
            false
        )
        val cardWidth = (resources.displayMetrics.widthPixels * 0.24f).toInt()
        val relatedAdapter = com.xx.blbl.ui.adapter.VideoGridAdapter(itemWidthPx = cardWidth) { item ->
            relatedContainer.visibility = View.GONE
            (activity as? com.xx.blbl.ui.MainActivity)?.let { act ->
                parentFragmentManager.popBackStack()
                act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            }
        }
        rv.adapter = relatedAdapter
        networkManager.getRelatedVideo(
            currentAid.takeIf { it > 0L },
            currentBvid.takeIf { it.isNotEmpty() },
            object : NetResultCallback<BaseResponse<List<VideoModel>>> {
                override fun onResponse(response: BaseResponse<List<VideoModel>>?) {
                    if (!isAdded) return
                    val cards = response?.data.orEmpty().map { v ->
                        com.xx.blbl.ui.adapter.MediaCardItem(
                            title = v.title.orEmpty(),
                            coverUrl = if (!v.pic.isNullOrEmpty()) v.pic else v.cover.orEmpty(),
                            upName = v.owner?.name.orEmpty(),
                            playCountText = com.xx.blbl.ui.adapter.VideoGridAdapter.formatCount(v.stat?.view ?: 0L),
                            danmakuText = com.xx.blbl.ui.adapter.VideoGridAdapter.formatCount(v.stat?.danmaku ?: 0L),
                            durationText = com.xx.blbl.ui.adapter.VideoGridAdapter.formatDuration(v.duration),
                            bvid = v.bvid.orEmpty(),
                            aid = v.aid,
                            cid = v.cid
                        )
                    }
                    relatedAdapter.submitList(cards, false)
                    rv.post { rv.getChildAt(0)?.requestFocus() }
                }

                override fun onFailure(th: Throwable?) {}
            }
        )
    }

    private fun openPlayerSettings() {
        val opts = mutableListOf<MyPlayerSettingView.Option>()
        opts += MyPlayerSettingView.Option("画质", qualityLabel(selectedQuality)) {
            val qualities = listOf(120 to "4K", 112 to "1080P+", 80 to "1080P", 64 to "720P", 32 to "480P")
            val nextIdx = (qualities.indexOfFirst { it.first == selectedQuality } + 1) % qualities.size
            selectedQuality = qualities[nextIdx].first
            PrefUtil.putInt(requireContext(), "defaultQuality", selectedQuality)
            playerView.settingView.hide()
            if (!isLive && currentCid > 0L) {
                loadVideoPlayUrl(currentAid.takeIf { it > 0L }, currentBvid.takeIf { it.isNotEmpty() }, currentCid)
            }
        }
        opts += MyPlayerSettingView.Option("倍速", "${selectedSpeed}x") {
            val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
            val nextIdx = (speeds.indexOf(selectedSpeed) + 1) % speeds.size
            selectedSpeed = speeds[nextIdx]
            exoPlayer?.setPlaybackParameters(PlaybackParameters(selectedSpeed))
            openPlayerSettings()
        }
        opts += MyPlayerSettingView.Option("弹幕开关", if (dmEnabled) "开" else "关") {
            playerView.controller.buttonDmSwitch.performClick()
            openPlayerSettings()
        }
        val highEnergy = PrefUtil.getBoolean(requireContext(), "showHighEnergyProgress", true)
        opts += MyPlayerSettingView.Option("高能进度条", if (highEnergy) "开" else "关") {
            PrefUtil.putBoolean(requireContext(), "showHighEnergyProgress", !highEnergy)
            openPlayerSettings()
        }
        val skipIntro = PrefUtil.getBoolean(requireContext(), "skipIntroOutro", true)
        opts += MyPlayerSettingView.Option("跳过片头片尾", if (skipIntro) "开" else "关") {
            PrefUtil.putBoolean(requireContext(), "skipIntroOutro", !skipIntro)
            openPlayerSettings()
        }
        playerView.settingView.setOptions(opts)
        playerView.settingView.show()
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
                        playerView.controller.textTitle.text = currentTitle
                        playerView.controller.textSubTitle.text = currentUpName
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

    private fun loadVideoPlayUrl(aid: Long?, bvid: String?, cid: Long) {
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
                    // Attach restored fix/ bridges
                    view?.let { root ->
                        HighEnergyProgressBridge.attach(root, cid)
                        val clips = info.getClip_info_list()
                        if (clips != null) {
                            SkipIntroOutroBridge.attach(root, clips)
                        }
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    playerView.showError("获取播放地址失败: ${th?.message}")
                }
            }
        )
    }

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
            val videoStream: DashMediaModel = dash.video.firstOrNull { it.id == selectedQuality }
                ?: dash.video.first()
            val videoUrl = videoStream.playableURLs().firstOrNull() ?: videoStream.base_url
            val audioStream = dash.audio?.firstOrNull()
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
            debugText.text = "DASH ${videoStream.width}x${videoStream.height} ${videoStream.codecs}"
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
        player.prepare()
        player.playWhenReady = true
    }

    private fun loadDanmaku(cid: Long) {
        networkManager.getDm(cid, object : NetResultCallback<List<DanmakuItemData>> {
            override fun onResponse(list: List<DanmakuItemData>?) {
                if (!isAdded || list.isNullOrEmpty()) return
                danmakuPlayer?.updateData(list)
                if (dmEnabled && exoPlayer?.isPlaying == true) {
                    danmakuPlayer?.start()
                    danmakuPlayer?.seekTo(exoPlayer?.currentPosition ?: 0L)
                }
            }

            override fun onFailure(th: Throwable?) {
                // Non-fatal
            }
        })
    }

    private fun loadLiveStream(roomId: Long) {
        networkManager.getLiveUrl(roomId, 10000, object : NetResultCallback<BaseResponse<LivePlayUrlDataModel>> {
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
                connectLiveDanmaku(roomId)
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded) return
                playerView.showError("获取直播流失败: ${th?.message}")
            }
        })
    }

    private fun connectLiveDanmaku(roomId: Long) {
        networkManager.getLiveChatRoomUrl(roomId, object : NetResultCallback<BaseResponse<ChatRoomWrapper>> {
            override fun onResponse(response: BaseResponse<ChatRoomWrapper>?) {
                if (!isAdded) return
                val data = response?.data ?: return
                val host = data.host_list?.firstOrNull() ?: return
                val wsUrl = "wss://${host.host}:${host.wss_port}/sub"
                liveWebSocket = WebSocketEcho.build(wsUrl, data.token, roomId, appState.userMid).apply {
                    setOnDmListener { dm: DmModel ->
                        if (!isAdded || !dmEnabled) return@setOnDmListener
                        val item = DanmakuItemData(
                            System.nanoTime(),
                            (exoPlayer?.currentPosition ?: 0L) + 100L,
                            dm.content,
                            DanmakuItemData.DANMAKU_MODE_ROLLING,
                            25,
                            dm.color,
                            0, 0, 0, null, 0
                        )
                        danmakuPlayer?.send(item)
                    }
                }
            }

            override fun onFailure(th: Throwable?) {}
        })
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
                val related = view?.findViewById<View>(R.id.view_related)
                if (related?.visibility == View.VISIBLE) {
                    false
                } else if (!ctrl.isControllerVisible()) {
                    ctrl.show()
                    true
                } else {
                    val focused = activity?.currentFocus
                    if (focused != null && focused.id != R.id.exo_progress) {
                        ctrl.hide()
                        toggleRelatedVideos()
                        true
                    } else {
                        false
                    }
                }
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                val related = view?.findViewById<View>(R.id.view_related)
                if (related?.visibility == View.VISIBLE) {
                    related.visibility = View.GONE
                    ctrl.show()
                    true
                } else if (!ctrl.isControllerVisible()) {
                    ctrl.show()
                    true
                } else false
            }
            KeyEvent.KEYCODE_MENU -> {
                if (ctrl.isControllerVisible()) ctrl.hide()
                openPlayerSettings()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    exoPlayer?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) }
                    Toast.makeText(requireContext(), "快退 10 秒", Toast.LENGTH_SHORT).show()
                    true
                } else false
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (!ctrl.isControllerVisible() && !isLive) {
                    exoPlayer?.let {
                        val dur = it.duration.coerceAtLeast(0L)
                        it.seekTo((it.currentPosition + 10_000L).coerceAtMost(dur))
                    }
                    Toast.makeText(requireContext(), "快进 10 秒", Toast.LENGTH_SHORT).show()
                    true
                } else false
            }
            KeyEvent.KEYCODE_BACK -> {
                val related = view?.findViewById<View>(R.id.view_related)
                val comments = view?.findViewById<View>(R.id.view_comments_panel)
                when {
                    related?.visibility == View.VISIBLE -> {
                        related.visibility = View.GONE
                        true
                    }
                    comments?.visibility == View.VISIBLE -> {
                        comments.visibility = View.GONE
                        true
                    }
                    ctrl.isControllerVisible() -> {
                        ctrl.hide()
                        true
                    }
                    else -> false
                }
            }
            else -> false
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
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
    }

    companion object {
        private const val ARG_BVID = "bvid"
        private const val ARG_AID = "aid"
        private const val ARG_CID = "cid"
        private const val ARG_TITLE = "title"
        private const val ARG_UP_NAME = "up_name"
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

        fun forVideo(bvid: String, aid: Long = 0L, cid: Long = 0L, title: String = "", upName: String = ""): VideoPlayerFragment =
            VideoPlayerFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_BVID, bvid)
                    putLong(ARG_AID, aid)
                    putLong(ARG_CID, cid)
                    putString(ARG_TITLE, title)
                    putString(ARG_UP_NAME, upName)
                }
            }

        fun forLive(roomId: Long, title: String, upName: String = ""): VideoPlayerFragment = VideoPlayerFragment().apply {
            arguments = Bundle().apply {
                putBoolean(ARG_IS_LIVE, true)
                putLong(ARG_LIVE_ROOM_ID, roomId)
                putString(ARG_TITLE, title)
                putString(ARG_UP_NAME, upName)
            }
        }
    }
}
