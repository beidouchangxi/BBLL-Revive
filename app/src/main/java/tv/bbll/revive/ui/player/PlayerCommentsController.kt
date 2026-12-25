package tv.bbll.revive.ui.player

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.LinearLayoutCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.LazyHeaders
import com.bumptech.glide.request.RequestOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

/**
 * Self-contained controller for the player's frosted-glass comments panel, thread viewer,
 * long-press comment like, and fullscreen zoomable/pannable image viewer.
 * Backed by [BiliExtApi] coroutines (zero raw Threads / HttpURLConnection).
 */
class PlayerCommentsController(
    private val rootView: View,
    private val context: Context,
    private val scope: CoroutineScope,
    private val extApi: BiliExtApi,
    private val userAgentProvider: () -> String,
    private val aidProvider: () -> Long,
    private val isHostAlive: () -> Boolean,
    private val onPanelClosed: () -> Unit
) {
    private var commentSort: Int = 2 // 2=hot, 0=new
    private var commentPage: Int = 1
    private var activeThreadRoot: CommentEntry? = null
    private var threadPage: Int = 1
    private var loadJob: Job? = null

    init {
        rootView.findViewById<View>(R.id.button_close_comments)?.setOnClickListener {
            close()
        }
        rootView.findViewById<View>(R.id.button_comment_back_thread)?.setOnClickListener {
            exitCommentThread()
        }
        rootView.findViewById<View>(R.id.button_comment_hot)?.setOnClickListener {
            activeThreadRoot = null
            commentSort = 2
            commentPage = 1
            loadComments()
        }
        rootView.findViewById<View>(R.id.button_comment_new)?.setOnClickListener {
            activeThreadRoot = null
            commentSort = 0
            commentPage = 1
            loadComments()
        }
        rootView.findViewById<View>(R.id.button_comment_prev_page)?.setOnClickListener {
            val threadRoot = activeThreadRoot
            if (threadRoot != null) {
                if (threadPage > 1) {
                    threadPage--
                    loadCommentThread(threadRoot)
                }
            } else if (commentPage > 1) {
                commentPage--
                loadComments()
            }
        }
        rootView.findViewById<View>(R.id.button_comment_next_page)?.setOnClickListener {
            val threadRoot = activeThreadRoot
            if (threadRoot != null) {
                threadPage++
                loadCommentThread(threadRoot)
            } else {
                commentPage++
                loadComments()
            }
        }
    }

    fun isVisible(): Boolean =
        rootView.findViewById<View>(R.id.view_comments_panel)?.visibility == View.VISIBLE

    fun open() {
        val panel = rootView.findViewById<View>(R.id.view_comments_panel) ?: return
        val dp = context.resources.displayMetrics.density
        panel.background = GradientDrawable().apply {
            setColor(Color.parseColor("#D9181A22"))
            cornerRadius = 18f * dp
            setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
        }
        (panel.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            val m = (16f * dp).toInt()
            lp.setMargins(m, m, m, m)
            panel.layoutParams = lp
        }
        panel.visibility = View.VISIBLE
        activeThreadRoot = null
        commentPage = 1
        rootView.findViewById<View>(R.id.button_comment_back_thread)?.visibility = View.GONE
        rootView.findViewById<View>(R.id.button_comment_hot)?.visibility = View.VISIBLE
        rootView.findViewById<View>(R.id.button_comment_new)?.visibility = View.VISIBLE
        updateCommentTabStyle()
        panel.post {
            rootView.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        }
        loadComments()
    }

    fun close() {
        activeThreadRoot = null
        loadJob?.cancel()
        rootView.findViewById<View>(R.id.view_comments_panel)?.visibility = View.GONE
    }

    fun handleBackKey(): Boolean {
        if (!isVisible()) return false
        if (activeThreadRoot != null) {
            exitCommentThread()
        } else {
            close()
            onPanelClosed()
        }
        return true
    }

    fun release() {
        loadJob?.cancel()
        loadJob = null
    }

    private fun exitCommentThread() {
        activeThreadRoot = null
        rootView.findViewById<View>(R.id.button_comment_back_thread)?.visibility = View.GONE
        rootView.findViewById<View>(R.id.button_comment_hot)?.visibility = View.VISIBLE
        rootView.findViewById<View>(R.id.button_comment_new)?.visibility = View.VISIBLE
        rootView.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        loadComments()
    }

    private fun updateCommentTabStyle() {
        val hotBtn = rootView.findViewById<TextView>(R.id.button_comment_hot)
        val newBtn = rootView.findViewById<TextView>(R.id.button_comment_new)
        hotBtn?.setTextColor(if (commentSort == 2) Color.WHITE else Color.parseColor("#99FFFFFF"))
        newBtn?.setTextColor(if (commentSort == 0) Color.WHITE else Color.parseColor("#99FFFFFF"))
    }

    private fun loadComments() {
        val listLayout = rootView.findViewById<LinearLayoutCompat>(R.id.view_comments_list) ?: return
        val titleTv = rootView.findViewById<TextView>(R.id.text_comments_title)
        val pager = rootView.findViewById<View>(R.id.view_comments_pager)
        val pageInfo = rootView.findViewById<TextView>(R.id.text_comment_page_info)
        updateCommentTabStyle()
        val oid = aidProvider()
        if (oid <= 0L) {
            listLayout.removeAllViews()
            listLayout.addView(makeCommentMessage("正在加载视频信息，请稍后重试..."))
            return
        }
        listLayout.removeAllViews()
        listLayout.addView(makeCommentMessage("正在加载评论..."))

        loadJob?.cancel()
        loadJob = scope.launch {
            val res = extApi.fetchComments(oid, commentSort, commentPage)
            if (!isHostAlive() || activeThreadRoot != null) return@launch
            if (!res.ok) {
                listLayout.removeAllViews()
                listLayout.addView(makeCommentMessage(res.errorMessage))
                return@launch
            }
            titleTv?.text = "${res.totalCount}条回复"
            renderCommentCards(res.entries, isThreadMode = false, topAnchorId = R.id.button_comment_hot)
            rootView.findViewById<ScrollView>(R.id.scroll_comments)?.scrollTo(0, 0)
            pager?.visibility = View.VISIBLE
            pageInfo?.text = "$commentPage / ${res.totalPages}"
        }
    }

    private fun loadCommentThread(rootComment: CommentEntry) {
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

        val oid = aidProvider()
        loadJob?.cancel()
        loadJob = scope.launch {
            val res = extApi.fetchCommentThread(oid, rootComment, threadPage)
            if (!isHostAlive() || activeThreadRoot?.rpid != rootComment.rpid) return@launch
            if (!res.ok) {
                listLayout.removeAllViews()
                listLayout.addView(makeCommentMessage(res.errorMessage))
                return@launch
            }
            titleTv?.text = "回复详情 (${res.totalCount}条)"
            renderCommentCards(res.entries, isThreadMode = true, topAnchorId = R.id.button_comment_back_thread)
            scrollView?.scrollTo(0, 0)
            pager?.visibility = View.VISIBLE
            pageInfo?.text = "$threadPage / ${res.totalPages}"
        }
    }

    private fun renderCommentCards(entries: List<CommentEntry>, isThreadMode: Boolean, topAnchorId: Int) {
        val listLayout = rootView.findViewById<LinearLayoutCompat>(R.id.view_comments_list) ?: return
        val prevBtn = rootView.findViewById<View>(R.id.button_comment_prev_page)
        val nextBtn = rootView.findViewById<View>(R.id.button_comment_next_page)
        listLayout.removeAllViews()
        if (entries.isEmpty()) {
            listLayout.addView(makeCommentMessage("暂无评论"))
            return
        }
        val dp = context.resources.displayMetrics.density
        val built = entries.map { entry -> buildCommentCard(entry, dp, isThreadMode) }
        built.forEach { (card, _) ->
            card.id = View.generateViewId()
            listLayout.addView(card)
        }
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

    private fun buildCommentCard(entry: CommentEntry, dp: Float, isThreadMode: Boolean): Pair<View, List<View>> {
        val thumbViews = mutableListOf<View>()
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#99282C38"))
            cornerRadius = 14f * dp
            setStroke((1f * dp).toInt(), Color.parseColor("#22FFFFFF"))
        }
        val focusBg = GradientDrawable().apply {
            setColor(Color.parseColor("#CC34394A"))
            cornerRadius = 14f * dp
            setStroke((2f * dp).toInt(), ThemePalette.focusHighlightColor(context))
        }

        val card = LinearLayout(context).apply {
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
            setOnFocusChangeListener { v, hasFocus -> v.background = if (hasFocus) focusBg else normalBg }
            setOnClickListener {
                when {
                    !isThreadMode && entry.subReplyCount > 0 && entry.rpid > 0L -> {
                        threadPage = 1
                        loadCommentThread(entry)
                    }
                    entry.pictures.isNotEmpty() -> showFullImageDialog(entry.pictures, 0)
                }
            }
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatarSize = (32f * dp).toInt()
        val avatarIv = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize)
        }
        if (entry.avatar.isNotEmpty()) {
            Glide.with(context)
                .load(biliGlideUrl(entry.avatar))
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .into(avatarIv)
        } else {
            avatarIv.setImageResource(R.mipmap.default_avatar)
        }
        headerRow.addView(avatarIv)

        headerRow.addView(TextView(context).apply {
            text = entry.author
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding((10f * dp).toInt(), 0, (8f * dp).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        })

        if (entry.level > 0) {
            headerRow.addView(TextView(context).apply {
                text = "LV${entry.level}"
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#CCFB7299"))
                    cornerRadius = 4f * dp
                }
            })
        }

        if (entry.isTop) {
            headerRow.addView(TextView(context).apply {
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
            })
        }

        headerRow.addView(TextView(context).apply {
            text = formatRelativeTime(entry.ctime)
            textSize = 11f
            setTextColor(Color.parseColor("#99FFFFFF"))
            setPadding((8f * dp).toInt(), 0, 0, 0)
        })
        card.addView(headerRow)

        card.addView(TextView(context).apply {
            text = entry.message
            textSize = 15f
            setTextColor(Color.parseColor("#F2FFFFFF"))
            setLineSpacing(0f, 1.25f)
            setPadding(0, (10f * dp).toInt(), 0, (6f * dp).toInt())
        })

        if (entry.pictures.isNotEmpty()) {
            val imgRow = LinearLayout(context).apply {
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
                    setColor(ThemePalette.focusTintOverlayColor(context))
                    cornerRadius = 8f * dp
                    setStroke((2.5f * dp).toInt(), ThemePalette.focusHighlightColor(context))
                }
                val frame = FrameLayout(context).apply {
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
                val iv = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                Glide.with(context)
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

        if (entry.subReplies.isNotEmpty()) {
            val subBox = LinearLayout(context).apply {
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
                subBox.addView(TextView(context).apply {
                    text = "$sAuthor: $sMsg"
                    textSize = 13f
                    setTextColor(Color.parseColor("#DDFFFFFF"))
                    maxLines = 2
                    setPadding(0, 0, 0, (4f * dp).toInt())
                })
            }
            if (entry.subReplyCount > 0) {
                subBox.addView(TextView(context).apply {
                    text = "共${entry.subReplyCount}条回复 >"
                    textSize = 12f
                    setTextColor(ThemePalette.accentTextColor(context))
                })
            }
            card.addView(subBox)
        }

        val likeTv = TextView(context).apply {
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
                if (entry.isLiked) ThemePalette.accentTextColor(context) else Color.parseColor("#AAFFFFFF")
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
        val oid = aidProvider()
        if (entry.rpid <= 0L || oid <= 0L) return
        val targetLike = !entry.isLiked
        scope.launch {
            val res = extApi.toggleCommentLike(oid, entry.rpid, targetLike)
            if (!isHostAlive()) return@launch
            if (res.ok) {
                entry.isLiked = targetLike
                entry.likes = (entry.likes + if (targetLike) 1 else -1).coerceAtLeast(0)
                onUpdated()
                Toast.makeText(
                    context,
                    if (entry.isLiked) "已点赞" else "已取消点赞",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showFullImageDialog(pictures: List<String>, startIndex: Int = 0) {
        if (pictures.isEmpty()) return
        val dlg = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.parseColor("#F2000000")))

        val dp = context.resources.displayMetrics.density
        val zoomLevels = floatArrayOf(1.0f, 1.75f, 2.5f, 3.5f)
        var zoomIdx = 0
        var picIdx = startIndex.coerceIn(0, pictures.lastIndex)
        var panX = 0f
        var panY = 0f

        val iv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val hud = TextView(context).apply {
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
            Glide.with(context).load(biliGlideUrl(pictures[picIdx])).fitCenter().into(iv)
            updateHud()
        }

        val container = FrameLayout(context).apply {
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
                    KeyEvent.KEYCODE_BACK -> { dlg.dismiss(); true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        zoomIdx = (zoomIdx + 1) % zoomLevels.size
                        applyTransform()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (scale > 1.0f) panY += panStep else zoomIdx = (zoomIdx + 1).coerceAtMost(zoomLevels.lastIndex)
                        applyTransform()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (scale > 1.0f) panY -= panStep else if (zoomIdx > 0) zoomIdx--
                        applyTransform()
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

    private fun biliGlideUrl(rawUrl: String): Any = GlideUrl(
        ImageUrlUtils.normalizeHttps(rawUrl),
        LazyHeaders.Builder()
            .addHeader("Referer", "https://www.bilibili.com")
            .addHeader("User-Agent", userAgentProvider())
            .build()
    )

    private fun makeCommentMessage(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.parseColor("#CCFFFFFF"))
        setPadding(16, 24, 16, 24)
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
}
