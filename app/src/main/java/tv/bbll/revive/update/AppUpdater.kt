package tv.bbll.revive.update

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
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
                    htmlUrl = loc
                    apkUrl = "https://github.com/beidouchangxi/BBLL-Revive/releases/download/$latestTag/BBLL-Revive-$latestTag-release.apk"
                } else {
                    error("HTTP $apiCode / ${webResp.code}")
                }
            }
        }
        ReleaseInfo(latestTag, notes, apkUrl, apkSize, htmlUrl)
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
                setColor(Color.parseColor("#F02A2D34"))
                cornerRadius = 12f * dp
            }
            val p = (24f * dp).toInt()
            setPadding(p, p, p, p)
            layoutParams = ViewGroup.LayoutParams((560f * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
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

        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (220f * dp).toInt()
            )
            addView(TextView(ctx).apply {
                text = info.notes.ifEmpty { "点击下方按钮下载并安装最新版本。" }
                textSize = 14f
                setTextColor(Color.parseColor("#E6FFFFFF"))
                setLineSpacing(0f, 1.3f)
            })
        }
        container.addView(scroll)

        val statusTv = TextView(ctx).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#FFFB7299"))
            visibility = View.GONE
            setPadding(0, (10f * dp).toInt(), 0, 0)
        }
        container.addView(statusTv)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (16f * dp).toInt(), 0, 0)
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
                setColor(Color.parseColor("#FF9575CD"))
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
        val dm = ctx.resources.displayMetrics
        dialog.window?.setLayout(
            (dm.widthPixels * 0.62f).toInt(),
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

        fun formatSize(bytes: Long): String = when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.2fM", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(Locale.US, "%.1fK", bytes / 1024.0)
            else -> "${bytes}B"
        }
    }
}
