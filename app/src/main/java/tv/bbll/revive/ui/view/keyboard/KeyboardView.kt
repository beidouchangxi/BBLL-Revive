package tv.bbll.revive.ui.view.keyboard

import tv.bbll.revive.util.ThemePalette

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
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
 * - Center area: T9 键盘 (3x3 with cross-shaped D-Pad char popup) / 全键盘 (6x6) / 手机扫码输入二维码
 * - Bottom bar: T9键盘 | 全键盘 | 搜索
 */
class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var onKeyInput: ((String) -> Unit)? = null
    var onBackspace: (() -> Unit)? = null
    var onClear: (() -> Unit)? = null
    var onSearch: (() -> Unit)? = null
    var onRequestPhoneQrUrl: (() -> String?)? = null

    private enum class KeyboardMode { T9, FULL, QR }

    private val dp = resources.displayMetrics.density
    private var activeKeyboard: KeyboardMode = KeyboardMode.T9
    private var currentMode: KeyboardMode = KeyboardMode.T9

    private val mainColumn: LinearLayout
    private val phoneToggleBtn: TextView
    private val t9TabBtn: TextView
    private val fullTabBtn: TextView
    private val centerHolder: FrameLayout
    private val t9Grid: GridLayout
    private val fullGrid: GridLayout
    private val qrContainer: FrameLayout
    private val qrImageView: ImageView
    private val crossOverlay: FrameLayout
    private var lastClickedT9Key: View? = null
    private var activeT9Spec: T9Spec? = null

    init {
        clipChildren = false
        clipToPadding = false

        mainColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // Top action row: 手机 | 清空 | 后退
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        phoneToggleBtn = makeBarButton("手机") { toggleQrMode() }
        topBar.addView(phoneToggleBtn)
        topBar.addView(makeBarButton("清空") { onClear?.invoke() })
        topBar.addView(makeBarButton("后退") { onBackspace?.invoke() })
        mainColumn.addView(topBar)

        // Center content holder: T9, Full, QR
        centerHolder = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = (6f * dp).toInt()
                bottomMargin = (6f * dp).toInt()
            }
        }

        t9Grid = buildT9Grid()
        fullGrid = buildFullGrid()
        qrImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val p = (12f * dp).toInt()
            setPadding(p, p, p, p)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        qrContainer = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 12f * dp
            }
            val m = (6f * dp).toInt()
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
                setMargins(m, m, m, m)
            }
            addView(qrImageView)
            visibility = View.GONE
        }

        centerHolder.addView(t9Grid)
        centerHolder.addView(fullGrid)
        centerHolder.addView(qrContainer)
        mainColumn.addView(centerHolder)

        // Bottom mode row: T9键盘 | 全键盘 | 搜索
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        t9TabBtn = makeBarButton("T9键盘") { switchMode(KeyboardMode.T9) }
        fullTabBtn = makeBarButton("全键盘") { switchMode(KeyboardMode.FULL) }
        val searchBtn = makeBarButton("搜索") { onSearch?.invoke() }
        bottomBar.addView(t9TabBtn)
        bottomBar.addView(fullTabBtn)
        bottomBar.addView(searchBtn)
        mainColumn.addView(bottomBar)

        addView(mainColumn)

        // Cross-shaped T9 character picker overlay (sits right on top of the clicked T9 key)
        crossOverlay = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        addView(crossOverlay)

        switchMode(KeyboardMode.T9)
    }

    private data class T9Spec(
        val label: String,
        val center: String,
        val left: String? = null,
        val top: String? = null,
        val right: String? = null,
        val bottom: String? = null
    )

    private fun buildT9Grid(): GridLayout {
        val grid = GridLayout(context).apply {
            columnCount = 3
            rowCount = 3
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val specs = listOf(
            T9Spec("0/1", center = "0", left = "1"),
            T9Spec("2\nABC", center = "2", left = "A", top = "B", right = "C"),
            T9Spec("3\nDEF", center = "3", left = "D", top = "E", right = "F"),
            T9Spec("4\nGHI", center = "4", left = "G", top = "H", right = "I"),
            T9Spec("5\nJKL", center = "5", left = "J", top = "K", right = "L"),
            T9Spec("6\nMNO", center = "6", left = "M", top = "N", right = "O"),
            T9Spec("7\nPQRS", center = "7", left = "P", top = "Q", right = "R", bottom = "S"),
            T9Spec("8\nTUV", center = "8", left = "T", top = "U", right = "V"),
            T9Spec("9\nWXYZ", center = "9", left = "W", top = "X", right = "Y", bottom = "Z")
        )
        val m = (5f * dp).toInt()
        for (spec in specs) {
            val tv = TextView(context).apply {
                text = spec.label
                textSize = 23f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setLineSpacing(2f * dp, 1.05f)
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
                setOnClickListener { anchor ->
                    lastClickedT9Key = anchor
                    showCrossPicker(anchor, spec)
                }
            }
            grid.addView(tv)
        }
        return grid
    }

    private fun showCrossPicker(anchor: View, spec: T9Spec) {
        crossOverlay.removeAllViews()
        val cellSize = (54f * dp).toInt()
        val gap = (6f * dp).toInt()
        val step = cellSize + gap

        // Anchor center relative to KeyboardView
        val cx = centerHolder.left + t9Grid.left + anchor.left + anchor.width / 2
        val cy = centerHolder.top + t9Grid.top + anchor.top + anchor.height / 2

        fun makeCrossBtn(ch: String): TextView {
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#EE7E57C2"))
                cornerRadius = 10f * dp
                setStroke((1.5f * dp).toInt(), Color.parseColor("#88FFFFFF"))
            }
            val focusedBg = GradientDrawable().apply {
                setColor(Color.parseColor("#FFB388FF"))
                cornerRadius = 10f * dp
                setStroke((2.5f * dp).toInt(), Color.WHITE)
            }
            return TextView(context).apply {
                id = View.generateViewId()
                text = ch
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                elevation = 12f * dp
                background = normalBg
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = if (hasFocus) focusedBg else normalBg
                    val s = if (hasFocus) 1.12f else 1.0f
                    v.animate().scaleX(s).scaleY(s).setDuration(70L).withLayer().start()
                }
                setOnClickListener {
                    dismissCrossPicker()
                    onKeyInput?.invoke(ch)
                }
            }
        }

        fun place(btn: TextView, dx: Int, dy: Int) {
            val lp = LayoutParams(cellSize, cellSize, Gravity.TOP or Gravity.START).apply {
                leftMargin = cx - cellSize / 2 + dx
                topMargin = cy - cellSize / 2 + dy
            }
            crossOverlay.addView(btn, lp)
        }

        val centerBtn = makeCrossBtn(spec.center)
        val leftBtn = spec.left?.let { makeCrossBtn(it) }
        val topBtn = spec.top?.let { makeCrossBtn(it) }
        val rightBtn = spec.right?.let { makeCrossBtn(it) }
        val bottomBtn = spec.bottom?.let { makeCrossBtn(it) }

        place(centerBtn, 0, 0)
        leftBtn?.let { place(it, -step, 0) }
        topBtn?.let { place(it, 0, -step) }
        rightBtn?.let { place(it, step, 0) }
        bottomBtn?.let { place(it, 0, step) }

        // Deterministic D-Pad focus wiring inside the cross (traps focus until selection or BACK)
        centerBtn.nextFocusLeftId = leftBtn?.id ?: centerBtn.id
        centerBtn.nextFocusUpId = topBtn?.id ?: centerBtn.id
        centerBtn.nextFocusRightId = rightBtn?.id ?: centerBtn.id
        centerBtn.nextFocusDownId = bottomBtn?.id ?: centerBtn.id

        leftBtn?.apply {
            nextFocusRightId = centerBtn.id
            nextFocusLeftId = id
            nextFocusUpId = topBtn?.id ?: id
            nextFocusDownId = bottomBtn?.id ?: id
        }
        topBtn?.apply {
            nextFocusDownId = centerBtn.id
            nextFocusUpId = id
            nextFocusLeftId = leftBtn?.id ?: id
            nextFocusRightId = rightBtn?.id ?: id
        }
        rightBtn?.apply {
            nextFocusLeftId = centerBtn.id
            nextFocusRightId = id
            nextFocusUpId = topBtn?.id ?: id
            nextFocusDownId = bottomBtn?.id ?: id
        }
        bottomBtn?.apply {
            nextFocusUpId = centerBtn.id
            nextFocusDownId = id
            nextFocusLeftId = leftBtn?.id ?: id
            nextFocusRightId = rightBtn?.id ?: id
        }

        activeT9Spec = spec
        crossOverlay.visibility = View.VISIBLE
        centerBtn.post { centerBtn.requestFocus() }
    }

    fun isCrossPickerVisible(): Boolean = crossOverlay.visibility == View.VISIBLE

    fun dismissCrossPicker() {
        activeT9Spec = null
        crossOverlay.removeAllViews()
        crossOverlay.visibility = View.GONE
        lastClickedT9Key?.requestFocus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val spec = activeT9Spec
        if (crossOverlay.visibility == View.VISIBLE && spec != null) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val chosen: String? = when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> spec.center
                    KeyEvent.KEYCODE_DPAD_LEFT -> spec.left
                    KeyEvent.KEYCODE_DPAD_UP -> spec.top
                    KeyEvent.KEYCODE_DPAD_RIGHT -> spec.right
                    KeyEvent.KEYCODE_DPAD_DOWN -> spec.bottom
                    KeyEvent.KEYCODE_BACK -> {
                        dismissCrossPicker()
                        return true
                    }
                    else -> null
                }
                if (chosen != null) {
                    dismissCrossPicker()
                    onKeyInput?.invoke(chosen)
                    return true
                }
                // Consume unmapped direction keys while cross is open so focus doesn't leak
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                ) {
                    return true
                }
            } else if (event.action == KeyEvent.ACTION_UP && (
                event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_BACK
            )) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun buildFullGrid(): GridLayout {
        val grid = GridLayout(context).apply {
            columnCount = 6
            rowCount = 6
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val keys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890"
        val m = (4f * dp).toInt()
        for (ch in keys) {
            val tv = TextView(context).apply {
                text = ch.toString()
                textSize = 21f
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
        val m = (4.5f * dp).toInt()
        val padV = (12f * dp).toInt()
        return TextView(context).apply {
            text = label
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            applyTileStyle(this)
            setPadding(0, padV, 0, padV)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { setMargins(m, m, m, m) }
            setOnClickListener { action() }
        }
    }

    private fun applyTileStyle(tv: TextView) {
        val radius = 12f * dp
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#665A5E68"))
            cornerRadius = radius
        }
        val focusedBg = GradientDrawable().apply {
            setColor(ThemePalette.focusHighlightColor(context))
            cornerRadius = radius
        }
        tv.background = normalBg
        tv.setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) focusedBg else normalBg
            val scale = if (hasFocus) 1.04f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(80L).withLayer().start()
        }
    }

    private fun toggleQrMode() {
        dismissCrossPicker()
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
        dismissCrossPicker()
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
