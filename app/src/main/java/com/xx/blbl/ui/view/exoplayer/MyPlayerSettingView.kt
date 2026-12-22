package com.xx.blbl.ui.view.exoplayer

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xx.blbl.R
import com.xx.blbl.model.common.PlayerSettingModel

/**
 * In-player settings overlay (quality, speed, codec, danmaku, skip intro/outro).
 * Exposes mainSettingList / mainAdapter fields so SkipIntroOutroBridge can also integrate cleanly.
 */
class MyPlayerSettingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    data class Option(val title: String, val value: String, val onClick: () -> Unit)

    @JvmField
    val mainSettingList: MutableList<PlayerSettingModel> = mutableListOf()

    @JvmField
    var mainAdapter: RecyclerView.Adapter<*>? = null

    private val options = mutableListOf<Option>()
    private val recyclerView: RecyclerView

    var onDismiss: (() -> Unit)? = null

    init {
        setBackgroundColor(Color.parseColor("#CC000000"))
        isFocusable = true
        isClickable = true

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
            layoutParams = LayoutParams(600, LayoutParams.MATCH_PARENT, Gravity.END)
            setBackgroundColor(Color.parseColor("#E6181A20"))
        }

        val header = TextView(context).apply {
            text = "播放设置"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(16, 16, 16, 24)
        }
        panel.addView(header)

        recyclerView = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val adapter = OptionAdapter()
        mainAdapter = adapter
        recyclerView.adapter = adapter
        panel.addView(recyclerView)
        addView(panel)
    }

    fun setOptions(newOptions: List<Option>) {
        options.clear()
        options.addAll(newOptions)
        mainAdapter?.notifyDataSetChanged()
    }

    fun show() {
        visibility = View.VISIBLE
        recyclerView.post {
            recyclerView.getChildAt(0)?.requestFocus() ?: requestFocus()
        }
    }

    fun hide() {
        visibility = View.GONE
        onDismiss?.invoke()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            hide()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private inner class OptionAdapter : RecyclerView.Adapter<OptionAdapter.VH>() {
        inner class VH(val root: LinearLayout, val title: TextView, val sub: TextView) : RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.cell_background)
                setPadding(24, 20, 24, 20)
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 6, 0, 6) }
            }
            val title = TextView(parent.context).apply {
                textSize = 18f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val sub = TextView(parent.context).apply {
                textSize = 16f
                setTextColor(Color.parseColor("#FFB0BEC5"))
            }
            row.addView(title)
            row.addView(sub)
            return VH(row, title, sub)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val opt = options[position]
            holder.title.text = opt.title
            holder.sub.text = opt.value
            holder.root.setOnClickListener { opt.onClick() }
        }

        override fun getItemCount(): Int = options.size
    }
}
