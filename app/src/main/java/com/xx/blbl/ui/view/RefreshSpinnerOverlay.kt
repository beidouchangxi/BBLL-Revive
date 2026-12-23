package com.xx.blbl.ui.view

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar

/**
 * Floating circular refresh spinner overlay matching original BBLL refresh feedback
 * without blanking out the existing content list.
 */
object RefreshSpinnerOverlay {

    private const val TAG_SPINNER = "bbll_refresh_spinner_overlay"

    fun show(root: View?) {
        val host = root as? ViewGroup ?: return
        val existing = host.findViewWithTag<View>(TAG_SPINNER)
        if (existing != null) {
            existing.animate().cancel()
            existing.alpha = 1f
            existing.visibility = View.VISIBLE
            existing.bringToFront()
            return
        }
        val ctx = host.context
        val dp = ctx.resources.displayMetrics.density
        val size = (64f * dp).toInt()
        val pad = (14f * dp).toInt()
        val badge = FrameLayout(ctx).apply {
            tag = TAG_SPINNER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CC1E2028"))
            }
            elevation = 12f * dp
            setPadding(pad, pad, pad, pad)
            val pb = ProgressBar(ctx).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(Color.parseColor("#FFFB7299"))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            addView(pb)
        }
        val lp: ViewGroup.LayoutParams = when (host) {
            is androidx.constraintlayout.widget.ConstraintLayout ->
                androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(size, size).apply {
                    topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                    bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                    startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                    endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                }
            else -> FrameLayout.LayoutParams(size, size, Gravity.CENTER)
        }
        host.addView(badge, lp)
        badge.alpha = 0f
        badge.animate().alpha(1f).setDuration(120L).start()
    }

    fun hide(root: View?) {
        val host = root as? ViewGroup ?: return
        val existing = host.findViewWithTag<View>(TAG_SPINNER) ?: return
        existing.animate().cancel()
        existing.animate()
            .alpha(0f)
            .setDuration(150L)
            .withEndAction { existing.visibility = View.GONE }
            .start()
    }
}
