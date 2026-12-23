package com.xx.blbl.ui.view.keyboard

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Original BBLL style TV search keyboard:
 * - Top bar: 手机(切换二维码/电视) | 清空 | 后退
 * - Center area: T9 键盘 (3x3) / 全键盘 (6x6) / 手机扫码输入二维码
 * - Bottom bar: T9键盘 | 全键盘 | 搜索
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    var onKeyInput: ((String) -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onClear: (() -> Unit)? = null
    var onSearch: (() -> Unit)? = null
    var onRequestPhoneQrUrl: (() -> String?)? = null

    private enum class KeyboardMode { T9, FULL, QR }

    private val dp = resources.displayMetrics.density
    private var activeKeyboard: KeyboardMode = KeyboardMode.FULL
    private var currentMode: KeyboardMode = KeyboardMode.FULL

    private val phoneToggleBtn: TextView
    private val t9TabBtn: TextView
    private val fullTabBtn: TextView
    private val t9Grid: GridLayout
    private val fullGrid: GridLayout
    private val qrContainer: FrameLayout
    private val qrImageView: ImageView

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false

        // Top action row: 手机 | 清空 | 后退
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        phoneToggleBtn = makeBarButton("手机") { toggleQrMode() }
        topBar.addView(phoneToggleBtn)
        topBar.addView(makeBarButton("清空") { onClear?.invoke() })
        topBar.addView(makeBarButton("后退") { onBackspace?.invoke() })
        addView(topBar)

        // Center content holder: T9, Full, QR
        val centerHolder = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = (4f * dp).toInt()
                bottomMargin = (4f * dp).toInt()
            }
        }

        t9Grid = buildT9Grid()
        fullGrid = buildFullGrid()
        qrImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val p = (12f * dp).toInt()
            setPadding(p, p, p, p)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        qrContainer = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 12f * dp
            }
            val m = (6f * dp).toInt()
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ).apply { setMargins(m, m, m, m) }
            addView(qrImageView)
            visibility = View.GONE
        }

        centerHolder.addView(t9Grid)
        centerHolder.addView(fullGrid)
        centerHolder.addView(qrContainer)
        addView(centerHolder)

        // Bottom mode row: T9键盘 | 全键盘 | 搜索
        val bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        t9TabBtn = makeBarButton("T9键盘") { switchMode(KeyboardMode.T9) }
        fullTabBtn = makeBarButton("全键盘") { switchMode(KeyboardMode.FULL) }
        val searchBtn = makeBarButton("搜索") { onSearch?.invoke() }
        bottomBar.addView(t9TabBtn)
        bottomBar.addView(fullTabBtn)
        bottomBar.addView(searchBtn)
        addView(bottomBar)

        switchMode(KeyboardMode.FULL)
    }

    private fun buildT9Grid(): GridLayout {
        val grid = GridLayout(context).apply {
            columnCount = 3
            rowCount = 3
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val t9Keys = listOf(
            "0/1" to listOf("0", "1"),
            "2\nABC" to listOf("2", "A", "B", "C"),
            "3\nDEF" to listOf("3", "D", "E", "F"),
            "4\nGHI" to listOf("4", "G", "H", "I"),
            "5\nJKL" to listOf("5", "J", "K", "L"),
            "6\nMNO" to listOf("6", "M", "N", "O"),
            "7\nPQRS" to listOf("7", "P", "Q", "R", "S"),
            "8\nTUV" to listOf("8", "T", "U", "V"),
            "9\nWXYZ" to listOf("9", "W", "X", "Y", "Z")
        )
        val m = (4f * dp).toInt()
        for ((label, chars) in t9Keys) {
            val tv = TextView(context).apply {
                text = label
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                applyTileStyle(this)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(m, m, m, m)
                }
                setOnClickListener { showT9CharPicker(chars) }
            }
            grid.addView(tv)
        }
        return grid
    }

    private fun showT9CharPicker(chars: List<String>) {
        val dlg = Dialog(context)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F0282A32"))
                cornerRadius = 12f * dp
            }
            val p = (12f * dp).toInt()
            setPadding(p, p, p, p)
        }
        val size = (58f * dp).toInt()
        val m = (6f * dp).toInt()
        var firstBtn: View? = null
        chars.forEachIndexed { idx, ch ->
            val btn = TextView(context).apply {
                text = ch
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                applyTileStyle(this)
                layoutParams = LayoutParams(size, size).apply { setMargins(m, 0, m, 0) }
                setOnClickListener {
                    dlg.dismiss()
                    onKeyInput?.invoke(ch)
                }
            }
            if (idx == 0) firstBtn = btn
            row.addView(btn)
        }
        dlg.setContentView(row)
        dlg.show()
        firstBtn?.post { firstBtn?.requestFocus() }
    }

    private fun buildFullGrid(): GridLayout {
        val grid = GridLayout(context).apply {
            columnCount = 6
            rowCount = 6
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val keys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"
        val m = (3.5f * dp).toInt()
        for (ch in keys) {
            val tv = TextView(context).apply {
                text = ch.toString()
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                applyTileStyle(this)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    rowSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(m, m, m, m)
                }
                setOnClickListener { onKeyInput?.invoke(ch.toString()) }
            }
            grid.addView(tv)
        }
        return grid
    }

    private fun makeBarButton(label: String, action: () -> Unit): TextView {
        val m = (4f * dp).toInt()
        val padV = (11f * dp).toInt()
        return TextView(context).apply {
            text = label
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            applyTileStyle(this)
            setPadding(0, padV, 0, padV)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(m, m, m, m)
            }
            setOnClickListener { action() }
        }
    }

    private fun applyTileStyle(tv: TextView) {
        val radius = 10f * dp
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#665A5E68"))
            cornerRadius = radius
        }
        val focusedBg = GradientDrawable().apply {
            setColor(Color.parseColor("#FF9575CD"))
            cornerRadius = radius
        }
        tv.background = normalBg
        tv.setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) focusedBg else normalBg
            val scale = if (hasFocus) 1.05f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(80L).withLayer().start()
        }
    }

    private fun toggleQrMode() {
        if (currentMode == KeyboardMode.QR) {
            switchMode(activeKeyboard)
        } else {
            val url = onRequestPhoneQrUrl?.invoke()
            if (!url.isNullOrEmpty()) {
                qrImageView.setImageBitmap(generateQrBitmap(url, 480))
                switchMode(KeyboardMode.QR)
            }
        }
    }

    private fun switchMode(mode: KeyboardMode) {
        currentMode = mode
        if (mode == KeyboardMode.T9 || mode == KeyboardMode.FULL) {
            activeKeyboard = mode
        }
        t9Grid.visibility = if (mode == KeyboardMode.T9) View.VISIBLE else View.GONE
        fullGrid.visibility = if (mode == KeyboardMode.FULL) View.VISIBLE else View.GONE
        qrContainer.visibility = if (mode == KeyboardMode.QR) View.VISIBLE else View.GONE

        phoneToggleBtn.text = if (mode == KeyboardMode.QR) "电视" else "手机"
        val activeColor = Color.parseColor("#FFD1B3FF")
        t9TabBtn.setTextColor(if (activeKeyboard == KeyboardMode.T9) activeColor else Color.WHITE)
        fullTabBtn.setTextColor(if (activeKeyboard == KeyboardMode.FULL) activeColor else Color.WHITE)
    }

    private fun generateQrBitmap(content: String, size: Int): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }
}
