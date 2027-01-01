package tv.bbll.revive.ui.dialog.profile

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import tv.bbll.revive.R
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.VideoDateFilter
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Unified TV start/end Year+Month+Day range filter dialog for a UP host's video archive.
 * Extracted from [tv.bbll.revive.ui.dialog.UserProfileDialog] with explicit 2D D-pad focus links.
 */
object VideoDateFilterDialog {

    fun show(
        context: Context,
        timestamps: List<Long>,
        videosHasMore: Boolean,
        initialStart: VideoDateFilter.DateBound?,
        initialEnd: VideoDateFilter.DateBound?,
        onApply: (start: VideoDateFilter.DateBound?, end: VideoDateFilter.DateBound?) -> Unit
    ) {
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        var draftStartYear: Int? = initialStart?.year
        var draftStartMonth: Int? = initialStart?.month
        var draftStartDay: Int? = if (initialStart?.month != null) initialStart.day else null
        var draftEndYear: Int? = initialEnd?.year
        var draftEndMonth: Int? = initialEnd?.month
        var draftEndDay: Int? = if (initialEnd?.month != null) initialEnd.day else null

        val dialog = TvDialogs.createDialog(context)
        val panel = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 14f,
            bgColor = ThemePalette.surfacePanelColor,
            strokeColor = ThemePalette.borderSubtleColor,
            strokeWidthDp = 1f,
            padHDp = 24f,
            padVDp = 20f
        )

