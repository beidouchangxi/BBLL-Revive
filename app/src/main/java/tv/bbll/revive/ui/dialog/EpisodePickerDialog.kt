package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.R
import tv.bbll.revive.util.ThemePalette

class EpisodePickerDialog(
    context: Context,
    private val title: String,
    private val episodes: List<EpisodeItem>,
    private val currentCid: Long,
    private val currentAid: Long = 0L,
    private val groups: List<EpisodeGroup> = emptyList(),
    private val lazyFetchChildren: ((EpisodeGroup, (List<EpisodeItem>) -> Unit) -> Unit)? = null,
    private val onSelect: (EpisodeItem) -> Unit
) : Dialog(context) {

    data class EpisodeItem(
        val label: String,
        val aid: Long,
        val bvid: String,
        val cid: Long
    )

    data class EpisodeGroup(
        val title: String,
        val aid: Long,
        val bvid: String,
        val cid: Long,
        var children: List<EpisodeItem>
    )

    private var selectedGroupIdx: Int = 0
    private val fetchingAids = HashSet<Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.dialog_choose_episode)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dm = context.resources.displayMetrics
        val dp = dm.density
        val isTree = groups.isNotEmpty()
        val dialogW = (dm.widthPixels * (if (isTree) 0.86f else 0.78f)).toInt().coerceAtLeast((560f * dp).toInt())
        val dialogH = (dm.heightPixels * 0.80f).toInt().coerceAtLeast((360f * dp).toInt())
        window?.setLayout(dialogW, dialogH)

        if (isTree) {
            setupTreeMode(dp)
        } else {
            setupFlatMode(dp)
        }
    }

    private fun setupFlatMode(dp: Float) {
        val headerTitle = if (title.contains("(${episodes.size})")) title else "$title  (共 ${episodes.size} 集)"
        findViewById<TextView>(R.id.top_title).text = headerTitle

        val rv = findViewById<RecyclerView>(R.id.recyclerView)
        rv.visibility = View.VISIBLE
        val lm = LinearLayoutManager(context)
        rv.layoutManager = lm
        val padH = (16f * dp).toInt()
        val padV = (9f * dp).toInt()
        val marginV = (2f * dp).toInt()

        rv.adapter = object : RecyclerView.Adapter<VH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
                return VH(makeRowView(parent.context, padH, padV, marginV, 15f))
            }

            override fun onBindViewHolder(holder: VH, position: Int) {
                val ep = episodes[position]
                val isCur = ep.cid == currentCid && currentCid > 0L
                holder.tv.text = if (isCur) "▶ ${ep.label}" else ep.label
                holder.tv.setTextColor(if (isCur) ThemePalette.accentTextColor(context) else Color.WHITE)
                holder.tv.setOnClickListener {
                    dismiss()
                    onSelect(ep)
                }
            }

            override fun getItemCount(): Int = episodes.size
        }

        val activeIdx = episodes.indexOfFirst { it.cid == currentCid }.coerceAtLeast(0)
        rv.post {
            val offset = (rv.height / 3).coerceAtLeast(0)
            lm.scrollToPositionWithOffset(activeIdx, offset)
            rv.post {
                rv.findViewHolderForAdapterPosition(activeIdx)?.itemView?.requestFocus()
                    ?: rv.getChildAt(0)?.requestFocus()
            }
        }
    }

    private fun setupTreeMode(dp: Float) {
        findViewById<TextView>(R.id.top_title).text = "$title  (共 ${groups.size} 个视频 · 左右键切换层级)"

        val rvSingle = findViewById<RecyclerView>(R.id.recyclerView)
        val rvLeft = findViewById<RecyclerView>(R.id.recyclerViewLeft)
        val rvRight = findViewById<RecyclerView>(R.id.recyclerViewRight)
        rvSingle.visibility = View.GONE
        rvLeft.visibility = View.VISIBLE
        rvRight.visibility = View.VISIBLE

        rvLeft.background = GradientDrawable().apply {
            setColor(Color.parseColor("#33000000"))
            cornerRadius = 8f * dp
        }
        val panelPad = (6f * dp).toInt()
        rvLeft.setPadding(panelPad, panelPad, panelPad, (12f * dp).toInt())

        val leftLm = LinearLayoutManager(context)
        val rightLm = LinearLayoutManager(context)
        rvLeft.layoutManager = leftLm
        rvRight.layoutManager = rightLm

        val padH = (14f * dp).toInt()
        val padV = (9f * dp).toInt()
        val marginV = (2f * dp).toInt()

        selectedGroupIdx = groups.indexOfFirst { g ->
            (currentAid > 0L && g.aid == currentAid) || g.children.any { it.cid == currentCid && currentCid > 0L }
        }.coerceAtLeast(0)

        val rightItems = mutableListOf<EpisodeItem>()
        var rightAdapter: RecyclerView.Adapter<VH>? = null
        var leftAdapter: RecyclerView.Adapter<VH>? = null

        fun bindGroupToRight(groupIndex: Int, focusRight: Boolean) {
            if (groupIndex !in groups.indices) return
            val group = groups[groupIndex]
            rightItems.clear()
            if (group.children.isNotEmpty()) {
                rightItems.addAll(group.children)
                rightAdapter?.notifyDataSetChanged()
                val curIdx = rightItems.indexOfFirst { it.cid == currentCid && currentCid > 0L }.coerceAtLeast(0)
                rvRight.post {
                    rightLm.scrollToPositionWithOffset(curIdx, (rvRight.height / 3).coerceAtLeast(0))
                    if (focusRight) {
                        rvRight.post {
                            rvRight.findViewHolderForAdapterPosition(curIdx)?.itemView?.requestFocus()
                                ?: rvRight.getChildAt(0)?.requestFocus()
                        }
                    }
                }
            } else {
                // Placeholder while lazy-fetching pages for another video in the season
                rightItems.add(
                    EpisodeItem(
                        label = "加载分P中...",
                        aid = group.aid,
                        bvid = group.bvid,
                        cid = group.cid
                    )
                )
                rightAdapter?.notifyDataSetChanged()
                if (lazyFetchChildren != null && fetchingAids.add(group.aid)) {
                    lazyFetchChildren.invoke(group) { fetched ->
                        fetchingAids.remove(group.aid)
                        group.children = fetched.ifEmpty {
                            listOf(EpisodeItem("P1  ${group.title}", group.aid, group.bvid, group.cid))
                        }
                        leftAdapter?.notifyItemChanged(groupIndex)
                        if (selectedGroupIdx == groupIndex) {
                            bindGroupToRight(groupIndex, focusRight = focusRight)
                        }
                    }
                }
            }
        }

        rightAdapter = object : RecyclerView.Adapter<VH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
                return VH(makeRowView(parent.context, padH, padV, marginV, 14.5f))
            }

            override fun onBindViewHolder(holder: VH, position: Int) {
                val ep = rightItems[position]
                val isCur = ep.cid == currentCid && currentCid > 0L
                holder.tv.text = if (isCur) "▶ ${ep.label}" else ep.label
                holder.tv.setTextColor(if (isCur) ThemePalette.accentTextColor(context) else Color.WHITE)
                holder.tv.setOnClickListener {
                    if (ep.cid > 0L || ep.aid > 0L || ep.bvid.isNotEmpty()) {
                        dismiss()
                        onSelect(ep)
                    }
                }
                holder.tv.setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val pos = holder.bindingAdapterPosition
                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                rvLeft.findViewHolderForAdapterPosition(selectedGroupIdx)?.itemView?.requestFocus()
                                    ?: rvLeft.requestFocus()
                                return@setOnKeyListener true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> if (pos == 0) return@setOnKeyListener true
                            KeyEvent.KEYCODE_DPAD_DOWN -> if (pos == rightItems.lastIndex) return@setOnKeyListener true
                        }
                    }
                    false
                }
            }

            override fun getItemCount(): Int = rightItems.size
        }
        rvRight.adapter = rightAdapter

        leftAdapter = object : RecyclerView.Adapter<VH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
                return VH(makeRowView(parent.context, padH, padV, marginV, 14.5f))
            }

            override fun onBindViewHolder(holder: VH, position: Int) {
                val group = groups[position]
                val isPlayingGroup = (currentAid > 0L && group.aid == currentAid)
                val isSelected = position == selectedGroupIdx
                val suffix = if (group.children.size > 1) " (${group.children.size}P)" else ""
                val prefix = if (isPlayingGroup) "▶ " else ""
                holder.tv.text = "$prefix${position + 1}. ${group.title}$suffix"
                holder.tv.setTextColor(
                    when {
                        isPlayingGroup -> ThemePalette.accentTextColor(context)
                        isSelected -> Color.parseColor("#FFE0C4FF")
                        else -> Color.WHITE
                    }
                )
                holder.tv.setOnFocusChangeListener { _, hasFocus ->
                    if (hasFocus && selectedGroupIdx != position) {
                        val prev = selectedGroupIdx
                        selectedGroupIdx = position
                        notifyItemChanged(prev)
                        notifyItemChanged(position)
                        bindGroupToRight(position, focusRight = false)
                    }
                }
                holder.tv.setOnClickListener {
                    if (selectedGroupIdx != position) {
                        val prev = selectedGroupIdx
                        selectedGroupIdx = position
                        notifyItemChanged(prev)
                        notifyItemChanged(position)
                        bindGroupToRight(position, focusRight = true)
                    } else if (group.children.size == 1) {
                        dismiss()
                        onSelect(group.children.first())
                    } else {
                        rvRight.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                            ?: rvRight.requestFocus()
                    }
                }
                holder.tv.setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val pos = holder.bindingAdapterPosition
                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                val targetIdx = rightItems.indexOfFirst { it.cid == currentCid && currentCid > 0L }.coerceAtLeast(0)
                                rvRight.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                                    ?: rvRight.getChildAt(0)?.requestFocus()
                                return@setOnKeyListener true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> if (pos == 0) return@setOnKeyListener true
                            KeyEvent.KEYCODE_DPAD_DOWN -> if (pos == groups.lastIndex) return@setOnKeyListener true
                        }
                    }
                    false
                }
            }

            override fun getItemCount(): Int = groups.size
        }
        rvLeft.adapter = leftAdapter

        rvLeft.post {
            leftLm.scrollToPositionWithOffset(selectedGroupIdx, (rvLeft.height / 3).coerceAtLeast(0))
            bindGroupToRight(selectedGroupIdx, focusRight = true)
        }
    }

    private fun makeRowView(ctx: Context, padH: Int, padV: Int, marginV: Int, textSp: Float): TextView =
        TextView(ctx).apply {
            textSize = textSp
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.cell_background)
            setPadding(padH, padV, padH, padV)
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, marginV, 0, marginV) }
        }

    private class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)
}
