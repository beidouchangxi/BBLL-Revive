package com.xx.blbl.ui.view.keyboard

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.xx.blbl.R

class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onKeyInput: ((String) -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onClear: (() -> Unit)? = null
    var onSearch: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        topBar.addView(makeActionKey("清空") { onClear?.invoke() })
        topBar.addView(makeActionKey("退格") { onBackspace?.invoke() })
        topBar.addView(makeActionKey("搜索") { onSearch?.invoke() })
        addView(topBar)

        val keys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"
        val grid = GridLayout(context).apply {
            columnCount = 6
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        for (ch in keys) {
            val tv = TextView(context).apply {
                text = ch.toString()
                textSize = 18f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                setBackgroundResource(R.drawable.key_select_selector)
                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(4, 4, 4, 4)
                }
                layoutParams = lp
                setOnClickListener { onKeyInput?.invoke(ch.toString()) }
            }
            grid.addView(tv)
        }
        addView(grid)
    }

    private fun makeActionKey(label: String, action: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setBackgroundResource(R.drawable.key_select_selector)
            setPadding(12, 16, 12, 16)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 4, 4, 8)
            }
            setOnClickListener { action() }
        }
    }
}
