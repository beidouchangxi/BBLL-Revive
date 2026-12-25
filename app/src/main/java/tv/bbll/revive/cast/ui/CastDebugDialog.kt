package tv.bbll.revive.cast.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.util.ThemePalette

/**
 * Live LAN casting diagnostics & log console dialog extracted from SettingsFragment.
 */
object CastDebugDialog {

    fun show(
        context: Context,
        castManager: CastManager,
        onDismissed: () -> Unit
    ) {
        val dm = context.resources.displayMetrics
        val dp = dm.density
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dialogW = (dm.widthPixels * 0.84f).toInt().coerceAtLeast((560f * dp).toInt())
        val dialogH = (dm.heightPixels * 0.82f).toInt().coerceAtLeast((380f * dp).toInt())

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F51A1D24"))
                cornerRadius = 12f * dp
                setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
            }
            setPadding((20f * dp).toInt(), (16f * dp).toInt(), (20f * dp).toInt(), (16f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams(dialogW, dialogH)
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10f * dp).toInt())
        }
        headerRow.addView(TextView(context).apply {
            text = "哔哩必连投屏调试台"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(ThemePalette.accentTextColor(context))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        fun makeActionBtn(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            isFocusable = true
            isClickable = true
            setPadding((14f * dp).toInt(), (7f * dp).toInt(), (14f * dp).toInt(), (7f * dp).toInt())
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#FF343846"))
                cornerRadius = 6f * dp
            }
            val focusBg = GradientDrawable().apply {
                setColor(ThemePalette.focusHighlightColor(context))
                cornerRadius = 6f * dp
            }
            background = normalBg
            setOnFocusChangeListener { v, hasFocus -> v.background = if (hasFocus) focusBg else normalBg }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (8f * dp).toInt() }
        }

        headerRow.addView(makeActionBtn("重启服务") {
            castManager.restart()
            Toast.makeText(context, "投屏服务已重启", Toast.LENGTH_SHORT).show()
        })
        headerRow.addView(makeActionBtn("清空日志") { CastDebugLog.clear() })
        val closeBtn = makeActionBtn("关闭") { dialog.dismiss() }
        headerRow.addView(closeBtn)
        container.addView(headerRow)

        val statusTv = TextView(context).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FFE0E4F0"))
            setPadding((12f * dp).toInt(), (10f * dp).toInt(), (12f * dp).toInt(), (10f * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF252936"))
                cornerRadius = 8f * dp
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10f * dp).toInt() }
        }
        container.addView(statusTv)

        val logTv = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FFB8C0D4"))
            setLineSpacing(2f * dp, 1f)
            setPadding((12f * dp).toInt(), (10f * dp).toInt(), (12f * dp).toInt(), (10f * dp).toInt())
        }
        val scrollView = ScrollView(context).apply {
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF0F1117"))
                cornerRadius = 8f * dp
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(logTv)
        }
        container.addView(scrollView)

        val mainHandler = Handler(Looper.getMainLooper())
        val render: () -> Unit = {
            mainHandler.post {
                statusTv.text = CastDebugLog.statusSummary()
                val lines = CastDebugLog.snapshot()
                logTv.text = if (lines.isEmpty()) {
                    "暂无日志。请在手机 B 站 App 中点击「投屏」，或在电脑/手机浏览器打开上方「网页调试」链接查看实时报文。"
                } else {
                    lines.joinToString("\n") { it.formatted() }
                }
                scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
            }
        }

        CastDebugLog.addListener(render)
        dialog.setOnDismissListener {
            CastDebugLog.removeListener(render)
            onDismissed()
        }

        dialog.setContentView(container)
        dialog.show()
        dialog.window?.setLayout(
            (dm.widthPixels * 0.78f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        render()
        closeBtn.requestFocus()
    }
}
