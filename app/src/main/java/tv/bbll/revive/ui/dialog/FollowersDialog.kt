package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

/**
 * TV-friendly modal dialog displaying the signed-in user's followers list with
 * D-pad navigation, incremental pagination, and click-to-open UP space.
 */
class FollowersDialog(
    context: Context,
    private val biliExtApi: BiliExtApi,
    private val userMid: Long,
    private val onSelectFollower: (BiliExtApi.FollowerEntry) -> Unit
) : Dialog(context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val levelSemaphore = Semaphore(4)
    private val fetchedLevelMids = hashSetOf<Long>()

    private lateinit var titleTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var emptyOrErrorTv: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var recyclerView: RecyclerView
    private lateinit var retryBtn: TextView
    private lateinit var closeBtn: TextView
    private lateinit var adapter: FollowerAdapter

    private var currentPage = 1
    private var totalCount = 0
    private var hasMore = true
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dm = context.resources.displayMetrics
        val dp = dm.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        val root = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 16f,
            padHDp = 28f,
            padVDp = 22f
        )

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (14f * dp).toInt())
        }
        titleTv = TextView(context).apply {
            text = context.getString(R.string.my_follower)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val hintTv = TextView(context).apply {
            text = "点击粉丝查看其 UP 主卡片"
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
        }
        headerRow.addView(titleTv)
        headerRow.addView(hintTv)
        root.addView(headerRow)

        val contentHeight = (dm.heightPixels * 0.56f).toInt().coerceAtLeast((300f * dp).toInt())
        val contentArea = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                contentHeight
            )
        }

        recyclerView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            clipToPadding = false
            setPadding(0, 0, 0, (8f * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        adapter = FollowerAdapter(
            recyclerView = recyclerView,
            dp = dp,
            focusColor = focusColor,
            activeColor = activeColor,
            onNearEnd = { loadNextPageIfNeeded() },
            onClick = { entry ->
                dismiss()
                onSelectFollower(entry)
            }
        )
        recyclerView.adapter = adapter
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0) {
                    val lm = rv.layoutManager as? LinearLayoutManager ?: return
                    val last = lm.findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 5) {
                        loadNextPageIfNeeded()
                    }
                }
            }
        })
        contentArea.addView(recyclerView)

        progressBar = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(ThemePalette.spinnerTintColor(context))
            layoutParams = FrameLayout.LayoutParams(
                (44f * dp).toInt(),
                (44f * dp).toInt(),
                Gravity.CENTER
            )
        }
        contentArea.addView(progressBar)

        emptyOrErrorTv = TextView(context).apply {
            textSize = 16f
            setTextColor(Color.parseColor("#AAB2C0"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        contentArea.addView(emptyOrErrorTv)
        root.addView(contentArea)

        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (14f * dp).toInt()
            }
        }
        statusTv = TextView(context).apply {
            text = "正在加载粉丝列表..."
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        retryBtn = TvDialogs.makeActionButton(
            context = context,
            label = "重试",
            normalColor = Color.parseColor("#FF3A3F4B"),
            focusColor = focusColor,
            padHDp = 22f,
            padVDp = 10f,
            textSp = 15f
        ) {
            loadPage(page = 1, append = false)
        }.apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (12f * dp).toInt() }
        }
        closeBtn = TvDialogs.makeActionButton(
            context = context,
            label = "关闭",
            normalColor = Color.parseColor("#2AFFFFFF"),
            focusColor = focusColor,
            padHDp = 26f,
            padVDp = 10f,
            textSp = 15f
        ) {
            dismiss()
        }.apply {
            setTypeface(null, Typeface.BOLD)
            isFocusableInTouchMode = true
        }
        footerRow.addView(statusTv)
        footerRow.addView(retryBtn)
        footerRow.addView(closeBtn)
        root.addView(footerRow)

        setContentView(root)
        closeBtn.requestFocus()
        loadPage(page = 1, append = false)
    }

    override fun onStart() {
        super.onStart()
        val dm = context.resources.displayMetrics
        val targetW = (dm.widthPixels * 0.58f).toInt()
            .coerceAtLeast((540f * dm.density).toInt())
        window?.setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onStop() {
        scope.cancel()
        super.onStop()
    }

    private fun loadNextPageIfNeeded() {
        if (loading || !hasMore) return
        loadPage(page = currentPage + 1, append = true)
    }

    private fun loadPage(page: Int, append: Boolean) {
        if (loading) return
        loading = true
        if (!append) {
            progressBar.visibility = View.VISIBLE
            emptyOrErrorTv.visibility = View.GONE
            retryBtn.visibility = View.GONE
            statusTv.text = "正在加载粉丝列表..."
        } else {
            statusTv.text = "正在加载更多..."
        }

        scope.launch {
            val result = biliExtApi.fetchFollowers(vmid = userMid, page = page, pageSize = PAGE_SIZE)
            loading = false
            if (!isShowing) return@launch
            progressBar.visibility = View.GONE

            if (!result.ok) {
                if (!append && adapter.itemCount == 0) {
                    emptyOrErrorTv.text = result.errorMessage.ifEmpty { "粉丝列表加载失败" }
                    emptyOrErrorTv.visibility = View.VISIBLE
                    retryBtn.visibility = View.VISIBLE
                    statusTv.text = ""
                    retryBtn.requestFocus()
                } else {
                    statusTv.text = result.errorMessage.ifEmpty { "加载更多失败" }
                }
                return@launch
            }

            currentPage = page
            if (result.total > 0) {
                totalCount = result.total
                titleTv.text = "${context.getString(R.string.my_follower)} ($totalCount)"
            }
            hasMore = result.hasMore
            adapter.submit(result.entries, append)
            enqueueLevelFetches(result.entries)

            if (adapter.itemCount == 0) {
                emptyOrErrorTv.text = "暂无粉丝"
                emptyOrErrorTv.visibility = View.VISIBLE
                statusTv.text = ""
                closeBtn.requestFocus()
            } else {
                emptyOrErrorTv.visibility = View.GONE
                val loaded = adapter.itemCount
                statusTv.text = when {
                    totalCount > 0 && hasMore -> "已加载 $loaded / $totalCount · 向下翻页加载更多"
                    totalCount > 0 -> "已显示全部 $loaded / $totalCount 位粉丝"
                    hasMore -> "已加载 $loaded 位粉丝 · 向下翻页加载更多"
                    else -> "已显示 $loaded 位粉丝"
                }
                if (!append) {
                    recyclerView.post {
                        recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                            ?: recyclerView.getChildAt(0)?.requestFocus()
                    }
                }
            }
        }
    }

    private fun enqueueLevelFetches(entries: List<BiliExtApi.FollowerEntry>) {
        entries.forEach { entry ->
            if (entry.level >= 0 || !fetchedLevelMids.add(entry.mid)) return@forEach
            scope.launch {
                val lv = levelSemaphore.withPermit {
                    biliExtApi.fetchUserLevel(entry.mid)
                }
                if (lv >= 0 && isShowing) {
                    adapter.updateLevel(entry.mid, lv)
                }
            }
        }
    }

    private class FollowerAdapter(
        private val recyclerView: RecyclerView,
        private val dp: Float,
        private val focusColor: Int,
        private val activeColor: Int,
        private val onNearEnd: () -> Unit,
        private val onClick: (BiliExtApi.FollowerEntry) -> Unit
    ) : RecyclerView.Adapter<FollowerAdapter.VH>() {

        private val items = mutableListOf<BiliExtApi.FollowerEntry>()

        fun submit(newItems: List<BiliExtApi.FollowerEntry>, append: Boolean) {
            if (!append) {
                items.clear()
                items.addAll(newItems)
                notifyDataSetChanged()
            } else if (newItems.isNotEmpty()) {
                val existingMids = items.asSequence().map { it.mid }.toHashSet()
                val filtered = newItems.filter { existingMids.add(it.mid) }
                if (filtered.isNotEmpty()) {
                    val start = items.size
                    items.addAll(filtered)
                    notifyItemRangeInserted(start, filtered.size)
                }
            }
        }

        fun updateLevel(mid: Long, level: Int) {
            val idx = items.indexOfFirst { it.mid == mid }
            if (idx >= 0 && items[idx].level != level) {
                items[idx] = items[idx].copy(level = level)
                notifyItemChanged(idx)
            }
        }

        class VH(
            val card: LinearLayout,
            val avatar: ImageView,
            val name: TextView,
            val levelBadge: TextView,
            val subtitle: TextView,
            val badge: TextView,
            val normalBg: GradientDrawable,
            val focusedBg: GradientDrawable
        ) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#1FFFFFFF"))
                cornerRadius = 10f * dp
            }
            val focusedBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 10f * dp
            }

            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                background = normalBg
                setPadding((14f * dp).toInt(), (10f * dp).toInt(), (14f * dp).toInt(), (10f * dp).toInt())
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (10f * dp).toInt()
                }
            }

            val avatarSz = (48f * dp).toInt()
            val avatarIv = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(avatarSz, avatarSz).apply {
                    marginEnd = (14f * dp).toInt()
                }
            }
            card.addView(avatarIv)

            val infoCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val nameRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val nameTv = TextView(ctx).apply {
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val levelTv = TextView(ctx).apply {
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#CCFB7299"))
                    cornerRadius = 4f * dp
                }
                setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (8f * dp).toInt()
                }
                visibility = View.GONE
            }
            nameRow.addView(nameTv)
            nameRow.addView(levelTv)
            val subTv = TextView(ctx).apply {
                textSize = 13f
                setTextColor(Color.parseColor("#CCFFFFFF"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            infoCol.addView(nameRow)
            infoCol.addView(subTv)
            card.addView(infoCol)

            val badgeTv = TextView(ctx).apply {
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(activeColor)
                    cornerRadius = 6f * dp
                }
                setPadding((10f * dp).toInt(), (4f * dp).toInt(), (10f * dp).toInt(), (4f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (10f * dp).toInt()
                }
                visibility = View.GONE
            }
            card.addView(badgeTv)

            return VH(card, avatarIv, nameTv, levelTv, subTv, badgeTv, normalBg, focusedBg)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = items[position]
            holder.name.text = entry.uname
            if (entry.level >= 0) {
                holder.levelBadge.text = "LV${entry.level}"
                holder.levelBadge.visibility = View.VISIBLE
            } else {
                holder.levelBadge.visibility = View.GONE
            }
            holder.subtitle.text = entry.sign.ifEmpty { "UID ${entry.mid}" }

            when {
                entry.isMutualFollow -> {
                    holder.badge.text = "互相关注"
                    holder.badge.visibility = View.VISIBLE
                }
                entry.isFollowing -> {
                    holder.badge.text = "已关注"
                    holder.badge.visibility = View.VISIBLE
                }
                else -> {
                    holder.badge.visibility = View.GONE
                }
            }

            val avatarUrl = ImageUrlUtils.normalizeHttps(entry.face)
            if (avatarUrl.isNotEmpty()) {
                Glide.with(holder.avatar.context)
                    .load(avatarUrl)
                    .apply(RequestOptions.circleCropTransform())
                    .placeholder(R.mipmap.default_avatar)
                    .error(R.mipmap.default_avatar)
                    .into(holder.avatar)
            } else {
                holder.avatar.setImageResource(R.mipmap.default_avatar)
            }

            holder.card.background = if (holder.card.hasFocus()) holder.focusedBg else holder.normalBg
            holder.card.setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) holder.focusedBg else holder.normalBg
                if (hasFocus) {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION && pos >= items.size - 5) {
                        onNearEnd()
                    }
                }
            }

            holder.card.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val nextPos = pos + 1
                        if (nextPos < items.size) {
                            view.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
                            focusPosition(nextPos)
                            if (nextPos >= items.size - 5) onNearEnd()
                            true
                        } else {
                            // Allow D-pad DOWN from the last item to move focus to footer Close button
                            false
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        val prevPos = pos - 1
                        if (prevPos >= 0) {
                            view.playSoundEffect(SoundEffectConstants.NAVIGATION_UP)
                            focusPosition(prevPos)
                            true
                        } else {
                            true
                        }
                    }
                    else -> false
                }
            }

            holder.card.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onClick(items[pos])
                }
            }
        }

        private fun focusPosition(targetPos: Int) {
            val vh = recyclerView.findViewHolderForAdapterPosition(targetPos)
            if (vh != null) {
                vh.itemView.requestFocus()
                recyclerView.scrollToPosition(targetPos)
            } else {
                recyclerView.scrollToPosition(targetPos)
                recyclerView.post {
                    recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val PAGE_SIZE = 20
    }
}
