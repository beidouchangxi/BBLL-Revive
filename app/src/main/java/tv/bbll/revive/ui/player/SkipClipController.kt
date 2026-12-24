package tv.bbll.revive.ui.player

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tv.bbll.revive.fix.SkipSegment
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Native controller for auto-skipping intro (OP) and outro (ED) clip segments.
 * Replaces the legacy reflection-based SkipIntroOutroBridge and works for both PGC & UGC videos.
 */
class SkipClipController(
    private val rootContainer: ViewGroup,
    private val isEnabledProvider: () -> Boolean,
    private val onSkipSeek: (Long) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val handledKeys = HashSet<String>()

    private var currentCid: Long = 0L
    private var segments: List<SkipSegment> = emptyList()
    private var pendingSegment: SkipSegment? = null
    private var pendingKey: String? = null
    private var remainingSeconds: Int = COUNTDOWN_SECONDS
    private var previousFocus: View? = null
    private var promptView: SkipPromptView? = null

    private var countdownRunnable: Runnable? = null
    private var focusPromptRunnable: Runnable? = null
    private var hideAfterSuccessRunnable: Runnable? = null

    fun bindVideo(cid: Long, clips: List<SkipSegment>?) {
        if (cid != currentCid) {
            currentCid = cid
            handledKeys.clear()
            cancelPending(markHandled = false, animated = false)
        }
        segments = clips.orEmpty().filter { isSupported(it) }
    }

    fun onPositionTick(positionMs: Long, durationMs: Long) {
        if (!isEnabledProvider()) {
            cancelPending(markHandled = false, animated = false)
            return
        }
        if (currentCid <= 0L || segments.isEmpty() || positionMs < 0L) return

        val active = pendingSegment
        if (active != null) {
            if (!contains(active, positionMs)) {
                pendingKey?.let { handledKeys.add(it) }
                cancelPending(markHandled = false, animated = false)
            }
            return
        }

        val eligible = findEligibleSegment(segments, positionMs, durationMs) ?: return
        val key = keyFor(eligible)
        if (!handledKeys.contains(key)) {
            showPrompt(eligible, key)
        }
    }

    fun handleBackKey(): Boolean {
        if (pendingSegment == null) return false
        cancelPending(markHandled = true, animated = true)
        return true
    }

    fun release() {
        cancelPending(markHandled = false, animated = false)
        segments = emptyList()
        handledKeys.clear()
        currentCid = 0L
        promptView?.let { rootContainer.removeView(it) }
        promptView = null
    }

    private fun showPrompt(segment: SkipSegment, key: String) {
        pendingSegment = segment
        pendingKey = key
        remainingSeconds = COUNTDOWN_SECONDS
        previousFocus = rootContainer.findFocus()

        val isOutro = TYPE_ED == segment.clipType
        val prompt = ensurePromptView()
        prompt.show(isOutro, remainingSeconds)

        val tickTask = object : Runnable {
            override fun run() {
                if (pendingSegment !== segment || currentCid <= 0L) return
                remainingSeconds--
                if (remainingSeconds > 0) {
                    prompt.updateCountdown(remainingSeconds)
                    mainHandler.postDelayed(this, 1000L)
                } else {
                    performSkip()
                }
            }
        }
        countdownRunnable = tickTask
        mainHandler.postDelayed(tickTask, 1000L)

        val focusTask = Runnable {
            if (pendingSegment === segment && prompt.visibility == View.VISIBLE) {
                prompt.requestFocus()
            }
        }
        focusPromptRunnable = focusTask
        mainHandler.postDelayed(focusTask, 600L)
    }

    private fun performSkip() {
        val segment = pendingSegment ?: return
        val key = pendingKey
        val endMs = (segment.end * 1000.0).roundToLong()

        if (key != null) {
            handledKeys.add(key)
        }
        removePendingCallbacks()
        val isOutro = TYPE_ED == segment.clipType
        pendingSegment = null
        pendingKey = null

        onSkipSeek(endMs)

        val prompt = promptView ?: return
        prompt.showSuccess(isOutro)
        restorePreviousFocus()
        val hideTask = Runnable { prompt.hideAnimated { restorePreviousFocus() } }
        hideAfterSuccessRunnable = hideTask
        mainHandler.postDelayed(hideTask, SUCCESS_DURATION_MS)
    }

    private fun cancelPending(markHandled: Boolean, animated: Boolean) {
        if (pendingSegment == null) return
        if (markHandled) {
            pendingKey?.let { handledKeys.add(it) }
        }
        removePendingCallbacks()
        pendingSegment = null
        pendingKey = null
        if (animated) {
            promptView?.hideAnimated { restorePreviousFocus() }
        } else {
            promptView?.hideImmediately()
            restorePreviousFocus()
        }
    }

    private fun removePendingCallbacks() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        focusPromptRunnable?.let { mainHandler.removeCallbacks(it) }
        hideAfterSuccessRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
        focusPromptRunnable = null
        hideAfterSuccessRunnable = null
    }

    private fun restorePreviousFocus() {
        val prev = previousFocus
        previousFocus = null
        if (prev != null && prev.isAttachedToWindow && prev.isFocusable) {
            prev.requestFocus()
        }
    }

    private fun ensurePromptView(): SkipPromptView {
        promptView?.let { return it }
        val ctx = rootContainer.context
        val view = SkipPromptView(ctx).apply {
            setOnClickListener { performSkip() }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE)
                ) {
                    cancelPending(markHandled = true, animated = true)
                    true
                } else {
                    false
                }
            }
        }
        val lp = FrameLayout.LayoutParams(dp(ctx, 270), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            rightMargin = dp(ctx, 60)
            bottomMargin = dp(ctx, 90)
        }
        rootContainer.addView(view, lp)
        promptView = view
        return view
    }

    private class SkipPromptView(context: Context) : LinearLayout(context) {
        private val iconView: SkipIconView
        private val titleView: TextView
        private val countdownView: TextView
        private val suffixView: TextView
        private val cancelHintView: TextView

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 12), dp(context, 28), dp(context, 12))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            elevation = dp(context, 10).toFloat()
            visibility = View.GONE
            background = makePromptBackground(context, focused = false)

            iconView = SkipIconView(context)
            addView(
                iconView,
                LayoutParams(dp(context, 40), dp(context, 40)).apply {
                    rightMargin = dp(context, 14)
                }
            )

            val textCol = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            addView(textCol, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

            titleView = makeText(context, 18f, Color.WHITE, Typeface.BOLD).apply {
                letterSpacing = 0.025f
            }
            textCol.addView(titleView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            val subRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            textCol.addView(
                subRow,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 2)
                }
            )

            countdownView = makeText(context, 15f, Color.rgb(251, 114, 153), Typeface.BOLD)
            subRow.addView(
                countdownView,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(context, 4)
                }
            )

            suffixView = makeText(context, 14f, Color.rgb(176, 180, 184), Typeface.NORMAL)
            subRow.addView(suffixView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            val divider = View(context).apply {
                setBackgroundColor(Color.argb(51, 255, 255, 255))
            }
            subRow.addView(
                divider,
                LayoutParams(dp(context, 1), dp(context, 14)).apply {
                    leftMargin = dp(context, 8)
                    rightMargin = dp(context, 8)
                }
            )

            cancelHintView = makeText(context, 12f, Color.rgb(136, 136, 136), Typeface.NORMAL).apply {
                text = "按[返回]取消"
            }
            subRow.addView(cancelHintView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

            setOnFocusChangeListener { _, hasFocus ->
                background = makePromptBackground(context, hasFocus)
                animate().cancel()
                val scale = if (hasFocus) 1.06f else 1.0f
                animate().scaleX(scale).scaleY(scale).setDuration(220L).start()
            }
        }

        fun show(outro: Boolean, seconds: Int) {
            iconView.setSuccess(false)
            titleView.text = if (outro) "跳过片尾" else "跳过片头"
            countdownView.visibility = View.VISIBLE
            suffixView.visibility = View.VISIBLE
            cancelHintView.visibility = View.VISIBLE
            countdownView.text = "${seconds}s"
            suffixView.text = if (outro) "后自动跳过片尾" else "后自动跳过"
            isEnabled = true
            isFocusable = true
            isClickable = true
            animate().cancel()
            translationX = dp(context, 40).toFloat()
            alpha = 0f
            scaleX = 1f
            scaleY = 1f
            visibility = View.VISIBLE
            animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(500L)
                .setInterpolator(OvershootInterpolator(1.1f))
                .start()
        }

        fun updateCountdown(seconds: Int) {
            countdownView.text = "${seconds}s"
        }

        fun showSuccess(outro: Boolean) {
            iconView.setSuccess(true)
            titleView.text = if (outro) "已跳过片尾" else "已跳过片头"
            countdownView.visibility = View.GONE
            suffixView.text = if (outro) "马上为您播放..." else "祝您观看愉快"
            cancelHintView.visibility = View.GONE
            isEnabled = false
            isFocusable = false
            isClickable = false
            clearFocus()
            scaleX = 1f
            scaleY = 1f
            background = makePromptBackground(context, focused = false)
        }

        fun hideAnimated(onEnd: (() -> Unit)?) {
            if (visibility != View.VISIBLE) {
                onEnd?.invoke()
                return
            }
            animate().cancel()
            animate()
                .translationX(dp(context, 40).toFloat())
                .alpha(0f)
                .setDuration(400L)
                .setInterpolator(AccelerateInterpolator())
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        visibility = View.GONE
                        animate().setListener(null)
                        onEnd?.invoke()
                    }
                })
                .start()
        }

        fun hideImmediately() {
            animate().cancel()
            animate().setListener(null)
            visibility = View.GONE
            alpha = 1f
            translationX = 0f
            scaleX = 1f
            scaleY = 1f
        }
    }

    private class SkipIconView(context: Context) : View(context) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(38, 255, 255, 255)
        }
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        private val path = Path()
        private var success = false

        init {
            setWillNotDraw(false)
        }

        fun setSuccess(done: Boolean) {
            success = done
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            canvas.drawCircle(cx, cy, min(cx, cy), bgPaint)
            path.reset()
            if (success) {
                path.moveTo(9f, 16.2f)
                path.lineTo(4.8f, 12f)
                path.lineTo(3.4f, 13.4f)
                path.lineTo(9f, 19f)
                path.lineTo(21f, 7f)
                path.lineTo(19.6f, 5.6f)
                path.close()
            } else {
                path.moveTo(4f, 18f)
                path.lineTo(12.5f, 12f)
                path.lineTo(4f, 6f)
                path.close()
                path.moveTo(13f, 6f)
                path.lineTo(13f, 18f)
                path.lineTo(21.5f, 12f)
                path.close()
            }
            val iconSize = dp(context, 20).toFloat()
            val scale = iconSize / 24f
            canvas.save()
            canvas.translate((width - iconSize) / 2f + dp(context, 1), (height - iconSize) / 2f)
            canvas.scale(scale, scale)
            canvas.drawPath(path, iconPaint)
            canvas.restore()
        }
    }

    companion object {
        const val TYPE_OP = "CLIP_TYPE_OP"
        const val TYPE_ED = "CLIP_TYPE_ED"
        private const val COUNTDOWN_SECONDS = 3
        private const val MIN_REMAINING_MS = 3500L
        private const val DURATION_TOLERANCE_MS = 10_000L
        private const val SUCCESS_DURATION_MS = 800L

        fun isSupported(segment: SkipSegment?): Boolean {
            if (segment == null || segment.end <= segment.start) return false
            return segment.clipType == TYPE_OP || segment.clipType == TYPE_ED
        }

        fun contains(segment: SkipSegment?, positionMs: Long): Boolean {
            if (segment == null || positionMs < 0L) return false
            val startMs = (segment.start * 1000.0).roundToLong()
            val endMs = (segment.end * 1000.0).roundToLong()
            return positionMs in startMs until endMs
        }

        fun findEligibleSegment(
            segments: List<SkipSegment>?,
            positionMs: Long,
            durationMs: Long
        ): SkipSegment? {
            if (segments.isNullOrEmpty()) return null
            for (seg in segments) {
                if (isSupported(seg) && contains(seg, positionMs)) {
                    val endMs = (seg.end * 1000.0).roundToLong()
                    if ((durationMs <= 0L || endMs <= durationMs + DURATION_TOLERANCE_MS) &&
                        endMs - positionMs >= MIN_REMAINING_MS
                    ) {
                        return seg
                    }
                }
            }
            return null
        }

        fun keyFor(segment: SkipSegment): String =
            "${segment.clipType}:${segment.start}:${segment.end}"

        private fun dp(context: Context, value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()

        private fun makeText(context: Context, sizeSp: Float, color: Int, style: Int): TextView =
            TextView(context).apply {
                textSize = sizeSp
                setTextColor(color)
                setTypeface(Typeface.DEFAULT, style)
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                isSingleLine = true
            }

        private fun makePromptBackground(context: Context, focused: Boolean): GradientDrawable =
            GradientDrawable().apply {
                setColor(if (focused) Color.argb(242, 60, 60, 60) else Color.argb(191, 28, 28, 28))
                cornerRadius = dp(context, 36).toFloat()
                setStroke(
                    dp(context, 1),
                    if (focused) Color.argb(77, 255, 255, 255) else Color.argb(26, 255, 255, 255)
                )
            }
    }
}
