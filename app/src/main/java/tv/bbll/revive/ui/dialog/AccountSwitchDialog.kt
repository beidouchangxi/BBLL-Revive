package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R
import tv.bbll.revive.data.account.AccountManager
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

/**
 * TV-friendly multi-account switcher dialog.
 * Allows switching between any saved Bilibili accounts, removing saved accounts,
 * or adding a new account via QR login without invalidating existing sessions.
 */
class AccountSwitchDialog(
    context: Context,
    private val accountManager: AccountManager,
    private val currentMid: Long,
    private val onSwitchAccount: (AccountManager.SavedAccount) -> Unit,
    private val onAddAccount: () -> Unit,
    private val onRemoveAccount: (AccountManager.SavedAccount) -> Unit
) : Dialog(context) {

    private lateinit var listContainer: LinearLayout
    private lateinit var addButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dm = context.resources.displayMetrics
        val dp = dm.density
        val focusColor = ThemePalette.focusHighlightColor(context)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F51E212B"))
                cornerRadius = 16f * dp
                setStroke((1.5f * dp).toInt(), Color.parseColor("#44FFFFFF"))
            }
            setPadding((28f * dp).toInt(), (24f * dp).toInt(), (28f * dp).toInt(), (22f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleTv = TextView(context).apply {
            text = "切换账号"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, (14f * dp).toInt())
        }
        root.addView(titleTv)

        listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (16f * dp).toInt()
            }
            addView(listContainer)
        }
        root.addView(scroll)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }

        addButton = buildButton("+ 添加新账号", dp, focusColor, isPrimary = true) {
            dismiss()
            onAddAccount()
        }
        val closeBtn = buildButton("关闭", dp, focusColor, isPrimary = false) {
            dismiss()
        }

        btnRow.addView(addButton)
        btnRow.addView(closeBtn)
        root.addView(btnRow)

        renderAccounts(dp, focusColor)

        setContentView(root)
        window?.setLayout(
            (dm.widthPixels * 0.56f).toInt().coerceAtLeast((540f * dp).toInt()),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val firstRow = listContainer.getChildAt(0)
        (firstRow ?: addButton).requestFocus()
    }

    private fun renderAccounts(dp: Float, focusColor: Int) {
        listContainer.removeAllViews()
        val accounts = accountManager.listAccounts()
        if (accounts.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = "暂无已保存账号，点击下方「添加新账号」扫码登录"
                textSize = 15f
                setTextColor(Color.parseColor("#AAB2C0"))
                setPadding(0, (16f * dp).toInt(), 0, (16f * dp).toInt())
            }
            listContainer.addView(emptyTv)
            return
        }

        accounts.forEach { acc ->
            val isCurrent = acc.mid == currentMid
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (10f * dp).toInt()
                }
            }

            val normalBg = GradientDrawable().apply {
                setColor(if (isCurrent) Color.parseColor("#33FFFFFF") else Color.parseColor("#1FFFFFFF"))
                cornerRadius = 10f * dp
            }
            val focusedBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 10f * dp
            }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                background = normalBg
                setPadding((14f * dp).toInt(), (10f * dp).toInt(), (14f * dp).toInt(), (10f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = if (hasFocus) focusedBg else normalBg
                }
                setOnClickListener {
                    dismiss()
                    if (!isCurrent) {
                        onSwitchAccount(acc)
                    }
                }
            }

            val avatarIv = ImageView(context).apply {
                val sz = (48f * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply {
                    marginEnd = (14f * dp).toInt()
                }
            }
            val avatarUrl = ImageUrlUtils.normalizeHttps(acc.avatar)
            if (avatarUrl.isNotEmpty()) {
                Glide.with(context)
                    .load(avatarUrl)
                    .apply(RequestOptions.circleCropTransform())
                    .placeholder(R.mipmap.default_avatar)
                    .error(R.mipmap.default_avatar)
                    .into(avatarIv)
            } else {
                avatarIv.setImageResource(R.mipmap.default_avatar)
            }
            card.addView(avatarIv)

            val infoCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val nameTv = TextView(context).apply {
                text = acc.nickname.ifEmpty { "UID ${acc.mid}" }
                textSize = 17f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 1
            }
            val metaTv = TextView(context).apply {
                val parts = mutableListOf("LV${acc.level}")
                if (acc.vipLabel.isNotEmpty()) parts.add(acc.vipLabel)
                parts.add("UID ${acc.mid}")
                text = parts.joinToString(" · ")
                textSize = 13f
                setTextColor(Color.parseColor("#CCFFFFFF"))
                maxLines = 1
            }
            infoCol.addView(nameTv)
            infoCol.addView(metaTv)
            card.addView(infoCol)

            if (isCurrent) {
                val badgeTv = TextView(context).apply {
                    text = "当前使用"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(if (ThemePalette.isDarkTheme(context)) Color.parseColor("#FF505766") else Color.parseColor("#FFFB7299"))
                        cornerRadius = 6f * dp
                    }
                    setPadding((10f * dp).toInt(), (4f * dp).toInt(), (10f * dp).toInt(), (4f * dp).toInt())
                }
                card.addView(badgeTv)
            }

            row.addView(card)

            if (!isCurrent) {
                val delNormal = GradientDrawable().apply {
                    setColor(Color.parseColor("#33FF5252"))
                    cornerRadius = 10f * dp
                }
                val delFocused = GradientDrawable().apply {
                    setColor(Color.parseColor("#FFE53935"))
                    cornerRadius = 10f * dp
                }
                val delBtn = TextView(context).apply {
                    text = "移除"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    isFocusable = true
                    isFocusableInTouchMode = true
                    background = delNormal
                    setPadding((14f * dp).toInt(), (14f * dp).toInt(), (14f * dp).toInt(), (14f * dp).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = (10f * dp).toInt()
                    }
                    setOnFocusChangeListener { v, hasFocus ->
                        v.background = if (hasFocus) delFocused else delNormal
                    }
                    setOnClickListener {
                        onRemoveAccount(acc)
                        renderAccounts(dp, focusColor)
                        (listContainer.getChildAt(0) ?: addButton).requestFocus()
                    }
                }
                row.addView(delBtn)
            }

            listContainer.addView(row)
        }
    }

    private fun buildButton(
        label: String,
        dp: Float,
        focusColor: Int,
        isPrimary: Boolean,
        onClick: () -> Unit
    ): TextView {
        val normalBg = GradientDrawable().apply {
            setColor(if (isPrimary) Color.parseColor("#FF3A3F4B") else Color.parseColor("#2AFFFFFF"))
            cornerRadius = 8f * dp
        }
        val focusBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 8f * dp
        }
        return TextView(context).apply {
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            background = normalBg
            setPadding((22f * dp).toInt(), (10f * dp).toInt(), (22f * dp).toInt(), (10f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (12f * dp).toInt()
            }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
            }
            setOnClickListener { onClick() }
        }
    }
}
