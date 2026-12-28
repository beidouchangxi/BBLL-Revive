package tv.bbll.revive.ui.player

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.BiliExtApi.ApiOpResult
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.network.BiliExtApi.CommentPageResult
import tv.bbll.revive.ui.adapter.CommentListAdapter
import tv.bbll.revive.ui.comments.CommentsSessionController
import tv.bbll.revive.ui.dialog.TvImageViewer
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Self-contained controller for the player's frosted-glass comments panel, backed by
 * [CommentsSessionController], the shared [CommentListAdapter], and [TvImageViewer].
 */
class PlayerCommentsController(
    private val rootView: View,
    private val context: Context,
    private val scope: CoroutineScope,
    extApi: BiliExtApi,
    private val userAgentProvider: () -> String,
    aidProvider: () -> Long,
    isHostAlive: () -> Boolean,
    private val onPanelClosed: () -> Unit
) {
    private val recyclerView: RecyclerView? = rootView.findViewById(R.id.scroll_comments)
    private val statusText: TextView? = rootView.findViewById(R.id.view_comments_list)
    private val adapter: CommentListAdapter
    private val session: CommentsSessionController

    init {
        session = CommentsSessionController(
            scope = scope,
            dataSource = CommentsSessionController.fromBiliExtApi(extApi),
            oidProvider = aidProvider,
            replyType = 1,
            isHostAlive = isHostAlive,
            callbacks = object : CommentsSessionController.Callbacks {
                override fun onModeChanged(inThread: Boolean, sortMode: Int) {
                    rootView.findViewById<View>(R.id.button_comment_back_thread)?.visibility =
                        if (inThread) View.VISIBLE else View.GONE
                    rootView.findViewById<View>(R.id.button_comment_hot)?.visibility =
                        if (inThread) View.GONE else View.VISIBLE
                    rootView.findViewById<View>(R.id.button_comment_new)?.visibility =
                        if (inThread) View.GONE else View.VISIBLE
                    updateCommentTabStyle(sortMode)
                }

                override fun onLoading(inThread: Boolean, threadRoot: CommentEntry?) {
                    if (inThread && threadRoot != null) {
                        rootView.findViewById<TextView>(R.id.text_comments_title)?.text =
                            "回复详情 (${threadRoot.subReplyCount})"
                        showStatus("正在加载楼中楼回复...")
                    } else {
                        showStatus("正在加载评论...")
                    }
                }

                override fun onInvalidOid() {
                    showStatus("正在加载视频信息，请稍后重试...")
                }

                override fun onMainLoaded(result: CommentPageResult, page: Int, totalPages: Int) {
                    rootView.findViewById<TextView>(R.id.text_comments_title)?.text = "${result.totalCount}条回复"
                    showEntries(result.entries, isThread = false)
                    rootView.findViewById<View>(R.id.view_comments_pager)?.visibility = View.VISIBLE
                    rootView.findViewById<TextView>(R.id.text_comment_page_info)?.text = "$page / $totalPages"
                }

                override fun onThreadLoaded(
                    root: CommentEntry,
                    result: CommentPageResult,
                    page: Int,
                    totalPages: Int
                ) {
                    rootView.findViewById<TextView>(R.id.text_comments_title)?.text =
                        "回复详情 (${result.totalCount}条)"
                    showEntries(result.entries, isThread = true, threadRoot = root)
                    rootView.findViewById<View>(R.id.view_comments_pager)?.visibility = View.VISIBLE
                    rootView.findViewById<TextView>(R.id.text_comment_page_info)?.text = "$page / $totalPages"
                }

                override fun onError(inThread: Boolean, message: String) {
                    showStatus(message)
                }

                override fun onLikeToggled(entry: CommentEntry, position: Int, result: ApiOpResult) {
                    if (result.ok) {
                        adapter.notifyItemChanged(position)
                        Toast.makeText(
                            context,
                            if (entry.isLiked) "已点赞" else "已取消点赞",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )

        adapter = CommentListAdapter(
            dp = context.resources.displayMetrics.density,
            focusColor = ThemePalette.focusHighlightColor(context),
            accentColor = ThemePalette.accentTextColor(context),
            userAgentProvider = userAgentProvider,
            cardNormalFill = Color.parseColor("#99282C38"),
            cardFocusedFill = Color.parseColor("#CC34394A"),
            onOpenThread = { entry -> session.openThread(entry) },
            onViewImages = { pictures, startIdx ->
                TvImageViewer.show(context, scope, pictures, startIdx, userAgentProvider())
            },
            onToggleLike = { entry, pos -> session.toggleLike(entry, pos) }
        )
        recyclerView?.apply {
            layoutManager = LinearLayoutManager(context)
            itemAnimator = null
            adapter = this@PlayerCommentsController.adapter
        }

        rootView.findViewById<View>(R.id.button_close_comments)?.setOnClickListener { close() }
        rootView.findViewById<View>(R.id.button_comment_back_thread)?.setOnClickListener {
            if (session.exitThread()) {
                rootView.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
            }
        }
        rootView.findViewById<View>(R.id.button_comment_hot)?.setOnClickListener {
            session.selectSort(CommentsSessionController.SORT_HOT)
        }
        rootView.findViewById<View>(R.id.button_comment_new)?.setOnClickListener {
            session.selectSort(CommentsSessionController.SORT_NEW)
        }
        rootView.findViewById<View>(R.id.button_comment_prev_page)?.setOnClickListener {
            session.prevPage()
        }
        rootView.findViewById<View>(R.id.button_comment_next_page)?.setOnClickListener {
            session.nextPage()
        }
    }

    fun isVisible(): Boolean =
        rootView.findViewById<View>(R.id.view_comments_panel)?.visibility == View.VISIBLE

    fun open() {
        val panel = rootView.findViewById<View>(R.id.view_comments_panel) ?: return
        panel.background = ThemePalette.roundedDrawable(
            fillColor = Color.parseColor("#D9181A22"),
            cornerRadiusPx = context.dpF(18f),
            strokeWidthPx = context.dp(1f).coerceAtLeast(1),
            strokeColor = ThemePalette.borderSubtleColor
        )
        (panel.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            val m = context.dp(16f)
            lp.setMargins(m, m, m, m)
            panel.layoutParams = lp
        }
        panel.visibility = View.VISIBLE
        panel.post {
            rootView.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        }
        session.resetAndLoadMain()
    }

    fun close() {
        session.cancel()
        rootView.findViewById<View>(R.id.view_comments_panel)?.visibility = View.GONE
    }

    fun handleBackKey(): Boolean {
        if (!isVisible()) return false
        if (session.exitThread()) {
            rootView.findViewById<View>(R.id.button_comment_hot)?.requestFocus()
        } else {
            close()
            onPanelClosed()
        }
        return true
    }

    fun release() {
        session.cancel()
    }

    private fun updateCommentTabStyle(sortMode: Int) {
        val hotBtn = rootView.findViewById<TextView>(R.id.button_comment_hot)
        val newBtn = rootView.findViewById<TextView>(R.id.button_comment_new)
        hotBtn?.setTextColor(if (sortMode == CommentsSessionController.SORT_HOT) Color.WHITE else ThemePalette.textMutedColor)
        newBtn?.setTextColor(if (sortMode == CommentsSessionController.SORT_NEW) Color.WHITE else ThemePalette.textMutedColor)
    }

    private fun showStatus(message: String) {
        adapter.submit(emptyList(), isThread = false)
        statusText?.text = message
        statusText?.visibility = View.VISIBLE
        recyclerView?.visibility = View.GONE
    }

    private fun showEntries(entries: List<CommentEntry>, isThread: Boolean, threadRoot: CommentEntry? = null) {
        if (entries.isEmpty()) {
            showStatus("暂无评论")
            return
        }
        statusText?.visibility = View.GONE
        recyclerView?.visibility = View.VISIBLE
        adapter.submit(entries, isThread, threadRoot)
        recyclerView?.scrollToPosition(0)
        recyclerView?.post {
            recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }
}
