package tv.bbll.revive.ui.view.exoplayer

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.R
import tv.bbll.revive.model.common.PlayerSettingModel

/**
 * In-player right-side floating settings drawer matching the original BBLL layout:
 * circular close/back button on the left + frosted dark-grey drawer using
 * cell_player_setting_head.xml and cell_player_setting.xml.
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
        val onClick: () -> Unit
    )

    private data class MenuPage(
        val title: String,
        val options: List<Option>,
        val focusIndex: Int = 0
    )

    @JvmField
    val mainSettingList: MutableList<PlayerSettingModel> = mutableListOf()

    @JvmField
    var mainAdapter: RecyclerView.Adapter<*>? = null

    private val backStack = ArrayDeque<MenuPage>()
    private var currentTitle: String = "设置"
    private val options = mutableListOf<Option>()
    private val recyclerView: RecyclerView
    private val backButton: View
    private val backIcon: AppCompatImageView

    var onDismiss: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.parseColor("#66000000"))
        isFocusable = true
        isClickable = true

        val rowContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.TOP
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        val backView = LayoutInflater.from(context).inflate(R.layout.view_back, rowContainer, false)
        backButton = backView.findViewById(R.id.view_button)
        backIcon = backView.findViewById(R.id.icon_back)
        backIcon.setImageResource(R.drawable.icon_close)
        backButton.setOnClickListener { popOrHide() }
        rowContainer.addView(backView)

        val drawerWidth = runCatching { resources.getDimensionPixelSize(R.dimen.px650) }
            .getOrDefault((360 * resources.displayMetrics.density).toInt())
        val drawer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(drawerWidth, LinearLayout.LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.parseColor("#DC2C2E34"))
        }

        recyclerView = RecyclerView(context).apply {
            id = R.id.recyclerView
            layoutManager = LinearLayoutManager(context)
            nextFocusLeftId = R.id.view_button
            clipToPadding = false
            setPadding(0, 0, 0, (24 * resources.displayMetrics.density).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        backButton.nextFocusRightId = R.id.recyclerView

        val adapter = OptionAdapter()
        mainAdapter = adapter
        recyclerView.adapter = adapter
        drawer.addView(recyclerView)

        rowContainer.addView(drawer)
        addView(rowContainer)
    }

    fun showRootMenu(title: String, items: List<Option>, focusIndex: Int = 0) {
        backStack.clear()
        renderMenu(title, items, focusIndex)
        show(focusIndex)
    }

    fun pushSubMenu(title: String, items: List<Option>, focusIndex: Int = 0) {
        val currentFocusPos = findFocusedOptionIndex()
        backStack.addLast(MenuPage(currentTitle, options.toList(), currentFocusPos))
        renderMenu(title, items, focusIndex)
        focusOption(focusIndex)
    }

    fun replaceCurrentMenu(title: String, items: List<Option>, focusIndex: Int = -1) {
        val targetFocus = if (focusIndex >= 0) focusIndex else findFocusedOptionIndex()
        renderMenu(title, items, targetFocus)
        focusOption(targetFocus)
    }

    fun setOptions(newOptions: List<Option>) {
        backStack.clear()
        renderMenu("设置", newOptions, 0)
    }

    private fun renderMenu(title: String, items: List<Option>, focusIndex: Int) {
        currentTitle = title
        options.clear()
        options.addAll(items)
        backIcon.setImageResource(if (backStack.isEmpty()) R.drawable.icon_close else R.drawable.icon_back)
        mainAdapter?.notifyDataSetChanged()
        val adapterPos = (focusIndex + 1).coerceIn(1, options.size.coerceAtLeast(1))
        recyclerView.scrollToPosition(adapterPos)
    }

    fun show(focusIndex: Int = 0) {
        visibility = View.VISIBLE
        focusOption(focusIndex)
    }

    private fun focusOption(optionIndex: Int) {
        val adapterPos = (optionIndex + 1).coerceIn(1, options.size.coerceAtLeast(1))
        recyclerView.scrollToPosition(adapterPos)
        recyclerView.post {
            recyclerView.findViewHolderForAdapterPosition(adapterPos)?.itemView?.requestFocus()
                ?: recyclerView.findViewHolderForAdapterPosition(1)?.itemView?.requestFocus()
                ?: backButton.requestFocus()
        }
    }

    private fun findFocusedOptionIndex(): Int {
        val focused = findFocus() ?: return 0
        val holder = recyclerView.findContainingViewHolder(focused) ?: return 0
        return (holder.bindingAdapterPosition - 1).coerceAtLeast(0)
    }

    fun popOrHide() {
        if (backStack.isNotEmpty()) {
            val prev = backStack.removeLast()
            renderMenu(prev.title, prev.options, prev.focusIndex)
            focusOption(prev.focusIndex)
        } else {
            hide()
        }
    }

    fun hide() {
        backStack.clear()
        visibility = View.GONE
        onDismiss?.invoke()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            popOrHide()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class OptionAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val TYPE_HEAD = 0
        private val TYPE_ITEM = 1

        inner class HeadVH(view: View) : RecyclerView.ViewHolder(view) {
            val title: AppCompatTextView = view.findViewById(R.id.textView)
        }

        inner class ItemVH(view: View) : RecyclerView.ViewHolder(view) {
            val clickView: View = view.findViewById(R.id.click_view)
            val icon: AppCompatImageView = view.findViewById(R.id.imageView)
            val primary: AppCompatTextView = view.findViewById(R.id.text_view_primary)
            val sub: AppCompatTextView = view.findViewById(R.id.text_view_sub)
            val more: AppCompatImageView = view.findViewById(R.id.icon_more)
            val check: AppCompatImageView = view.findViewById(R.id.icon_check)
        }

        override fun getItemViewType(position: Int): Int = if (position == 0) TYPE_HEAD else TYPE_ITEM

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == TYPE_HEAD) {
                val view = inflater.inflate(R.layout.cell_player_setting_head, parent, false)
                HeadVH(view)
            } else {
                val view = inflater.inflate(R.layout.cell_player_setting, parent, false)
                val vh = ItemVH(view)
                vh.clickView.setBackgroundColor(Color.TRANSPARENT)
                vh.clickView.setOnFocusChangeListener { v, hasFocus ->
                    v.setBackgroundColor(
                        if (hasFocus) tv.bbll.revive.util.ThemePalette.focusHighlightColor(v.context)
                        else Color.TRANSPARENT
                    )
                }
                vh
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            if (holder is HeadVH) {
                holder.title.text = currentTitle
                holder.title.setTextColor(Color.WHITE)
                return
            }
            val vh = holder as ItemVH
            val opt = options[position - 1]
            if (opt.iconRes != 0) {
                vh.icon.visibility = View.VISIBLE
                vh.icon.setImageResource(opt.iconRes)
                vh.icon.setColorFilter(Color.WHITE)
            } else {
                vh.icon.visibility = View.GONE
            }
            vh.primary.text = opt.title
            vh.primary.setTextColor(Color.WHITE)
            if (opt.value.isNotEmpty()) {
                vh.sub.visibility = View.VISIBLE
                vh.sub.text = opt.value
                vh.sub.setTextColor(Color.parseColor("#CCFFFFFF"))
            } else {
                vh.sub.visibility = View.GONE
            }
            vh.more.visibility = if (opt.hasSubmenu) View.VISIBLE else View.GONE
            vh.more.setColorFilter(Color.WHITE)
            vh.check.visibility = if (opt.isChecked) View.VISIBLE else View.GONE
            vh.check.setColorFilter(Color.WHITE)
            vh.clickView.setOnClickListener { opt.onClick() }
        }

        override fun getItemCount(): Int = options.size + 1
    }
}
