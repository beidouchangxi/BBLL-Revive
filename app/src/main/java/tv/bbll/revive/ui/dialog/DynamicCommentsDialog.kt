package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.BiliExtApi.ApiOpResult
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.network.BiliExtApi.CommentPageResult
import tv.bbll.revive.ui.adapter.CommentListAdapter
import tv.bbll.revive.ui.comments.CommentsSessionController
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * TV-friendly comments dialog for user dynamics, backed by [CommentsSessionController]
 * and [CommentListAdapter] so sort, pagination, sub-reply threads, and long-press likes
 * stay identical to the player comments panel.
 */
class DynamicCommentsDialog(
    context: Context,
    private val biliExtApi: BiliExtApi,
    private val oid: Long,
    private val replyType: Int,
    private val userAgent: String = ""
) : Dialog(context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var titleTv: TextView
    private lateinit var hotBtn: TextView
    private lateinit var newBtn: TextView
    private lateinit var backThreadBtn: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var emptyTv: TextView
    private lateinit var prevBtn: TextView
    private lateinit var pageInfoTv: TextView
    private lateinit var nextBtn: TextView
    private lateinit var adapter: CommentListAdapter
    private lateinit var session: CommentsSessionController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dp = context.resources.displayMetrics.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)
        val accentColor = ThemePalette.accentTextColor(context)

        val root = TvDialogs.createPanel(context, cornerRadiusDp = 16f, padHDp = 24f, padVDp = 18f)

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(12f) }
        }
        titleTv = TextView(context).apply {
            text = "动态评论"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        backThreadBtn = TvDialogs.makeActionButton(
            context, "← 返回主评", ThemePalette.surfaceCardFocusedColor, focusColor, 14f, 6f, 13f
        ) { session.exitThread() }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
        }
        hotBtn = TvDialogs.makeActionButton(
            context, "最热", activeColor, focusColor, 14f, 6f, 13f
        ) { session.selectSort(CommentsSessionController.SORT_HOT) }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
        }
        newBtn = TvDialogs.makeActionButton(
            context, "最新", ThemePalette.surfaceChipColor, focusColor, 14f, 6f, 13f
        ) { session.selectSort(CommentsSessionController.SORT_NEW) }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
        }
        val closeBtn = TvDialogs.makeActionButton(
            context, "关闭", ThemePalette.surfaceChipColor, focusColor, 16f, 6f, 13f
        ) { dismiss() }

        headerRow.addView(titleTv)
        headerRow.addView(backThreadBtn)
        headerRow.addView(hotBtn)
        headerRow.addView(newBtn)
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        val contentArea = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        recyclerView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            clipToPadding = false
            setPadding(0, 0, 0, context.dp(12f))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        session = CommentsSessionController(
            scope = scope,
            dataSource = CommentsSessionController.fromBiliExtApi(biliExtApi),
            oidProvider = { oid },
            replyType = replyType,
            isHostAlive = { isShowing },
            callbacks = object : CommentsSessionController.Callbacks {
                override fun onModeChanged(inThread: Boolean, sortMode: Int) {
                    backThreadBtn.visibility = if (inThread) View.VISIBLE else View.GONE
                    hotBtn.visibility = if (inThread) View.GONE else View.VISIBLE
                    newBtn.visibility = if (inThread) View.GONE else View.VISIBLE
                    updateSortStyles(activeColor, sortMode)
                }

                override fun onLoading(inThread: Boolean, threadRoot: CommentEntry?) {
                    progressBar.visibility = View.VISIBLE
                    emptyTv.visibility = View.GONE
                }

                override fun onMainLoaded(result: CommentPageResult, page: Int, totalPages: Int) {
                    progressBar.visibility = View.GONE
                    titleTv.text = "动态评论 (${result.totalCount})"
                    pageInfoTv.text = "$page / $totalPages"
                    adapter.submit(result.entries, isThread = false)
                    if (result.entries.isEmpty()) {
                        emptyTv.text = "暂无评论"
                        emptyTv.visibility = View.VISIBLE
                    } else {
                        focusFirstItem()
                    }
                }

                override fun onThreadLoaded(
                    root: CommentEntry,
                    result: CommentPageResult,
                    page: Int,
                    totalPages: Int
                ) {
                    progressBar.visibility = View.GONE
                    titleTv.text = "回复详情 (${result.totalCount})"
                    pageInfoTv.text = "$page / $totalPages"
                    adapter.submit(result.entries, isThread = true, threadRoot = root)
                    focusFirstItem()
                }

                override fun onError(inThread: Boolean, message: String) {
                    progressBar.visibility = View.GONE
                    val fallback = if (inThread) "楼中楼加载失败" else "评论加载失败"
                    emptyTv.text = message.ifEmpty { fallback }
                    emptyTv.visibility = View.VISIBLE
                    if (!inThread) adapter.submit(emptyList(), isThread = false)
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
            dp = dp,
            focusColor = focusColor,
            accentColor = accentColor,
            userAgentProvider = { userAgent },
            onOpenThread = { entry -> session.openThread(entry) },
            onViewImages = { pictures, startIdx ->
                TvImageViewer.show(context, scope, pictures, startIdx, userAgent)
            },
            onToggleLike = { entry, pos -> session.toggleLike(entry, pos) }
        )
        recyclerView.adapter = adapter
        contentArea.addView(recyclerView)

        progressBar = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(ThemePalette.spinnerTintColor(context))
            layoutParams = FrameLayout.LayoutParams(context.dp(42f), context.dp(42f), Gravity.CENTER)
        }
        contentArea.addView(progressBar)

        emptyTv = TextView(context).apply {
            textSize = 15f
            setTextColor(ThemePalette.textEmptyColor)
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        contentArea.addView(emptyTv)
        root.addView(contentArea)

        val pagerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(10f) }
        }
        prevBtn = TvDialogs.makeActionButton(
            context, "上一页", ThemePalette.surfaceChipColor, focusColor, 18f, 7f, 13f
        ) { session.prevPage() }
        pageInfoTv = TextView(context).apply {
            text = "1 / 1"
            textSize = 14f
            setTextColor(ThemePalette.textSecondaryColor)
            setPadding(context.dp(18f), 0, context.dp(18f), 0)
        }
        nextBtn = TvDialogs.makeActionButton(
            context, "下一页", ThemePalette.surfaceChipColor, focusColor, 18f, 7f, 13f
        ) { session.nextPage() }
        pagerRow.addView(prevBtn)
        pagerRow.addView(pageInfoTv)
        pagerRow.addView(nextBtn)
        root.addView(pagerRow)

        setContentView(root)
        hotBtn.requestFocus()
        session.resetAndLoadMain()
    }

    override fun onStart() {
        super.onStart()
        val dm = context.resources.displayMetrics
        val targetW = (dm.widthPixels * 0.68f).toInt().coerceAtLeast(context.dp(620f))
        val targetH = (dm.heightPixels * 0.84f).toInt().coerceAtLeast(context.dp(460f))
        window?.setLayout(targetW, targetH)
    }

    override fun onStop() {
        session.cancel()
        scope.cancel()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && session.exitThread()) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun focusFirstItem() {
        recyclerView.scrollToPosition(0)
        recyclerView.post {
            recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    private fun updateSortStyles(activeColor: Int, sortMode: Int) {
        val radius = context.dpF(8f)
        val focusColor = ThemePalette.focusHighlightColor(context)
        val inactiveColor = ThemePalette.surfaceChipColor
        fun applyBtn(btn: TextView, selected: Boolean) {
            ThemePalette.bindFocusBackground(
                view = btn,
                normal = ThemePalette.roundedDrawable(if (selected) activeColor else inactiveColor, radius),
                focused = ThemePalette.roundedDrawable(focusColor, radius)
            )
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#AAFFFFFF"))
        }
        applyBtn(hotBtn, sortMode == CommentsSessionController.SORT_HOT)
        applyBtn(newBtn, sortMode == CommentsSessionController.SORT_NEW)
    }
}
