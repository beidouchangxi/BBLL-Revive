package tv.bbll.revive.ui.player

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tv.bbll.revive.ui.adapter.VideoGridAdapter

/**
 * Half-screen curved-arc seek feedback overlay with expanding ripple and staggered 3-chevron wave.
 */
class SeekHudOverlay(private val rootContainer: ViewGroup) {

    private var container: FrameLayout? = null
    private var rippleView: View? = null
    private var chevrons: List<TextView> = emptyList()
    private var deltaView: TextView? = null
    private var timeView: TextView? = null

    fun show(forward: Boolean, totalDeltaSec: Int, targetMs: Long, durationMs: Long) {
        val ctx = rootContainer.context
        val dm = ctx.resources.displayMetrics
        val dp = dm.density
        val halfW = (dm.widthPixels * 0.44f).toInt()
        val arcR = dm.heightPixels * 0.55f

        val hud = container ?: FrameLayout(ctx).apply {
            clipChildren = true
            val ripple = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#55FFFFFF"))
                }
                alpha = 0f
                val sz = (240f * dp).toInt()
                layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.CENTER)
            }
            addView(ripple)
            rippleView = ripple

            val contentCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            val chevronRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val arrows = List(3) {
                TextView(ctx).apply {
                    textSize = 36f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    setPadding((4f * dp).toInt(), 0, (4f * dp).toInt(), 0)
                    alpha = 0.35f
                }
            }
            arrows.forEach { chevronRow.addView(it) }
            chevrons = arrows

            val delta = TextView(ctx).apply {
                textSize = 24f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, (8f * dp).toInt(), 0, (4f * dp).toInt())
            }
            val time = TextView(ctx).apply {
                textSize = 16f
                setTextColor(Color.parseColor("#DDFFFFFF"))
                gravity = Gravity.CENTER
            }
            contentCol.addView(chevronRow)
            contentCol.addView(delta)
            contentCol.addView(time)
            addView(contentCol)

            deltaView = delta
            timeView = time
            container = this
            rootContainer.addView(
                this,
                FrameLayout.LayoutParams(halfW, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
            )
        }

        hud.background = GradientDrawable().apply {
            setColor(Color.parseColor("#66000000"))
            cornerRadii = if (forward) {
                floatArrayOf(arcR, arcR, 0f, 0f, 0f, 0f, arcR, arcR)
            } else {
                floatArrayOf(0f, 0f, arcR, arcR, arcR, arcR, 0f, 0f)
            }
        }
        (hud.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            val desiredGravity = if (forward) Gravity.END else Gravity.START
            if (lp.gravity != desiredGravity) {
                lp.gravity = desiredGravity
                hud.layoutParams = lp
            }
        }

        val arrowChar = if (forward) "▸" else "◂"
        chevrons.forEach { it.text = arrowChar }
        val sign = if (totalDeltaSec >= 0) "+" else ""
        deltaView?.text = "${sign}${totalDeltaSec} 秒"
        timeView?.text = "${VideoGridAdapter.formatDuration(targetMs / 1000L)} / ${VideoGridAdapter.formatDuration(durationMs / 1000L)}"

        hud.animate().cancel()
        if (hud.visibility != View.VISIBLE) {
            hud.alpha = 0f
            hud.visibility = View.VISIBLE
            hud.animate().alpha(1f).setDuration(120L).withLayer().start()
        } else {
            hud.alpha = 1f
        }

        rippleView?.let { r ->
            r.animate().cancel()
            r.scaleX = 0.25f
            r.scaleY = 0.25f
            r.alpha = 0.65f
            r.animate()
                .scaleX(2.6f)
                .scaleY(2.6f)
                .alpha(0f)
                .setDuration(320L)
                .withLayer()
                .start()
        }

        val ordered = if (forward) chevrons else chevrons.reversed()
        ordered.forEachIndexed { idx, tv ->
            tv.animate().cancel()
            tv.alpha = 0.3f
            tv.animate()
                .alpha(1f)
                .setStartDelay(idx * 55L)
                .setDuration(110L)
                .withEndAction {
                    tv.animate().alpha(0.35f).setDuration(140L).start()
                }
                .start()
        }
    }

    fun hideAnimated() {
        container?.animate()?.alpha(0f)?.setDuration(200L)?.withEndAction {
            container?.visibility = View.GONE
        }?.start()
    }
}
