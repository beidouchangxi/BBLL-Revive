package tv.bbll.revive.ui.view

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import tv.bbll.revive.util.ThemePalette

/**
 * Shared interface for top-level tab fragments so left-sidebar re-click and
 * top sub-tab re-click always invoke the exact same refresh & spinner animation.
 */
interface Refreshable {
    fun refreshCurrentPage()
}

/**
 * Large TV-friendly floating circular refresh spinner overlay.
 * Always attaches to a FrameLayout overlay host (falling back to android.R.id.content)
 * so it centers cleanly regardless of whether the fragment root is LinearLayout or ConstraintLayout.
 */
object RefreshSpinnerOverlay {

    private const val TAG_SPINNER = "bbll_refresh_spinner_overlay"

    private fun resolveHost(anchor: View?): ViewGroup? {
        if (anchor == null) return null
        if (anchor is FrameLayout) return anchor
        var p = anchor.parent
        while (p is View) {
            if (p is FrameLayout && p.id == android.R.id.content) return p
            p = p.parent
        }
        return anchor.rootView.findViewById(android.R.id.content)
    }

    fun show(anchor: View?) {
        val host = resolveHost(anchor) ?: return
        val ctx = host.context
        val tintColor = ThemePalette.spinnerTintColor(ctx)
        val existing = host.findViewWithTag<View>(TAG_SPINNER)
        if (existing != null) {
            ((existing as? ViewGroup)?.getChildAt(0) as? ProgressBar)?.indeterminateTintList =
                ColorStateList.valueOf(tintColor)
            existing.animate().cancel()
            existing.alpha = 1f
            existing.visibility = View.VISIBLE
            existing.bringToFront()
            return
        }
        val dp = ctx.resources.displayMetrics.density
        val size = (96f * dp).toInt()
        val pad = (16f * dp).toInt()
        val badge = FrameLayout(ctx).apply {
            tag = TAG_SPINNER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#D81E2028"))
                setStroke((1.5f * dp).toInt(), Color.parseColor("#33FFFFFF"))
            }
            elevation = 16f * dp
            setPadding(pad, pad, pad, pad)
            val pb = ProgressBar(ctx).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(tintColor)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            addView(pb)
        }
        val lp = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
        host.addView(badge, lp)
        badge.alpha = 0f
        badge.scaleX = 0.85f
        badge.scaleY = 0.85f
        badge.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140L).withLayer().start()
    }

    fun hide(anchor: View?) {
        val host = resolveHost(anchor) ?: return
        val existing = host.findViewWithTag<View>(TAG_SPINNER) ?: return
        existing.animate().cancel()
        existing.animate()
            .alpha(0f)
            .scaleX(0.85f)
            .scaleY(0.85f)
            .setDuration(150L)
            .withEndAction { existing.visibility = View.GONE }
            .start()
    }
}
