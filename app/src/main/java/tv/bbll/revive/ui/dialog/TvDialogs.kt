package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.util.ThemePalette

/**
 * Unified TV-friendly dialog helpers handling Android TV sizing (post-show `window.setLayout`),
 * unified purple focus highlights ([ThemePalette.focusHighlightColor]), and D-pad ScrollView navigation.
 */
object TvDialogs {

    fun createDialog(context: Context): Dialog = Dialog(context).apply {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    fun createPanel(
        context: Context,
        cornerRadiusDp: Float = 14f,
        bgColor: Int = Color.parseColor("#F51E212B"),
        strokeColor: Int = Color.parseColor("#44FFFFFF"),
        strokeWidthDp: Float = 1.5f,
        padHDp: Float = 28f,
        padVDp: Float = 22f
    ): LinearLayout {
        val dp = context.resources.displayMetrics.density
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = cornerRadiusDp * dp
                setStroke((strokeWidthDp * dp).toInt().coerceAtLeast(1), strokeColor)
            }
            setPadding((padHDp * dp).toInt(), (padVDp * dp).toInt(), (padHDp * dp).toInt(), (padVDp * dp).toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    fun showWithWidthRatio(
        dialog: Dialog,
        content: View,
        widthRatio: Float,
        minWidthDp: Float = 0f
    ) {
        val dm = dialog.context.resources.displayMetrics
        dialog.setContentView(content)
        dialog.show()
        val targetW = (dm.widthPixels * widthRatio).toInt()
            .coerceAtLeast((minWidthDp * dm.density).toInt())
        dialog.window?.setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun attachDpadScroll(dialog: Dialog, scrollView: ScrollView, stepDp: Float = 120f) {
        val stepPx = (stepDp * dialog.context.resources.displayMetrics.density).toInt()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        scrollView.smoothScrollBy(0, stepPx)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        scrollView.smoothScrollBy(0, -stepPx)
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        }
    }

    fun makeActionButton(
        context: Context,
        label: String,
        normalColor: Int = Color.parseColor("#44FFFFFF"),
        focusColor: Int = ThemePalette.focusHighlightColor(context),
        padHDp: Float = 20f,
        padVDp: Float = 10f,
        textSp: Float = 16f,
        onClick: () -> Unit
    ): TextView {
        val dp = context.resources.displayMetrics.density
        val normalBg = GradientDrawable().apply {
            setColor(normalColor)
            cornerRadius = 8f * dp
        }
        val focusBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 8f * dp
        }
        return TextView(context).apply {
            text = label
            textSize = textSp
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setPadding((padHDp * dp).toInt(), (padVDp * dp).toInt(), (padHDp * dp).toInt(), (padVDp * dp).toInt())
            background = normalBg
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
            }
            setOnClickListener { onClick() }
        }
    }