        panel.addView(TextView(context).apply {
            text = "按起止时间筛选投稿"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(6f) }
        })

        val previewTv = TextView(context).apply {
            textSize = 13f
            setTextColor(ThemePalette.textHintColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(16f) }
        }
        panel.addView(previewTv)

        fun applyChipBg(chip: TextView) {
            val bgColor = when {
                !chip.isEnabled -> ThemePalette.surfaceChipDisabledColor
                chip.hasFocus() -> focusColor
                else -> ThemePalette.surfaceChipColor
            }
            chip.background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = context.dpF(10f)
            }
        }

        fun makeFieldChip(
            textSp: Float = 14.5f,
            padHDp: Float = 12f,
            padVDp: Float = 9f,
            onClick: () -> Unit
        ): TextView = TextView(context).apply {
            id = View.generateViewId()
            textSize = textSp
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 1
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(context.dp(padHDp), context.dp(padVDp), context.dp(padHDp), context.dp(padVDp))
            applyChipBg(this)
            setOnFocusChangeListener { v, _ -> applyChipBg(v as TextView) }
            setOnClickListener { onClick() }
        }

        fun setChipEnabled(chip: TextView, enabled: Boolean) {
            chip.isEnabled = enabled
            chip.isFocusable = enabled
            chip.isClickable = enabled
            val color = if (enabled) Color.WHITE else Color.parseColor("#66FFFFFF")
            chip.setTextColor(color)
            chip.compoundDrawablePadding = context.dp(4f)
            chip.setCompoundDrawablesRelativeWithIntrinsicBounds(
                0,
                0,
                if (enabled) R.drawable.ic_chevron_down_small else 0,
                0
            )
            TextViewCompat.setCompoundDrawableTintList(chip, android.content.res.ColorStateList.valueOf(color))
            applyChipBg(chip)
        }

        lateinit var startYearBtn: TextView
        lateinit var startMonthBtn: TextView
        lateinit var startDayBtn: TextView
        lateinit var endYearBtn: TextView
        lateinit var endMonthBtn: TextView
        lateinit var endDayBtn: TextView
        lateinit var confirmBtn: TextView
        lateinit var resetBtn: TextView
        lateinit var cancelBtn: TextView

        fun clampDay(year: Int?, month: Int?, day: Int?): Int? {
            if (year == null || month == null || day == null) return null
            return day.coerceIn(1, VideoDateFilter.daysInMonth(year, month))
        }

        fun updateDraftUi() {
            draftStartDay = clampDay(draftStartYear, draftStartMonth, draftStartDay)
            draftEndDay = clampDay(draftEndYear, draftEndMonth, draftEndDay)

            val sBound = draftStartYear?.let { VideoDateFilter.DateBound(it, draftStartMonth, draftStartDay) }
            val eBound = draftEndYear?.let { VideoDateFilter.DateBound(it, draftEndMonth, draftEndDay) }

            startYearBtn.text = if (draftStartYear == null) "不限" else "${draftStartYear}年"
            setChipEnabled(startYearBtn, true)
            if (draftStartYear == null) {
                startMonthBtn.text = "--"
                setChipEnabled(startMonthBtn, false)
                startDayBtn.text = "--"
                setChipEnabled(startDayBtn, false)
            } else {
                startMonthBtn.text = if (draftStartMonth == null) "不选月" else "${draftStartMonth}月"
                setChipEnabled(startMonthBtn, true)
                if (draftStartMonth == null) {
                    startDayBtn.text = "--"
                    setChipEnabled(startDayBtn, false)
                } else {
                    startDayBtn.text = if (draftStartDay == null) "不选日" else "${draftStartDay}日"
                    setChipEnabled(startDayBtn, true)
                }
            }

            endYearBtn.text = if (draftEndYear == null) "现在" else "${draftEndYear}年"
            setChipEnabled(endYearBtn, true)
            if (draftEndYear == null) {
                endMonthBtn.text = "--"
                setChipEnabled(endMonthBtn, false)
                endDayBtn.text = "--"
                setChipEnabled(endDayBtn, false)
            } else {
                endMonthBtn.text = if (draftEndMonth == null) "不选月" else "${draftEndMonth}月"
                setChipEnabled(endMonthBtn, true)
                if (draftEndMonth == null) {
                    endDayBtn.text = "--"
                    setChipEnabled(endDayBtn, false)
                } else {
                    endDayBtn.text = if (draftEndDay == null) "不选日" else "${draftEndDay}日"
                    setChipEnabled(endDayBtn, true)
                }
            }

            val (normS, normE) = VideoDateFilter.normalizeBounds(sBound, eBound)
            previewTv.text = if (normS == null && normE == null) {
                "当前范围：全部时间（不筛选）"
            } else {
                "当前范围：${VideoDateFilter.formatStartBound(normS)}  ～  ${VideoDateFilter.formatEndBound(normE)}"
            }

            // Explicit 2D focus links
            startYearBtn.nextFocusRightId = if (startMonthBtn.isEnabled) startMonthBtn.id else startYearBtn.id
            startYearBtn.nextFocusDownId = endYearBtn.id
            startMonthBtn.nextFocusLeftId = startYearBtn.id
            startMonthBtn.nextFocusRightId = if (startDayBtn.isEnabled) startDayBtn.id else startMonthBtn.id
            startMonthBtn.nextFocusDownId = if (endMonthBtn.isEnabled) endMonthBtn.id else endYearBtn.id
            startDayBtn.nextFocusLeftId = startMonthBtn.id
            startDayBtn.nextFocusRightId = startDayBtn.id
            startDayBtn.nextFocusDownId = when {
                endDayBtn.isEnabled -> endDayBtn.id
                endMonthBtn.isEnabled -> endMonthBtn.id
                else -> endYearBtn.id
            }

            endYearBtn.nextFocusUpId = startYearBtn.id
            endYearBtn.nextFocusRightId = if (endMonthBtn.isEnabled) endMonthBtn.id else endYearBtn.id
            endYearBtn.nextFocusDownId = confirmBtn.id
            endMonthBtn.nextFocusUpId = if (startMonthBtn.isEnabled) startMonthBtn.id else startYearBtn.id
            endMonthBtn.nextFocusLeftId = endYearBtn.id
            endMonthBtn.nextFocusRightId = if (endDayBtn.isEnabled) endDayBtn.id else endMonthBtn.id
            endMonthBtn.nextFocusDownId = resetBtn.id
            endDayBtn.nextFocusUpId = when {
                startDayBtn.isEnabled -> startDayBtn.id
                startMonthBtn.isEnabled -> startMonthBtn.id
                else -> startYearBtn.id
            }
            endDayBtn.nextFocusLeftId = endMonthBtn.id
            endDayBtn.nextFocusRightId = endDayBtn.id
            endDayBtn.nextFocusDownId = cancelBtn.id

            confirmBtn.nextFocusUpId = endYearBtn.id
            resetBtn.nextFocusUpId = if (endMonthBtn.isEnabled) endMonthBtn.id else endYearBtn.id
            cancelBtn.nextFocusUpId = when {
                endDayBtn.isEnabled -> endDayBtn.id
                endMonthBtn.isEnabled -> endMonthBtn.id
                else -> endYearBtn.id
            }
        }

        fun buildBoundRow(
            label: String,
            yearBtn: TextView,
            monthBtn: TextView,
            dayBtn: TextView
        ): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(12f) }

            addView(TextView(context).apply {
                text = label
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#E6FFFFFF"))
                layoutParams = LinearLayout.LayoutParams(context.dp(74f), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            yearBtn.layoutParams = LinearLayout.LayoutParams(context.dp(116f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(8f)
            }
            monthBtn.layoutParams = LinearLayout.LayoutParams(context.dp(92f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(8f)
            }
            dayBtn.layoutParams = LinearLayout.LayoutParams(context.dp(92f), LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(yearBtn)
            addView(monthBtn)
            addView(dayBtn)
        }

        startYearBtn = makeFieldChip {
            val yearOpts = VideoDateFilter.buildYearOptions(timestamps, videosHasMore, isEndBound = false)
            val curIdx = yearOpts.indexOfFirst { it.year == draftStartYear }.coerceAtLeast(0)
            TvDialogs.showOptionList(context, "起始年份", yearOpts.map { it.label }, curIdx) { idx ->
                val chosen = yearOpts.getOrNull(idx)?.year
                draftStartYear = chosen
                if (chosen == null) {
                    draftStartMonth = null
                    draftStartDay = null
                }
                updateDraftUi()
                startYearBtn.requestFocus()
            }
        }
        startMonthBtn = makeFieldChip(textSp = 14f, padHDp = 10f, padVDp = 9f) {
            val y = draftStartYear ?: return@makeFieldChip
            val monthOpts = VideoDateFilter.buildMonthOptions(y, timestamps, videosHasMore, isEndBound = false)
            val curIdx = monthOpts.indexOfFirst { it.month == draftStartMonth }.coerceAtLeast(0)
            TvDialogs.showOptionList(context, "起始月份 · ${y}年", monthOpts.map { it.label }, curIdx) { idx ->
                val chosen = monthOpts.getOrNull(idx)?.month
                draftStartMonth = chosen
                if (chosen == null) draftStartDay = null
                updateDraftUi()
                startMonthBtn.requestFocus()
            }
        }
        startDayBtn = makeFieldChip(textSp = 14f, padHDp = 10f, padVDp = 9f) {
            val y = draftStartYear ?: return@makeFieldChip
            val m = draftStartMonth ?: return@makeFieldChip
            val dayOpts = VideoDateFilter.buildDayOptions(y, m, timestamps, videosHasMore, isEndBound = false)
            val curIdx = dayOpts.indexOfFirst { it.day == draftStartDay }.coerceAtLeast(0)
            TvDialogs.showOptionList(context, "起始日期 · ${y}年${m}月", dayOpts.map { it.label }, curIdx) { idx ->
                draftStartDay = dayOpts.getOrNull(idx)?.day
                updateDraftUi()
                startDayBtn.requestFocus()
            }
        }
        endYearBtn = makeFieldChip {
            val yearOpts = VideoDateFilter.buildYearOptions(timestamps, videosHasMore, isEndBound = true)
            val curIdx = yearOpts.indexOfFirst { it.year == draftEndYear }.coerceAtLeast(0)
            TvDialogs.showOptionList(context, "结束年份", yearOpts.map { it.label }, curIdx) { idx ->
                val chosen = yearOpts.getOrNull(idx)?.year
                draftEndYear = chosen
                if (chosen == null) {
                    draftEndMonth = null
                    draftEndDay = null
                }
                updateDraftUi()
                endYearBtn.requestFocus()
            }
        }
        endMonthBtn = makeFieldChip(textSp = 14f, padHDp = 10f, padVDp = 9f) {
            val y = draftEndYear ?: return@makeFieldChip
            val monthOpts = VideoDateFilter.buildMonthOptions(y, timestamps, videosHasMore, isEndBound = true)
            val curIdx = monthOpts.indexOfFirst { it.month == draftEndMonth }.coerceAtLeast(0)
            TvDialogs.showOptionList(context, "结束月份 · ${y}年", monthOpts.map { it.label }, curIdx) { idx ->
                val chosen = monthOpts.getOrNull(idx)?.month
                draftEndMonth = chosen
                if (chosen == null) draftEndDay = null
                updateDraftUi()
                endMonthBtn.requestFocus()
            }
        }
        endDayBtn = makeFieldChip(textSp = 14f, padHDp = 10f, padVDp = 9f) {
            val y = draftEndYear ?: return@makeFieldChip
            val m = draftEndMonth ?: return@makeFieldChip
            val dayOpts = VideoDateFilter.buildDayOptions(y, m, timestamps, videosHasMore, isEndBound = true)
            val curIdx = dayOpts.indexOfFirst { it.day == draftEndDay }.coerceAtLeast(0)
            TvDialogs.showOptionList(context, "结束日期 · ${y}年${m}月", dayOpts.map { it.label }, curIdx) { idx ->
                draftEndDay = dayOpts.getOrNull(idx)?.day
                updateDraftUi()
                endDayBtn.requestFocus()
            }
        }

        panel.addView(buildBoundRow("起始时间", startYearBtn, startMonthBtn, startDayBtn))
        panel.addView(buildBoundRow("结束时间", endYearBtn, endMonthBtn, endDayBtn))

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(10f) }
        }

        confirmBtn = TvDialogs.makeActionButton(
            context = context,
            label = "确认筛选",
            normalColor = activeColor,
            focusColor = focusColor,
            padHDp = 20f,
            padVDp = 10f,
            textSp = 15f
        ) {
            val sBound = draftStartYear?.let { VideoDateFilter.DateBound(it, draftStartMonth, draftStartDay) }
            val eBound = draftEndYear?.let { VideoDateFilter.DateBound(it, draftEndMonth, draftEndDay) }
            dialog.dismiss()
            onApply(sBound, eBound)
        }.apply {
            id = View.generateViewId()
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(10f) }
        }

        resetBtn = TvDialogs.makeActionButton(
            context = context,
            label = "重置全部",
            normalColor = ThemePalette.surfaceCardFocusedColor,
            focusColor = focusColor,
            padHDp = 18f,
            padVDp = 10f,
            textSp = 15f
        ) {
            dialog.dismiss()
            onApply(null, null)
        }.apply {
            id = View.generateViewId()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(10f) }
        }

        cancelBtn = TvDialogs.makeActionButton(
            context = context,
            label = "取消",
            normalColor = Color.parseColor("#26FFFFFF"),
            focusColor = focusColor,
            padHDp = 18f,
            padVDp = 10f,
            textSp = 15f
        ) {
            dialog.dismiss()
        }.apply {
            id = View.generateViewId()
        }

        confirmBtn.nextFocusRightId = resetBtn.id
        resetBtn.nextFocusLeftId = confirmBtn.id
        resetBtn.nextFocusRightId = cancelBtn.id
        cancelBtn.nextFocusLeftId = resetBtn.id

        actionsRow.addView(confirmBtn)
        actionsRow.addView(resetBtn)
        actionsRow.addView(cancelBtn)
        panel.addView(actionsRow)

        updateDraftUi()
        TvDialogs.showWithWidthRatio(dialog, panel, widthRatio = 0.44f, minWidthDp = 460f)
        startYearBtn.post { startYearBtn.requestFocus() }
    }
}
