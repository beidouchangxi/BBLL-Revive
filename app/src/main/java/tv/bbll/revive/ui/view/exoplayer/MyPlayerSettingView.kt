package tv.bbll.revive.ui.view.exoplayer

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.R
import tv.bbll.revive.model.common.PlayerSettingModel
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * In-player right-side floating settings drawer with a pinned header bar (integrated
 * close/back button + breadcrumb + title), subtle divider, and rounded TV-focusable rows.
 */
class MyPlayerSettingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    data class Option(
        val title: String,
        val value: String = "",
        val iconRes: Int = 0,
        val hasSubmenu: Boolean = false,
        val isChecked: Boolean = false,
        val toggleState: Boolean? = null,
        val onClick: () -> Unit
    )

    private data class MenuPage(
        val title: String,
        val options: List<Option>,
        val focusIndex: Int = 0,
        val rebuild: (() -> List<Option>)? = null
    )

    @JvmField
    val mainSettingList: MutableList<PlayerSettingModel> = mutableListOf()

    @JvmField
    var mainAdapter: RecyclerView.Adapter<*>? = null

    private val backStack = ArrayDeque<MenuPage>()
    private var currentTitle: String = "设置"
    private var currentRebuild: (() -> List<Option>)? = null
    private val options = mutableListOf<Option>()
    private val recyclerView: RecyclerView
    private val backButton: View
    private val backIcon: AppCompatImageView
    private val breadcrumbView: TextView
    private val titleView: TextView

    var onDismiss: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.parseColor("#73000000"))
        isFocusable = true
        isClickable = true
        setOnClickListener { hide() }

        val screenWidth = resources.displayMetrics.widthPixels
        val drawerWidth = (screenWidth * 0.29f).toInt()
            .coerceIn(context.dp(330f), context.dp(390f))
        val panelMargin = context.dp(14f)

        val drawer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = ThemePalette.roundedDrawable(
                fillColor = Color.parseColor("#F21C1F28"),
                cornerRadiusPx = context.dpF(14f),
                strokeWidthPx = context.dp(1f),
                strokeColor = ThemePalette.borderSubtleColor
            )
            clipToOutline = true
            layoutParams = LayoutParams(drawerWidth, LayoutParams.MATCH_PARENT, Gravity.END).apply {
                setMargins(0, panelMargin, panelMargin, panelMargin)
            }
        }

        // Pinned top header bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(16f), context.dp(14f), context.dp(16f), context.dp(12f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val btnSize = context.dp(38f)
        val backBtnNormal = ThemePalette.roundedDrawable(
            fillColor = ThemePalette.surfaceButtonMutedColor,
            cornerRadiusPx = context.dpF(19f)
        )
        val backBtnFocused = ThemePalette.roundedDrawable(
            fillColor = ThemePalette.focusHighlightColor(context),
            cornerRadiusPx = context.dpF(19f)
        )
        backIcon = AppCompatImageView(context).apply {
            setImageResource(R.drawable.icon_close)
            setColorFilter(Color.WHITE)
            layoutParams = LayoutParams(context.dp(18f), context.dp(18f), Gravity.CENTER)
        }
        backButton = FrameLayout(context).apply {
            id = R.id.view_button
            isFocusable = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(btnSize, btnSize).apply {
                marginEnd = context.dp(12f)
            }
            addView(backIcon)
            ThemePalette.bindFocusBackground(this, backBtnNormal, backBtnFocused)
            setOnClickListener { popOrHide() }
            nextFocusDownId = R.id.recyclerView
            nextFocusRightId = R.id.recyclerView
            nextFocusLeftId = R.id.view_button
            nextFocusUpId = R.id.view_button
        }
        header.addView(backButton)

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        breadcrumbView = TextView(context).apply {
            textSize = 13.5f
            setTextColor(Color.parseColor("#88FFFFFF"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        titleView = TextView(context).apply {
            text = currentTitle
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(breadcrumbView)
        titleCol.addView(titleView)
        header.addView(titleCol)
        drawer.addView(header)

        // Subtle divider separating header and scrollable option list
        val divider = View(context).apply {
            setBackgroundColor(ThemePalette.dividerSubtleColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                context.dp(1f)
            ).apply {
                marginStart = context.dp(14f)
                marginEnd = context.dp(14f)
            }
        }
        drawer.addView(divider)

        recyclerView = RecyclerView(context).apply {
            id = R.id.recyclerView
            layoutManager = LinearLayoutManager(context)
            nextFocusLeftId = R.id.view_button
            clipToPadding = false
            isVerticalScrollBarEnabled = true
            setPadding(0, context.dp(8f), 0, context.dp(14f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val adapter = OptionAdapter()
        mainAdapter = adapter
        recyclerView.adapter = adapter
        drawer.addView(recyclerView)

        addView(drawer)
    }

    fun showRootMenu(
        title: String,
        items: List<Option>,
        focusIndex: Int = 0,
        rebuild: (() -> List<Option>)? = null
    ) {
        backStack.clear()
        renderMenu(title, items, focusIndex, rebuild)
        show(focusIndex)
    }

    fun pushSubMenu(
        title: String,
        items: List<Option>,
        focusIndex: Int = 0,
        rebuild: (() -> List<Option>)? = null
    ) {
        val currentFocusPos = findFocusedOptionIndex()
        backStack.addLast(MenuPage(currentTitle, options.toList(), currentFocusPos, currentRebuild))
        renderMenu(title, items, focusIndex, rebuild)
        focusOption(focusIndex)
    }

    fun replaceCurrentMenu(
        title: String,
        items: List<Option>,
        focusIndex: Int = -1,
        rebuild: (() -> List<Option>)? = currentRebuild
    ) {
        val targetFocus = if (focusIndex >= 0) focusIndex else findFocusedOptionIndex()
        renderMenu(title, items, targetFocus, rebuild)
        focusOption(targetFocus)
    }

    fun setOptions(newOptions: List<Option>) {
        backStack.clear()
        renderMenu("设置", newOptions, 0, null)
    }

    private fun renderMenu(
        title: String,
        items: List<Option>,
        focusIndex: Int,
        rebuild: (() -> List<Option>)?
    ) {
        currentTitle = title
        currentRebuild = rebuild
        options.clear()
        options.addAll(items)

        val isSubMenu = backStack.isNotEmpty()
        backIcon.setImageResource(if (isSubMenu) R.drawable.icon_back else R.drawable.icon_close)
        titleView.text = title
        if (isSubMenu) {
            breadcrumbView.text = backStack.joinToString(" › ") { it.title }
            breadcrumbView.visibility = View.VISIBLE
        } else {
            breadcrumbView.visibility = View.GONE
        }

        mainAdapter?.notifyDataSetChanged()
        if (options.isNotEmpty()) {
            val adapterPos = focusIndex.coerceIn(0, options.lastIndex)
            recyclerView.scrollToPosition(adapterPos)
        }
    }

    fun show(focusIndex: Int = 0) {
        visibility = View.VISIBLE
        focusOption(focusIndex)
    }

    private fun focusOption(optionIndex: Int) {
        if (options.isEmpty()) {
            backButton.requestFocus()
            return
        }
        val adapterPos = optionIndex.coerceIn(0, options.lastIndex)
        recyclerView.scrollToPosition(adapterPos)
        recyclerView.post {
            recyclerView.findViewHolderForAdapterPosition(adapterPos)?.itemView?.requestFocus()
                ?: recyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                ?: backButton.requestFocus()
        }
    }

    private fun findFocusedOptionIndex(): Int {
        val focused = findFocus() ?: return 0
        val holder = recyclerView.findContainingViewHolder(focused) ?: return 0
        return holder.bindingAdapterPosition.coerceAtLeast(0)
    }

    fun popOrHide() {
        if (backStack.isNotEmpty()) {
            val prev = backStack.removeLast()
            val freshItems = prev.rebuild?.invoke() ?: prev.options
            renderMenu(prev.title, freshItems, prev.focusIndex, prev.rebuild)
            focusOption(prev.focusIndex)
        } else {
            hide()
        }
    }

    fun hide() {
        backStack.clear()
        currentRebuild = null
        visibility = View.GONE
        onDismiss?.invoke()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    popOrHide()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (findFocus() != backButton) {
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val focused = findFocus()
                    val holder = focused?.let { recyclerView.findContainingViewHolder(it) }
                    if (holder != null && holder.bindingAdapterPosition >= options.lastIndex) {
                        return true
                    }
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    val focused = findFocus()
                    val holder = focused?.let { recyclerView.findContainingViewHolder(it) }
                    if (holder != null && holder.bindingAdapterPosition == 0) {
                        backButton.requestFocus()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class OptionAdapter : RecyclerView.Adapter<OptionAdapter.ItemVH>() {

        inner class ItemVH(
            val row: LinearLayout,
            val icon: AppCompatImageView,
            val primary: TextView,
            val valueText: TextView,
            val togglePill: TextView,
            val more: AppCompatImageView,
            val check: AppCompatImageView
        ) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ItemVH {
            val ctx = parent.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                minimumHeight = ctx.dp(54f)
                nextFocusLeftId = R.id.view_button
                setPadding(ctx.dp(14f), ctx.dp(11f), ctx.dp(14f), ctx.dp(11f))
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(ctx.dp(10f), ctx.dp(2f), ctx.dp(10f), ctx.dp(2f))
                }
            }

            val icon = AppCompatImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(ctx.dp(24f), ctx.dp(24f)).apply {
                    marginEnd = ctx.dp(12f)
                }
            }
            val primary = TextView(ctx).apply {
                textSize = 18.5f
                setTextColor(ThemePalette.textBodyColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val valueText = TextView(ctx).apply {
                textSize = 16f
                setTextColor(ThemePalette.textMutedColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = ctx.dp(150f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = ctx.dp(10f)
                }
            }
            val togglePill = TextView(ctx).apply {
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(ctx.dp(12f), ctx.dp(4f), ctx.dp(12f), ctx.dp(4f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = ctx.dp(10f)
                }
            }
            val more = AppCompatImageView(ctx).apply {
                setImageResource(R.drawable.icon_arrow_right)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(18f), ctx.dp(18f)).apply {
                    marginStart = ctx.dp(6f)
                }
            }
            val check = AppCompatImageView(ctx).apply {
                setImageResource(R.drawable.icon_check)
                layoutParams = LinearLayout.LayoutParams(ctx.dp(22f), ctx.dp(22f)).apply {
                    marginStart = ctx.dp(8f)
                }
            }

            row.addView(icon)
            row.addView(primary)
            row.addView(valueText)
            row.addView(togglePill)
            row.addView(more)
            row.addView(check)

            return ItemVH(row, icon, primary, valueText, togglePill, more, check)
        }

        override fun onBindViewHolder(holder: ItemVH, position: Int) {
            val ctx = holder.row.context
            val opt = options[position]

            if (opt.iconRes != 0) {
                holder.icon.visibility = View.VISIBLE
                holder.icon.setImageResource(opt.iconRes)
            } else {
                holder.icon.visibility = View.GONE
            }

            holder.primary.text = opt.title
            holder.primary.setTypeface(null, if (opt.iconRes != 0 || opt.isChecked) Typeface.BOLD else Typeface.NORMAL)

            val toggle = opt.toggleState
            if (toggle != null) {
                holder.valueText.visibility = View.GONE
                holder.togglePill.visibility = View.VISIBLE
                holder.togglePill.text = if (toggle) "开" else "关"
            } else {
                holder.togglePill.visibility = View.GONE
                if (opt.value.isNotEmpty()) {
                    holder.valueText.visibility = View.VISIBLE
                    holder.valueText.text = opt.value
                } else {
                    holder.valueText.visibility = View.GONE
                }
            }

            holder.more.visibility = if (opt.hasSubmenu) View.VISIBLE else View.GONE
            holder.check.visibility = if (opt.isChecked) View.VISIBLE else View.GONE

            val normalBg = ThemePalette.roundedDrawable(
                fillColor = if (opt.isChecked) Color.parseColor("#16FFFFFF") else Color.TRANSPARENT,
                cornerRadiusPx = ctx.dpF(10f)
            )
            val focusedBg = ThemePalette.roundedDrawable(
                fillColor = ThemePalette.focusHighlightColor(ctx),
                cornerRadiusPx = ctx.dpF(10f)
            )

            fun applyVisualState(focused: Boolean) {
                holder.row.background = if (focused) focusedBg else normalBg
                holder.icon.setColorFilter(if (focused) Color.WHITE else Color.parseColor("#D8FFFFFF"))
                holder.primary.setTextColor(
                    when {
                        focused -> Color.WHITE
                        opt.isChecked -> ThemePalette.accentTextColor(ctx)
                        else -> ThemePalette.textBodyColor
                    }
                )
                holder.valueText.setTextColor(
                    if (focused) Color.parseColor("#F2FFFFFF") else ThemePalette.textMutedColor
                )
                if (toggle != null) {
                    val pillFill = when {
                        focused && toggle -> Color.parseColor("#4DFFFFFF")
                        focused -> Color.parseColor("#29FFFFFF")
                        toggle -> ThemePalette.activeHighlightColor(ctx)
                        else -> Color.parseColor("#1EFFFFFF")
                    }
                    holder.togglePill.background = ThemePalette.roundedDrawable(
                        fillColor = pillFill,
                        cornerRadiusPx = ctx.dpF(10f)
                    )
                    holder.togglePill.setTextColor(
                        when {
                            focused || toggle -> Color.WHITE
                            else -> Color.parseColor("#99FFFFFF")
                        }
                    )
                    holder.togglePill.setTypeface(null, if (toggle) Typeface.BOLD else Typeface.NORMAL)
                }
                holder.more.setColorFilter(
                    if (focused) Color.WHITE else Color.parseColor("#88FFFFFF")
                )
                holder.check.setColorFilter(
                    if (focused) Color.WHITE else ThemePalette.accentTextColor(ctx)
                )
            }

            applyVisualState(holder.row.hasFocus())
            holder.row.setOnFocusChangeListener { _, hasFocus ->
                applyVisualState(hasFocus)
            }
            holder.row.setOnClickListener { opt.onClick() }
        }

        override fun getItemCount(): Int = options.size
    }
}
