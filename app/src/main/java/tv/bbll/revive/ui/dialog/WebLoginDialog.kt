package tv.bbll.revive.ui.dialog

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Pure-JVM cookie parsing and login-completeness helpers for [WebLoginDialog].
 */
object WebLoginCookies {
    fun parseHeaders(vararg headers: String?): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        for (raw in headers) {
            if (raw.isNullOrBlank()) continue
            for (part in raw.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val value = part.substring(eq + 1).trim()
                if (name.isNotEmpty() && value.isNotEmpty()) {
                    merged[name] = value
                }
            }
        }
        return merged
    }

    fun hasAuthCookies(cookies: Map<String, String>): Boolean {
        val sess = cookies["SESSDATA"]
        val uid = cookies["DedeUserID"]
        return !sess.isNullOrBlank() && !uid.isNullOrBlank()
    }
}

/**
 * Full-screen TV-friendly WebView login dialog (restores original BBLL "other way login" flow).
 * Clears stale WebView cookies before loading so multi-account login stays isolated, then
 * watches for Bilibili auth cookies (`SESSDATA` + `DedeUserID`) and imports them into
 * [NetworkManager]'s persistent cookie jar.
 */
class WebLoginDialog(
    context: Context,
    private val networkManager: NetworkManager,
    private val onCookiesCaptured: () -> Unit,
    private val onCancelled: () -> Unit = {}
) : Dialog(context) {

    private var webView: WebView? = null
    private lateinit var progressBar: ProgressBar
    private lateinit var statusTv: TextView
    private lateinit var btnSwitchMode: TextView

    private var useDesktopPage = false
    private var completed = false

    private val handler = Handler(Looper.getMainLooper())
    private val cookiePollRunnable = object : Runnable {
        override fun run() {
            if (!isShowing || completed) return
            if (!tryCaptureCookies(manual = false)) {
                handler.postDelayed(this, COOKIE_POLL_MS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        val root = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 14f,
            padHDp = 18f,
            padVDp = 14f
        )

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(10f) }
        }

        val titleTv = TextView(context).apply {
            text = "网页登录"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(12f) }
        }

        statusTv = TextView(context).apply {
            text = "登录成功后将自动获取 Cookie"
            textSize = 13f
            setTextColor(ThemePalette.textSecondaryColor)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { marginEnd = context.dp(12f) }
        }

        btnSwitchMode = TvDialogs.makeActionButton(
            context = context,
            label = "切换电脑版",
            normalColor = ThemePalette.surfaceCardFocusedColor,
            focusColor = focusColor,
            padHDp = 14f,
            padVDp = 6f,
            textSp = 13f
        ) {
            useDesktopPage = !useDesktopPage
            updateModeButtonAndLoad()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
        }

        val btnReload = TvDialogs.makeActionButton(
            context = context,
            label = "刷新",
            normalColor = ThemePalette.surfaceCardFocusedColor,
            focusColor = focusColor,
            padHDp = 14f,
            padVDp = 6f,
            textSp = 13f
        ) {
            webView?.reload()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
        }

        val btnCheckCookie = TvDialogs.makeActionButton(
            context = context,
            label = "已完成登录",
            normalColor = activeColor,
            focusColor = focusColor,
            padHDp = 14f,
            padVDp = 6f,
            textSp = 13f
        ) {
            tryCaptureCookies(manual = true)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
        }

        val btnClose = TvDialogs.makeActionButton(
            context = context,
            label = "返回",
            normalColor = ThemePalette.surfaceButtonMutedColor,
            focusColor = focusColor,
            padHDp = 14f,
            padVDp = 6f,
            textSp = 13f
        ) {
            dismiss()
        }

        topBar.addView(titleTv)
        topBar.addView(statusTv)
        topBar.addView(btnSwitchMode)
        topBar.addView(btnReload)
        topBar.addView(btnCheckCookie)
        topBar.addView(btnClose)
        root.addView(topBar)

        val webContainer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.WHITE)
        }

        val wv = try {
            WebView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                isFocusable = true
                isFocusableInTouchMode = true
            }
        } catch (t: Throwable) {
            AppLog.e("WebLogin", "Failed to create WebView: ${t.message}")
            Toast.makeText(context, "当前设备不支持内置网页登录，请使用扫码登录", Toast.LENGTH_LONG).show()
            dismiss()
            return
        }
        webView = wv

        progressBar = ProgressBar(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                context.dp(40f),
                context.dp(40f),
                Gravity.CENTER
            )
        }

        webContainer.addView(wv)
        webContainer.addView(progressBar)
        root.addView(webContainer)
        setContentView(root)

        configureWebView(wv)
        clearWebViewCookiesAndLoad()

        setOnDismissListener {
            handler.removeCallbacksAndMessages(null)
            destroyWebView()
            if (!completed) {
                onCancelled()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val dm = context.resources.displayMetrics
        val w = (dm.widthPixels * 0.92f).toInt().coerceAtLeast(context.dp(680f))
        val h = (dm.heightPixels * 0.90f).toInt().coerceAtLeast(context.dp(440f))
        window?.setLayout(w, h)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val wv = webView
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(wv: WebView) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            javaScriptCanOpenWindowsAutomatically = true
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (::progressBar.isInitialized) {
                    progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString().orEmpty()
                return handleUrlNavigation(url)
            }

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                return handleUrlNavigation(url.orEmpty())
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (::progressBar.isInitialized) progressBar.visibility = View.VISIBLE
                tryCaptureCookies(manual = false)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (::progressBar.isInitialized) progressBar.visibility = View.GONE
                tryCaptureCookies(manual = false)
            }
        }
    }

    private fun handleUrlNavigation(url: String): Boolean {
        if (url.isEmpty()) return false
        // Ignore custom app schemes (bilibili://, etc.) that mobile login pages may trigger
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return true
        }
        tryCaptureCookies(manual = false)
        return false
    }

    private fun clearWebViewCookiesAndLoad() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            if (!isShowing || completed) return@removeAllCookies
            updateModeButtonAndLoad()
            handler.removeCallbacks(cookiePollRunnable)
            handler.postDelayed(cookiePollRunnable, COOKIE_POLL_MS)
        }
    }

    private fun updateModeButtonAndLoad() {
        val wv = webView ?: return
        val targetUrl = if (useDesktopPage) {
            btnSwitchMode.text = "切换手机版"
            wv.settings.userAgentString = networkManager.currentUA
            DESKTOP_LOGIN_URL
        } else {
            btnSwitchMode.text = "切换电脑版"
            wv.settings.userAgentString = MOBILE_UA
            MOBILE_LOGIN_URL
        }
        AppLog.i("WebLogin", "Loading web login url=$targetUrl desktop=$useDesktopPage")
        wv.loadUrl(targetUrl)
    }

    private fun tryCaptureCookies(manual: Boolean): Boolean {
        if (completed) return true
        val cm = CookieManager.getInstance()
        cm.flush()
        val merged = WebLoginCookies.parseHeaders(
            cm.getCookie("https://www.bilibili.com"),
            cm.getCookie("https://m.bilibili.com"),
            cm.getCookie("https://passport.bilibili.com"),
            cm.getCookie("https://api.bilibili.com")
        )
        if (!WebLoginCookies.hasAuthCookies(merged)) {
            if (manual) {
                Toast.makeText(context, "尚未检测到登录 Cookie，请先完成网页登录", Toast.LENGTH_SHORT).show()
            }
            return false
        }
        val imported = networkManager.importWebCookies(merged)
        if (imported <= 0) {
            if (manual) {
                Toast.makeText(context, "导入 Cookie 失败，请重试", Toast.LENGTH_SHORT).show()
            }
            return false
        }
        completed = true
        handler.removeCallbacksAndMessages(null)
        AppLog.i("WebLogin", "Captured web login cookies count=$imported uid=${merged["DedeUserID"]}")
        statusTv.text = "已获取登录 Cookie，正在完成登录..."
        dismiss()
        onCookiesCaptured()
        return true
    }

    private fun destroyWebView() {
        val wv = webView ?: return
        webView = null
        try {
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            wv.removeAllViews()
            wv.destroy()
        } catch (t: Throwable) {
            AppLog.w("WebLogin", "WebView destroy warning: ${t.message}")
        }
    }

    companion object {
        private const val MOBILE_LOGIN_URL = "https://passport.bilibili.com/h5-app/passport/login"
        private const val DESKTOP_LOGIN_URL = "https://passport.bilibili.com/login"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val COOKIE_POLL_MS = 1500L
    }
}
