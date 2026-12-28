package tv.bbll.revive.ui.fragment

import tv.bbll.revive.util.FormatUtils

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.dialog.VideoActionDialog
import tv.bbll.revive.ui.player.EpisodeTreeBuilder
import tv.bbll.revive.ui.player.VideoCidResolver
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.VideoStaffHelper

/**
 * Optional TV video detail page shown before entering [tv.bbll.revive.ui.player.VideoPlayerFragment]
 * when the `showVideoDetail` preference is enabled.
 */
class VideoDetailFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    private var bvid: String = ""
    private var aid: Long = 0L
    private var cid: Long = 0L
    private var title: String = ""
    private var upName: String = ""
    private var upMid: String = ""
    private var upFace: String = ""
    private var staffList: List<VideoStaffHelper.StaffEntry> = emptyList()
    private var resumeSec: Long = 0L

    private var videoDetail: VideoDetailModel? = null

    private lateinit var coverView: ImageView
    private lateinit var titleView: TextView
    private lateinit var staffView: TextView
    private lateinit var statsView: TextView
    private lateinit var descView: TextView
    private lateinit var playButton: TextView
    private lateinit var upButton: TextView
    private lateinit var actionButton: TextView
    private lateinit var episodeButton: TextView
    private lateinit var relatedHeader: TextView
    private lateinit var relatedRecycler: RecyclerView
    private lateinit var relatedAdapter: VideoGridAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density

        val scroll = ScrollView(ctx).apply {
            ThemePalette.applyPageBackground(this)
            isFillViewport = true
            isClickable = true
            isFocusable = false
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val padH = (44f * dp).toInt()
            val padV = (32f * dp).toInt()
            setPadding(padH, padV, padH, padV)
        }

        // Hero row: cover on the left, metadata & actions on the right
        val heroRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val coverW = (360f * dp).toInt()
        val coverH = (202f * dp).toInt()
        val coverFrame = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(coverW, coverH).apply {
                marginEnd = (28f * dp).toInt()
            }
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1F2330"))
                cornerRadius = 12f * dp
            }
            clipToOutline = true
        }
        coverView = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        coverFrame.addView(coverView)
        heroRow.addView(coverFrame)

        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        titleView = TextView(ctx).apply {
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        infoCol.addView(titleView)

        staffView = TextView(ctx).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#E6FFFFFF"))
            setPadding(0, (8f * dp).toInt(), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        infoCol.addView(staffView)

        statsView = TextView(ctx).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#AABBCC"))
            setPadding(0, (10f * dp).toInt(), 0, (10f * dp).toInt())
        }
        infoCol.addView(statsView)

        descView = TextView(ctx).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(4f * dp, 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (18f * dp).toInt()
            }
        }
        infoCol.addView(descView)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        playButton = buildActionButton("▶ 立即播放", isPrimary = true, dp = dp) {
            launchDirectPlay(bvid, aid, cid, title, upName, resumeSec)
        }
        upButton = buildActionButton("UP 主", isPrimary = false, dp = dp) {
            if (staffList.size > 1) {
                val labels = staffList.map { it.pickerLabel() }
                TvDialogs.showOptionList(requireContext(), "选择合作 UP 主", labels, 0) { idx ->
                    val member = staffList.getOrNull(idx) ?: return@showOptionList
                    (activity as? MainActivity)?.openUpSpace(member.mid, member.name, member.face)
                }
            } else if (upMid.isNotEmpty()) {
                (activity as? MainActivity)?.openUpSpace(upMid, upName, upFace)
            } else {
                Toast.makeText(requireContext(), "正在获取 UP 主信息", Toast.LENGTH_SHORT).show()
            }
        }
        actionButton = buildActionButton("三连 / 收藏", isPrimary = false, dp = dp) {
            VideoActionDialog(requireContext(), networkManager, appState, aid, bvid).show()
        }
        episodeButton = buildActionButton("选集", isPrimary = false, dp = dp) {
            openEpisodePicker()
        }.apply {
            visibility = View.GONE
        }

        btnRow.addView(playButton)
        btnRow.addView(upButton)
        btnRow.addView(actionButton)
        btnRow.addView(episodeButton)
        infoCol.addView(btnRow)

        heroRow.addView(infoCol)
        root.addView(heroRow)

        // Related videos section
        relatedHeader = TextView(ctx).apply {
            text = "相关推荐"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, (28f * dp).toInt(), 0, (12f * dp).toInt())
            visibility = View.GONE
        }
        root.addView(relatedHeader)

        val cardWidth = (resources.displayMetrics.widthPixels * 0.22f).toInt()
        relatedAdapter = VideoGridAdapter(itemWidthPx = cardWidth) { item ->
            (activity as? MainActivity)?.openVideoPlayer(
                bvid = item.bvid,
                aid = item.aid,
                cid = item.cid,
                title = item.title,
                upName = item.upName
            )
        }
        relatedRecycler = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
            adapter = relatedAdapter
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(relatedRecycler)

        scroll.addView(root)
        return scroll
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val args = arguments
        bvid = args?.getString(ARG_BVID).orEmpty()
        aid = args?.getLong(ARG_AID, 0L) ?: 0L
        cid = args?.getLong(ARG_CID, 0L) ?: 0L
        title = args?.getString(ARG_TITLE).orEmpty()
        upName = args?.getString(ARG_UP_NAME).orEmpty()
        resumeSec = args?.getLong(ARG_RESUME_SEC, 0L) ?: 0L

        titleView.text = title.ifEmpty { "加载中..." }
        statsView.text = if (upName.isNotEmpty()) "UP: $upName" else "正在获取视频详情..."
        if (upName.isNotEmpty()) {
            upButton.text = "UP: $upName"
        }
        playButton.post { playButton.requestFocus() }

        loadVideoDetail()
    }

    private fun buildActionButton(
        label: String,
        isPrimary: Boolean,
        dp: Float,
        onClick: () -> Unit
    ): TextView {
        val ctx = requireContext()
        val normalColor = if (isPrimary) ThemePalette.activeHighlightColor(ctx) else Color.parseColor("#2A2E3D")
        val focusColor = ThemePalette.focusHighlightColor(ctx)
        val normalBg = GradientDrawable().apply {
            setColor(normalColor)
            cornerRadius = 8f * dp
        }
        val focusBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 8f * dp
        }
        return TextView(requireContext()).apply {
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            background = normalBg
            setPadding((20f * dp).toInt(), (10f * dp).toInt(), (20f * dp).toInt(), (10f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (12f * dp).toInt()
            }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
                v.animate().scaleX(if (hasFocus) 1.05f else 1f).scaleY(if (hasFocus) 1.05f else 1f).setDuration(100L).start()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun loadVideoDetail() {
        networkManager.getVideoDetail(
            aid.takeIf { it > 0L },
            bvid.takeIf { it.isNotEmpty() },
            object : NetResultCallback<BaseResponse<VideoDetailModel>> {
                override fun onResponse(response: BaseResponse<VideoDetailModel>?) {
                    if (!isAdded) return
                    val data = response?.data ?: return
                    videoDetail = data
                    bindDetail(data)
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    statsView.text = "详情加载失败，可直接点击立即播放"
                }
            }
        )
    }

    private fun bindDetail(detail: VideoDetailModel) {
        val v = detail.view ?: return
        if (bvid.isEmpty()) bvid = v.bvid.orEmpty()
        if (aid <= 0L) aid = v.aid
        val cidResolution = VideoCidResolver.resolve(cid, v)
        if (cidResolution.cid > 0L) {
            cid = cidResolution.cid
        }
        if (cidResolution.wasStale) {
            AppLog.w("VideoDetail", "Stale CID detected: ${cidResolution.staleCid} -> $cid (bvid=$bvid)")
            Toast.makeText(requireContext(), VideoCidResolver.STALE_CID_TOAST, Toast.LENGTH_LONG).show()
        }
        if (!v.title.isNullOrEmpty()) {
            title = v.title
            titleView.text = title
        }
        v.owner?.let { owner ->
            if (!owner.name.isNullOrEmpty()) upName = owner.name
            if (!owner.mid.isNullOrEmpty()) upMid = owner.mid
            if (!owner.face.isNullOrEmpty()) upFace = owner.face
        }
        staffList = VideoStaffHelper.resolveStaff(v)
        if (staffList.size > 1) {
            upButton.text = "合作 UP (${staffList.size}人)"
            staffView.text = "合作 UP：${VideoStaffHelper.formatSummary(staffList)}"
            staffView.visibility = View.VISIBLE
        } else {
            upButton.text = "UP: ${upName.ifEmpty { "空间" }}"
            staffView.visibility = View.GONE
        }

        val pic = ImageUrlUtils.videoThumb(requireContext(), v.pic).url
        if (pic.isNotEmpty()) {
            Glide.with(this)
                .load(pic)
                .into(coverView)
        }

        val statParts = mutableListOf<String>()
        v.stat?.let { st ->
            if (st.view > 0) statParts.add("${FormatUtils.formatCount(st.view.toLong())} 播放")
            if (st.danmaku > 0) statParts.add("${FormatUtils.formatCount(st.danmaku.toLong())} 弹幕")
            if (st.like > 0) statParts.add("${FormatUtils.formatCount(st.like.toLong())} 点赞")
        }
        if (v.duration > 0) statParts.add("时长 ${FormatUtils.formatDuration(v.duration.toLong())}")
        val relTime = FormatUtils.formatRelativeTime(if (v.pubdate > 0L) v.pubdate else v.pub_time)
        if (relTime.isNotEmpty()) statParts.add(relTime)
        statsView.text = statParts.joinToString("  ·  ").ifEmpty { "UP: $upName" }

        val desc = v.desc.orEmpty().trim()
        descView.text = desc.ifEmpty { "暂无简介" }

        val pages = v.pages.orEmpty()
        val seasonSections = v.ugc_season?.sections.orEmpty()
        val seasonEpisodeCount = seasonSections.sumOf { it.episodes.orEmpty().size }
        val totalEpisodes = maxOf(seasonEpisodeCount, pages.size)
        if (totalEpisodes > 1) {
            episodeButton.visibility = View.VISIBLE
            episodeButton.text = "选集 ($totalEpisodes)"
        }

        val related = detail.related.orEmpty()
        if (related.isNotEmpty()) {
            relatedHeader.visibility = View.VISIBLE
            relatedAdapter.submitList(related.map { MediaCardMapper.fromVideo(it) })
        }
    }

    private fun openEpisodePicker() {
        val v = videoDetail?.view ?: return
        EpisodeTreeBuilder.showPickerDialog(
            context = requireContext(),
            detail = v,
            currentAid = aid,
            currentBvid = bvid,
            currentCid = cid,
            currentTitle = title,
            networkManager = networkManager,
            isHostAlive = { isAdded }
        ) { ep ->
            val targetAid = if (ep.aid > 0L) ep.aid else aid
            val targetBvid = ep.bvid.ifEmpty { bvid }
            val targetTitle = if (targetAid == aid && ep.label.startsWith("P")) {
                "$title - ${ep.label}"
            } else {
                ep.label
            }
            launchDirectPlay(
                bvid = targetBvid,
                aid = targetAid,
                cid = ep.cid,
                title = targetTitle,
                upName = upName,
                resumeSec = 0L
            )
        }
    }

    private fun launchDirectPlay(
        bvid: String,
        aid: Long,
        cid: Long,
        title: String,
        upName: String,
        resumeSec: Long
    ) {
        (activity as? MainActivity)?.openVideoPlayer(
            bvid = bvid,
            aid = aid,
            cid = cid,
            title = title,
            upName = upName,
            resumeSec = resumeSec,
            bypassDetail = true
        )
    }

    companion object {
        private const val ARG_BVID = "bvid"
        private const val ARG_AID = "aid"
        private const val ARG_CID = "cid"
        private const val ARG_TITLE = "title"
        private const val ARG_UP_NAME = "up_name"
        private const val ARG_RESUME_SEC = "resume_sec"

        fun newInstance(
            bvid: String,
            aid: Long = 0L,
            cid: Long = 0L,
            title: String = "",
            upName: String = "",
            resumeSec: Long = 0L
        ): VideoDetailFragment = VideoDetailFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_BVID, bvid)
                putLong(ARG_AID, aid)
                putLong(ARG_CID, cid)
                putString(ARG_TITLE, title)
                putString(ARG_UP_NAME, upName)
                putLong(ARG_RESUME_SEC, resumeSec)
            }
        }
    }
}
