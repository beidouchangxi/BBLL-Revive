package tv.bbll.revive.update

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import tv.bbll.revive.BuildConfig
import tv.bbll.revive.util.ThemePalette
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * GitHub Release update checker and in-app APK downloader/installer backed by shared OkHttpClient.
 */
class AppUpdater(private val httpClient: OkHttpClient) {

    data class ReleaseInfo(
        val tagName: String,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long,
        val htmlUrl: String
    )

    fun checkForUpdate(
        context: Context,
        scope: CoroutineScope,
        silent: Boolean = false,
        isHostAlive: () -> Boolean
    ) {
        if (!silent) {
            Toast.makeText(context, "正在检查 GitHub 最新版本...", Toast.LENGTH_SHORT).show()
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) { fetchLatestRelease() }
            if (!isHostAlive()) return@launch
            result.onSuccess { info ->
                if (info.tagName.isEmpty()) {
                    if (!silent) {
                        Toast.makeText(context, "未获取到版本信息", Toast.LENGTH_SHORT).show()
                    }
                } else if (isRemoteVersionNewer(info.tagName, BuildConfig.VERSION_NAME)) {
                    showUpdateDialog(context, scope, isHostAlive, info)
                } else if (!silent) {
                    Toast.makeText(
                        context,
                        "当前已是最新版本 (${BuildConfig.VERSION_NAME})",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                if (!silent) {
                    Toast.makeText(
                        context,
                        "检查更新失败: ${err.message ?: "网络异常"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun fetchLatestRelease(): Result<ReleaseInfo> = runCatching {
        val apiReq = Request.Builder()
            .url("https://api.github.com/repos/beidouchangxi/BBLL-Revive/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "BBLL-Revive/${BuildConfig.VERSION_NAME}")
            .build()

        var latestTag = ""
        var notes = ""
        var htmlUrl = "https://github.com/beidouchangxi/BBLL-Revive/releases"
        var apkUrl = ""
        var apkSize = 0L

        val apiCode: Int = httpClient.newCall(apiReq).execute().use { resp ->
            if (resp.code == 200) {
                val json = JSONObject(resp.body?.string().orEmpty())
                latestTag = json.optString("tag_name", "").trim()
                notes = json.optString("body", "").trim()
                htmlUrl = json.optString("html_url", htmlUrl)
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "")
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }
            }
            resp.code
        }

        if (apiCode != 200) {
            val noRedirectClient = httpClient.newBuilder().followRedirects(false).build()
            val webReq = Request.Builder()
                .url("https://github.com/beidouchangxi/BBLL-Revive/releases/latest")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            noRedirectClient.newCall(webReq).execute().use { webResp ->
                val loc = webResp.header("Location").orEmpty()
                if (webResp.code in 300..399 && loc.contains("/releases/tag/")) {
                    latestTag = loc.substringAfter("/releases/tag/").substringBefore("?").trim()
                    htmlUrl = if (loc.startsWith("http")) loc else "https://github.com$loc"
                    apkUrl = "https://github.com/beidouchangxi/BBLL-Revive/releases/download/$latestTag/BBLL-Revive-$latestTag.apk"
                } else {
                    error("HTTP $apiCode / ${webResp.code}")
                }
            }
            // Fetch release HTML page to extract release notes when GitHub API is rate-limited
            if (latestTag.isNotEmpty() && notes.isEmpty()) {
                runCatching {
                    val tagReq = Request.Builder()
                        .url(htmlUrl)
                        .header("User-Agent", "Mozilla/5.0")
                        .build()
                    httpClient.newCall(tagReq).execute().use { tagResp ->
                        if (tagResp.isSuccessful) {
                            val html = tagResp.body?.string().orEmpty()
                            notes = extractNotesFromReleaseHtml(html)
                        }
                    }
                }
                // Also resolve exact .apk asset URL from expanded_assets fragment
                runCatching {
                    val assetsReq = Request.Builder()
                        .url("https://github.com/beidouchangxi/BBLL-Revive/releases/expanded_assets/$latestTag")
                        .header("User-Agent", "Mozilla/5.0")
                        .build()
                    httpClient.newCall(assetsReq).execute().use { assetsResp ->
                        if (assetsResp.isSuccessful) {
                            val html = assetsResp.body?.string().orEmpty()
                            val matchedHref = Regex("""href="([^"]+/releases/download/[^"]+\.apk)"""")
                                .find(html)?.groupValues?.getOrNull(1)
                            if (!matchedHref.isNullOrEmpty()) {
                                apkUrl = if (matchedHref.startsWith("http")) matchedHref else "https://github.com$matchedHref"
                            }
                        }
                    }
                }
            }
        }
        ReleaseInfo(latestTag, formatReleaseNotes(notes), apkUrl, apkSize, htmlUrl)
    }

    private fun showUpdateDialog(
        ctx: Context,
        scope: CoroutineScope,
        isHostAlive: () -> Boolean,
        info: ReleaseInfo
    ) {
        val dp = ctx.resources.displayMetrics.density
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F51E212B"))
                cornerRadius = 16f * dp
                setStroke((1.5f * dp).toInt(), Color.parseColor("#44FFFFFF"))
            }
            val p = (28f * dp).toInt()
            setPadding(p, (24f * dp).toInt(), p, (22f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val sizeInfo = if (info.apkSize > 0L) "  (${formatSize(info.apkSize)})" else ""
        container.addView(TextView(ctx).apply {
            text = "发现新版本 ${info.tagName}$sizeInfo"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        container.addView(TextView(ctx).apply {
            text = "当前版本：${BuildConfig.VERSION_NAME}"
            textSize = 14f
            setTextColor(Color.parseColor("#B0FFFFFF"))
            setPadding(0, (6f * dp).toInt(), 0, (12f * dp).toInt())
        })

        val dm = ctx.resources.displayMetrics
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (dm.heightPixels * 0.44f).toInt()
            )
            addView(TextView(ctx).apply {
                text = if (info.notes.isEmpty()) {
                    "点击下方按钮下载并安装最新版本。"
                } else {
                    buildStyledNotes(info.notes)
                }
                textSize = 15f
                setTextColor(Color.parseColor("#DDE4EE"))
                setLineSpacing(5f * dp, 1.2f)
                setPadding(0, 0, (12f * dp).toInt(), (8f * dp).toInt())
            })
        }
        container.addView(scroll)

        val statusTv = TextView(ctx).apply {
            textSize = 14f
            setTextColor(ThemePalette.accentTextColor(ctx))
            visibility = View.GONE
            setPadding(0, (10f * dp).toInt(), 0, 0)
        }
        container.addView(statusTv)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (14f * dp).toInt(), 0, 0)
        }
        val scrollHintTv = TextView(ctx).apply {
            text = "遥控器上下键可滚动查看更新说明"
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRow.addView(scrollHintTv)

        val scrollStepPx = (120f * dp).toInt()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        scroll.smoothScrollBy(0, scrollStepPx)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        scroll.smoothScrollBy(0, -scrollStepPx)
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        }

        fun makeActionBtn(label: String): TextView = TextView(ctx).apply {
            text = label
            textSize = 16f
            setTextColor(Color.WHITE)
            isFocusable = true
            isClickable = true
            setPadding((22f * dp).toInt(), (10f * dp).toInt(), (22f * dp).toInt(), (10f * dp).toInt())
            val normal = GradientDrawable().apply {
                setColor(Color.parseColor("#44FFFFFF"))
                cornerRadius = 8f * dp
            }
            val focused = GradientDrawable().apply {
                setColor(ThemePalette.focusHighlightColor(ctx))
                cornerRadius = 8f * dp
            }
            background = normal
            setOnFocusChangeListener { v, hasFocus -> v.background = if (hasFocus) focused else normal }
        }

        val laterBtn = makeActionBtn("稍后再说").apply {
            setOnClickListener { dialog.dismiss() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (12f * dp).toInt() }
        }
        val downloadBtn = makeActionBtn(if (info.apkUrl.isNotEmpty()) "立即下载安装" else "打开下载页").apply {
            setOnClickListener {
                if (info.apkUrl.isNotEmpty()) {
                    isEnabled = false
                    downloadAndInstallApk(ctx, scope, isHostAlive, info.apkUrl, statusTv, this, dialog)
                } else {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl))) }
                    dialog.dismiss()
                }
            }
        }
        btnRow.addView(laterBtn)
        btnRow.addView(downloadBtn)
        container.addView(btnRow)

        dialog.setContentView(container)
        dialog.show()
        dialog.window?.setLayout(
            (dm.widthPixels * 0.72f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        downloadBtn.requestFocus()
    }

    private fun downloadAndInstallApk(
        ctx: Context,
        scope: CoroutineScope,
        isHostAlive: () -> Boolean,
        apkUrl: String,
        statusTv: TextView,
        downloadBtn: TextView,
        dialog: Dialog
    ) {
        statusTv.visibility = View.VISIBLE
        statusTv.text = "正在下载安装包..."
        scope.launch {
            val outFile = File(ctx.cacheDir, "bbll_revive_update.apk")
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url(apkUrl)
                        .header("User-Agent", "BBLL-Revive/${BuildConfig.VERSION_NAME}")
                        .build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP ${resp.code}")
                        val body = resp.body ?: error("空响应")
                        val total = body.contentLength()
                        var downloaded = 0L
                        var lastPct = -1
                        body.byteStream().use { input ->
                            FileOutputStream(outFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                var n: Int
                                while (input.read(buf).also { n = it } >= 0) {
                                    output.write(buf, 0, n)
                                    downloaded += n
                                    if (total > 0L) {
                                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                        if (pct != lastPct && pct % 2 == 0) {
                                            lastPct = pct
                                            withContext(Dispatchers.Main) {
                                                if (dialog.isShowing) {
                                                    statusTv.text = "正在下载安装包... $pct%"
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    outFile
                }
            }
            if (!isHostAlive()) return@launch
            result.onSuccess { file ->
                dialog.dismiss()
                val apkUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { ctx.startActivity(intent) }.onFailure {
                    Toast.makeText(ctx, "无法调起安装器: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }.onFailure { err ->
                downloadBtn.isEnabled = true
                statusTv.text = "下载失败: ${err.message ?: "网络异常"}"
            }
        }
    }

    companion object {
        fun isRemoteVersionNewer(remoteTag: String, localVersion: String): Boolean {
            val remoteNums = Regex("\\d+").findAll(remoteTag).map { it.value.toIntOrNull() ?: 0 }.toList()
            val localNums = Regex("\\d+").findAll(localVersion).map { it.value.toIntOrNull() ?: 0 }.toList()
            val maxLen = maxOf(remoteNums.size, localNums.size)
            for (i in 0 until maxLen) {
                val r = remoteNums.getOrElse(i) { 0 }
                val l = localNums.getOrElse(i) { 0 }
                if (r != l) return r > l
            }
            return false
        }

        private fun buildStyledNotes(formatted: String): CharSequence {
            val ssb = SpannableStringBuilder()
            val lines = formatted.lines()
            lines.forEachIndexed { idx, line ->
                val start = ssb.length
                if (line.startsWith("## ")) {
                    val heading = line.removePrefix("## ")
                    ssb.append(heading)
                    ssb.setSpan(StyleSpan(Typeface.BOLD), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(Color.WHITE), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                } else {
                    ssb.append(line)
                }
                if (idx < lines.lastIndex) ssb.append('\n')
            }
            return ssb
        }

        fun formatReleaseNotes(raw: String): String {
            if (raw.isBlank()) return ""
            return raw
                .replace("\r\n", "\n")
                .lines()
                .map { line ->
                    var s = line.trim()
                    s = when {
                        s.startsWith("## ") -> s
                        Regex("""^#{1,6}\s+""").containsMatchIn(s) -> "## " + s.replace(Regex("""^#{1,6}\s+"""), "")
                        s.startsWith("• ") -> "  $s"
                        Regex("""^[-*]\s+""").containsMatchIn(s) -> "  • " + s.replace(Regex("""^[-*]\s+"""), "")
                        else -> s
                    }
                    s = s.replace("**", "")
                    s = s.replace("`", "")
                    s
                }
                .joinToString("\n")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
        }

        fun extractNotesFromReleaseHtml(html: String): String {
            val match = Regex(
                """<div[^>]*class="[^"]*markdown-body[^"]*"[^>]*>(.*?)</div>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
            ).find(html) ?: return ""
            val structured = match.groupValues[1]
                .replace(Regex("""<h[1-6][^>]*>""", RegexOption.IGNORE_CASE), "\n\n## ")
                .replace(Regex("""</h[1-6]>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""<li[^>]*>""", RegexOption.IGNORE_CASE), "\n• ")
                .replace(Regex("""</li>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
                .replace(Regex("""</p>""", RegexOption.IGNORE_CASE), "\n\n")
                .replace(Regex("""<[^>]+>"""), "")
            val decoded = structured
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ")
            return decoded
                .lines()
                .map { it.trim() }
                .joinToString("\n")
                .replace(Regex("""\n{3,}"""), "\n\n")
                .trim()
        }

        fun formatSize(bytes: Long): String = when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.2fM", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(Locale.US, "%.1fK", bytes / 1024.0)
            else -> "${bytes}B"
        }
    }
}