    fun showOptionList(
        context: Context,
        title: String,
        options: List<String>,
        currentIndex: Int,
        onSelected: (Int) -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        val dialog = createDialog(context)
        val container = createPanel(
            context = context,
            cornerRadiusDp = 10f,
            bgColor = Color.parseColor("#F02A2D36"),
            strokeColor = Color.parseColor("#33FFFFFF"),
            strokeWidthDp = 1f,
            padHDp = 0f,
            padVDp = 14f
        )

        container.addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding((24f * dp).toInt(), (8f * dp).toInt(), (24f * dp).toInt(), (14f * dp).toInt())
        })

        val rv = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            val maxH = (420f * dp).toInt()
            val estH = (options.size * 56f * dp).toInt().coerceAtMost(maxH)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                estH
            )
        }

        val safeIdx = currentIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        rv.adapter = object : RecyclerView.Adapter<OptionVH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OptionVH {
                val tv = TextView(parent.context).apply {
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isClickable = true
                    setPadding((24f * dp).toInt(), (14f * dp).toInt(), (24f * dp).toInt(), (14f * dp).toInt())
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT
                    )
                    setOnFocusChangeListener { v, hasFocus ->
                        v.setBackgroundColor(
                            if (hasFocus) ThemePalette.focusHighlightColor(v.context)
                            else Color.TRANSPARENT
                        )
                    }
                }
                return OptionVH(tv)
            }

            override fun onBindViewHolder(holder: OptionVH, position: Int) {
                val label = options[position]
                holder.tv.text = if (position == safeIdx) "$label   ✓" else label
                holder.tv.setOnClickListener {
                    dialog.dismiss()
                    onSelected(position)
                }
            }

            override fun getItemCount(): Int = options.size
        }

        container.addView(rv)
        showWithWidthRatio(dialog, container, widthRatio = 0.42f, minWidthDp = 420f)
        rv.scrollToPosition(safeIdx)
        rv.post {
            rv.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
                ?: rv.getChildAt(0)?.requestFocus()
        }
    }

    fun showConfirm(
        context: Context,
        title: String,
        message: String,
        confirmLabel: String = "确定",
        cancelLabel: String = "取消",
        isDanger: Boolean = false,
        onConfirm: () -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        val dialog = createDialog(context)
        val container = createPanel(
            context = context,
            cornerRadiusDp = 12f,
            bgColor = Color.parseColor("#F02A2D34"),
            strokeColor = Color.parseColor("#33FFFFFF"),
            strokeWidthDp = 1f,
            padHDp = 24f,
            padVDp = 24f
        )

        container.addView(TextView(context).apply {
            text = title
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        container.addView(TextView(context).apply {
            text = message
            textSize = 15f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setPadding(0, (10f * dp).toInt(), 0, (18f * dp).toInt())
        })

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val cancelBtn = makeActionButton(context, cancelLabel) { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (12f * dp).toInt() }
        }
        val confirmBtn = makeActionButton(
            context = context,
            label = confirmLabel,
            normalColor = if (isDanger) Color.parseColor("#66E53935") else ThemePalette.activeHighlightColor(context),
            focusColor = if (isDanger) Color.parseColor("#FFE53935") else ThemePalette.focusHighlightColor(context)
        ) {
            dialog.dismiss()
            onConfirm()
        }
        row.addView(cancelBtn)
        row.addView(confirmBtn)
        container.addView(row)

        showWithWidthRatio(dialog, container, widthRatio = 0.44f, minWidthDp = 460f)
        confirmBtn.requestFocus()
    }

    fun showScrollableText(
        context: Context,
        title: String,
        body: CharSequence,
        hintText: String = "遥控器上下键滚动 · 确认/返回键关闭",
        closeLabel: String = "关闭",
        widthRatio: Float = 0.72f,
        mentions: List<Pair<String, String>> = emptyList(),
        onMentionClick: ((mid: String, name: String) -> Unit)? = null
    ) {
        val dm = context.resources.displayMetrics
        val dp = dm.density
        val dialog = createDialog(context)
        val container = createPanel(context, cornerRadiusDp = 16f, padHDp = 32f, padVDp = 24f)
        val focusColor = ThemePalette.focusHighlightColor(context)
        val hasMentions = mentions.isNotEmpty() && onMentionClick != null

        container.addView(TextView(context).apply {
            text = title
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, (14f * dp).toInt())
        })

        val scrollNormalBg = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = 8f * dp
        }
        val scrollFocusBg = GradientDrawable().apply {
            setColor(Color.parseColor("#18FFFFFF"))
            cornerRadius = 8f * dp
            setStroke((1.5f * dp).toInt().coerceAtLeast(1), focusColor)
        }
        val scrollHeightRatio = if (hasMentions) 0.44f else 0.56f
        val scroll = ScrollView(context).apply {
            id = View.generateViewId()
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET
            isFocusable = hasMentions
            background = scrollNormalBg
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (dm.heightPixels * scrollHeightRatio).toInt()
            )
            if (hasMentions) {
                setPadding((8f * dp).toInt(), (6f * dp).toInt(), (8f * dp).toInt(), (6f * dp).toInt())
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = if (hasFocus) scrollFocusBg else scrollNormalBg
                }
            }
            addView(TextView(context).apply {
                text = body
                textSize = 16f
                setTextColor(Color.parseColor("#E6ECF5"))
                setLineSpacing(6f * dp, 1f)
                setPadding(0, 0, (12f * dp).toInt(), (8f * dp).toInt())
            })
        }
        container.addView(scroll)

        val mentionButtons = mutableListOf<TextView>()
        if (hasMentions) {
            val mentionSectionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (14f * dp).toInt() }
            }
            mentionSectionRow.addView(TextView(context).apply {
                text = "提及的 UP 主"
                textSize = 14f
                setTextColor(Color.parseColor("#AABBCC"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (12f * dp).toInt() }
            })
            val mentionRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            mentions.forEach { (mid, name) ->
                val chipNormalBg = GradientDrawable().apply {
                    setColor(Color.parseColor("#38FFFFFF"))
                    cornerRadius = 16f * dp
                    setStroke((1f * dp).toInt().coerceAtLeast(1), Color.parseColor("#55FFFFFF"))
                }
                val chipFocusBg = GradientDrawable().apply {
                    setColor(focusColor)
                    cornerRadius = 16f * dp
                }
                val chip = TextView(context).apply {
                    id = View.generateViewId()
                    text = name
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                    background = chipNormalBg
                    setPadding((16f * dp).toInt(), (7f * dp).toInt(), (16f * dp).toInt(), (7f * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = (10f * dp).toInt() }
                    setOnFocusChangeListener { v, hasFocus ->
                        v.background = if (hasFocus) chipFocusBg else chipNormalBg
                    }
                    setOnClickListener {
                        dialog.dismiss()
                        onMentionClick?.invoke(mid, name)
                    }
                }
                mentionRow.addView(chip)
                mentionButtons.add(chip)
            }
            mentionSectionRow.addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(mentionRow)
            })
            container.addView(mentionSectionRow)
        }

        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (14f * dp).toInt() }
        }
        footerRow.addView(TextView(context).apply {
            text = hintText
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val closeBtn = makeActionButton(
            context = context,
            label = closeLabel,
            normalColor = if (hasMentions) Color.parseColor("#2AFFFFFF") else focusColor,
            focusColor = focusColor,
            padHDp = 32f,
            padVDp = 10f
        ) { dialog.dismiss() }.apply {
            id = View.generateViewId()
            setTypeface(null, Typeface.BOLD)
            isFocusableInTouchMode = true
        }
        footerRow.addView(closeBtn)
        container.addView(footerRow)

        if (hasMentions) {
            val firstMentionId = mentionButtons.first().id
            scroll.nextFocusDownId = firstMentionId
            closeBtn.nextFocusUpId = firstMentionId
            mentionButtons.forEachIndexed { idx, chip ->
                chip.nextFocusLeftId = if (idx > 0) mentionButtons[idx - 1].id else chip.id
                chip.nextFocusRightId = if (idx < mentionButtons.lastIndex) mentionButtons[idx + 1].id else chip.id
                chip.nextFocusUpId = scroll.id
                chip.nextFocusDownId = closeBtn.id
            }
        } else {
            attachDpadScroll(dialog, scroll)
        }

        showWithWidthRatio(dialog, container, widthRatio = widthRatio)
        if (hasMentions) {
            mentionButtons.first().requestFocus()
        } else {
            closeBtn.requestFocus()
        }
    }

    private class OptionVH(val tv: TextView) : RecyclerView.ViewHolder(tv)
}
