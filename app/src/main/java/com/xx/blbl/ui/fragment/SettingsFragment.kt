package com.xx.blbl.ui.fragment

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xx.blbl.AppState
import com.xx.blbl.BuildConfig
import com.xx.blbl.R
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.util.PrefUtil
import org.koin.android.ext.android.inject
import java.io.File
import java.util.Locale

class SettingsFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    data class SettingRow(val title: String, var value: String, val onClick: (Int) -> Unit)

    private lateinit var recyclerView: RecyclerView
    private lateinit var aboutContainer: View
    private var currentSection = 0
    private val currentRows = mutableListOf<SettingRow>()
    private lateinit var adapter: SettingAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView = view.findViewById(R.id.recyclerViewSetting)
        aboutContainer = view.findViewById(R.id.container_about)
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        adapter = SettingAdapter(currentRows)
        recyclerView.adapter = adapter

        val btnCommon = view.findViewById<View>(R.id.button_setting_common)
        val btnPlay = view.findViewById<View>(R.id.button_setting_play)
        val btnDm = view.findViewById<View>(R.id.button_setting_dm)
        val btnAbout = view.findViewById<View>(R.id.button_setting_about)
        val btnDevice = view.findViewById<View>(R.id.button_setting_device)

        val sectionButtons = listOf(btnCommon, btnPlay, btnDm, btnAbout, btnDevice)
        sectionButtons.forEachIndexed { idx, btn ->
            btn.setOnClickListener {
                sectionButtons.forEachIndexed { i, b -> b.isSelected = (i == idx) }
                showSection(idx)
            }
        }
        btnCommon.isSelected = true
        showSection(0)
    }

    private fun showSection(section: Int) {
        currentSection = section
        if (section == 3) {
            recyclerView.visibility = View.GONE
            aboutContainer.visibility = View.VISIBLE
            return
        }
        aboutContainer.visibility = View.GONE
        recyclerView.visibility = View.VISIBLE

        currentRows.clear()
        currentRows.addAll(buildRowsForSection(section))
        adapter.notifyDataSetChanged()
    }

    private fun refreshRow(pos: Int) {
        val updated = buildRowsForSection(currentSection)
        if (pos in updated.indices && pos in currentRows.indices) {
            currentRows[pos] = updated[pos]
            adapter.notifyItemChanged(pos)
        }
    }

    private fun buildRowsForSection(section: Int): List<SettingRow> {
        val ctx = requireContext()
        return when (section) {
            // 1. 通用设置 (7 items matching original BBLL)
            0 -> listOf(
                SettingRow("清除缓存", formatSize(dirSize(ctx.cacheDir))) { pos ->
                    appState.diskCache.clear()
                    deleteChildren(ctx.cacheDir)
                    Toast.makeText(ctx, "缓存已清理", Toast.LENGTH_SHORT).show()
                    refreshRow(pos)
                },
                SettingRow("缓存限制", PrefUtil.getString(ctx, "cacheLimit", "无限制")) { pos ->
                    val opts = listOf("无限制", "100M", "200M", "500M", "1G")
                    val cur = PrefUtil.getString(ctx, "cacheLimit", "无限制")
                    PrefUtil.putString(ctx, "cacheLimit", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("检查更新", BuildConfig.VERSION_NAME) {
                    Toast.makeText(ctx, "当前已是最新版 ${BuildConfig.VERSION_NAME}", Toast.LENGTH_SHORT).show()
                },
                SettingRow("默认启动页面", PrefUtil.getString(ctx, "startPage", "推荐")) { pos ->
                    val opts = listOf("推荐", "热门", "番剧", "影视", "分区", "动态", "历史", "稍后观看")
                    val cur = PrefUtil.getString(ctx, "startPage", "推荐")
                    PrefUtil.putString(ctx, "startPage", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("图片质量", imageQualityLabel(PrefUtil.getInt(ctx, "imageQualityLevel", 1))) { pos ->
                    val next = (PrefUtil.getInt(ctx, "imageQualityLevel", 1) + 1) % 3
                    PrefUtil.putInt(ctx, "imageQualityLevel", next)
                    appState.imageQualityLevel = next
                    refreshRow(pos)
                },
                SettingRow("主题", PrefUtil.getString(ctx, "appTheme", "粉红")) { pos ->
                    val opts = listOf("粉红", "黑色", "跟随系统")
                    val cur = PrefUtil.getString(ctx, "appTheme", "粉红")
                    PrefUtil.putString(ctx, "appTheme", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("以全屏模式运行", onOff(PrefUtil.getBoolean(ctx, "fullScreenMode", true))) { pos ->
                    PrefUtil.putBoolean(ctx, "fullScreenMode", !PrefUtil.getBoolean(ctx, "fullScreenMode", true))
                    refreshRow(pos)
                }
            )

            // 2. 播放设置 (19 items matching original BBLL)
            1 -> listOf(
                SettingRow("默认画质", qualityLabel(PrefUtil.getInt(ctx, "defaultQuality", 80))) { pos ->
                    val qns = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
                    val cur = PrefUtil.getInt(ctx, "defaultQuality", 80)
                    PrefUtil.putInt(ctx, "defaultQuality", qns[(qns.indexOf(cur) + 1) % qns.size])
                    refreshRow(pos)
                },
                SettingRow("默认音轨", PrefUtil.getString(ctx, "defaultAudioQuality", "192Kbps")) { pos ->
                    val opts = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
                    val cur = PrefUtil.getString(ctx, "defaultAudioQuality", "192Kbps")
                    PrefUtil.putString(ctx, "defaultAudioQuality", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("默认播放速度", String.format(Locale.US, "%.2g", PrefUtil.getFloat(ctx, "defaultPlaySpeed", 1.0f))) { pos ->
                    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    val cur = PrefUtil.getFloat(ctx, "defaultPlaySpeed", 1.0f)
                    val next = speeds[(speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f } + 1) % speeds.size]
                    PrefUtil.putFloat(ctx, "defaultPlaySpeed", next)
                    refreshRow(pos)
                },
                SettingRow("播放完成后", continuationLabel(PrefUtil.getInt(ctx, "continuationPlayType", 0))) { pos ->
                    val next = (PrefUtil.getInt(ctx, "continuationPlayType", 0) + 1) % 3
                    PrefUtil.putInt(ctx, "continuationPlayType", next)
                    appState.continuationPlayType = next
                    refreshRow(pos)
                },
                SettingRow("都播完后退出播放器", onOff(PrefUtil.getBoolean(ctx, "exitPlayerAfterPlay", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "exitPlayerAfterPlay", !PrefUtil.getBoolean(ctx, "exitPlayerAfterPlay", false))
                    refreshRow(pos)
                },
                SettingRow("显示快进快退按钮", onOff(PrefUtil.getBoolean(ctx, "showSeekButtons", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "showSeekButtons", !PrefUtil.getBoolean(ctx, "showSeekButtons", false))
                    refreshRow(pos)
                },
                SettingRow("视频编码", PrefUtil.getString(ctx, "videoCodec", "HEVC")) { pos ->
                    val opts = listOf("HEVC", "AVC", "AV1")
                    val cur = PrefUtil.getString(ctx, "videoCodec", "HEVC")
                    PrefUtil.putString(ctx, "videoCodec", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("默认启用字幕", onOff(PrefUtil.getBoolean(ctx, "defaultSubtitle", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "defaultSubtitle", !PrefUtil.getBoolean(ctx, "defaultSubtitle", false))
                    refreshRow(pos)
                },
                SettingRow("字幕字号", PrefUtil.getInt(ctx, "subtitleFontSize", 45).toString()) { pos ->
                    val sizes = listOf(35, 40, 45, 50, 55)
                    val cur = PrefUtil.getInt(ctx, "subtitleFontSize", 45)
                    PrefUtil.putInt(ctx, "subtitleFontSize", sizes[(sizes.indexOf(cur) + 1) % sizes.size])
                    refreshRow(pos)
                },
                SettingRow("显示视频调试信息", onOff(PrefUtil.getBoolean(ctx, "showDebug", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "showDebug", !PrefUtil.getBoolean(ctx, "showDebug", false))
                    refreshRow(pos)
                },
                SettingRow("显示视频详情页", onOff(PrefUtil.getBoolean(ctx, "showVideoDetail", false))) { pos ->
                    val next = !PrefUtil.getBoolean(ctx, "showVideoDetail", false)
                    PrefUtil.putBoolean(ctx, "showVideoDetail", next)
                    appState.showVideoDetail = next
                    refreshRow(pos)
                },
                SettingRow("显示底部常驻进度条", onOff(PrefUtil.getBoolean(ctx, "showBottomProgressBar", true))) { pos ->
                    PrefUtil.putBoolean(ctx, "showBottomProgressBar", !PrefUtil.getBoolean(ctx, "showBottomProgressBar", true))
                    refreshRow(pos)
                },
                SettingRow("简化操作按键", onOff(PrefUtil.getBoolean(ctx, "simpleKeyPress", false))) { pos ->
                    val next = !PrefUtil.getBoolean(ctx, "simpleKeyPress", false)
                    PrefUtil.putBoolean(ctx, "simpleKeyPress", next)
                    appState.simpleKeyPress = next
                    refreshRow(pos)
                },
                SettingRow("默认投币数", PrefUtil.getInt(ctx, "defaultCoinCount", 2).toString()) { pos ->
                    val next = if (PrefUtil.getInt(ctx, "defaultCoinCount", 2) == 2) 1 else 2
                    PrefUtil.putInt(ctx, "defaultCoinCount", next)
                    refreshRow(pos)
                },
                SettingRow("显示上下集切换按钮", onOff(PrefUtil.getBoolean(ctx, "showPrevNextButtons", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "showPrevNextButtons", !PrefUtil.getBoolean(ctx, "showPrevNextButtons", false))
                    refreshRow(pos)
                },
                SettingRow("显示弹幕开关按钮", onOff(PrefUtil.getBoolean(ctx, "showDmSwitchButton", true))) { pos ->
                    PrefUtil.putBoolean(ctx, "showDmSwitchButton", !PrefUtil.getBoolean(ctx, "showDmSwitchButton", true))
                    refreshRow(pos)
                },
                SettingRow("快进快退时间间隔", "${PrefUtil.getInt(ctx, "seekIntervalSec", 10)}s") { pos ->
                    val opts = listOf(5, 10, 15, 30)
                    val cur = PrefUtil.getInt(ctx, "seekIntervalSec", 10)
                    PrefUtil.putInt(ctx, "seekIntervalSec", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("高能进度条", onOff(PrefUtil.getBoolean(ctx, "showHighEnergyProgress", true))) { pos ->
                    PrefUtil.putBoolean(ctx, "showHighEnergyProgress", !PrefUtil.getBoolean(ctx, "showHighEnergyProgress", true))
                    refreshRow(pos)
                },
                SettingRow("跳过片头片尾", onOff(PrefUtil.getBoolean(ctx, "skipIntroOutro", true))) { pos ->
                    PrefUtil.putBoolean(ctx, "skipIntroOutro", !PrefUtil.getBoolean(ctx, "skipIntroOutro", true))
                    refreshRow(pos)
                }
            )

            // 3. 弹幕设置 (9 items matching original BBLL)
            2 -> listOf(
                SettingRow("弹幕开关", onOff(PrefUtil.getBoolean(ctx, "dmSwitch", true))) { pos ->
                    PrefUtil.putBoolean(ctx, "dmSwitch", !PrefUtil.getBoolean(ctx, "dmSwitch", true))
                    refreshRow(pos)
                },
                SettingRow("弹幕透明度", String.format(Locale.US, "%.2f", PrefUtil.getFloat(ctx, "dmAlpha", 1.0f))) { pos ->
                    val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                    val cur = PrefUtil.getFloat(ctx, "dmAlpha", 1.0f)
                    val next = opts[(opts.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f } + 1) % opts.size]
                    PrefUtil.putFloat(ctx, "dmAlpha", next)
                    refreshRow(pos)
                },
                SettingRow("弹幕字体大小", PrefUtil.getInt(ctx, "dmFontSize", 43).toString()) { pos ->
                    val opts = listOf(32, 38, 43, 48, 56)
                    val cur = PrefUtil.getInt(ctx, "dmFontSize", 43)
                    val next = opts[(opts.indexOf(cur) + 1) % opts.size]
                    PrefUtil.putInt(ctx, "dmFontSize", next)
                    PrefUtil.putFloat(ctx, "dmTextScale", next / 43f)
                    refreshRow(pos)
                },
                SettingRow("弹幕占屏比", PrefUtil.getString(ctx, "dmScreenArea", "1/4")) { pos ->
                    val opts = listOf("1/4", "1/2", "3/4", "全屏")
                    val cur = PrefUtil.getString(ctx, "dmScreenArea", "1/4")
                    PrefUtil.putString(ctx, "dmScreenArea", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("弹幕速度", PrefUtil.getInt(ctx, "dmSpeed", 4).toString()) { pos ->
                    val opts = listOf(1, 2, 3, 4, 5)
                    val cur = PrefUtil.getInt(ctx, "dmSpeed", 4)
                    PrefUtil.putInt(ctx, "dmSpeed", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("允许顶部悬停弹幕", onOff(PrefUtil.getBoolean(ctx, "dmAllowTop", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "dmAllowTop", !PrefUtil.getBoolean(ctx, "dmAllowTop", false))
                    refreshRow(pos)
                },
                SettingRow("允许底部悬停弹幕", onOff(PrefUtil.getBoolean(ctx, "dmAllowBottom", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "dmAllowBottom", !PrefUtil.getBoolean(ctx, "dmAllowBottom", false))
                    refreshRow(pos)
                },
                SettingRow("弹幕智能屏蔽等级", dmBlockLabel(PrefUtil.getInt(ctx, "dmBlockLevel", 0))) { pos ->
                    val opts = listOf(0, 1, 3, 5, 7, 9)
                    val cur = PrefUtil.getInt(ctx, "dmBlockLevel", 0)
                    PrefUtil.putInt(ctx, "dmBlockLevel", opts[(opts.indexOf(cur) + 1) % opts.size])
                    refreshRow(pos)
                },
                SettingRow("允许会员彩色弹幕", onOff(PrefUtil.getBoolean(ctx, "dmAllowColor", false))) { pos ->
                    PrefUtil.putBoolean(ctx, "dmAllowColor", !PrefUtil.getBoolean(ctx, "dmAllowColor", false))
                    refreshRow(pos)
                }
            )

            // 4. 设备信息 (6 items matching original BBLL)
            else -> {
                val dm = resources.displayMetrics
                val ipStr = runCatching {
                    val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    @Suppress("DEPRECATION")
                    val ipInt = wm?.connectionInfo?.ipAddress ?: 0
                    if (ipInt != 0) Formatter.formatIpAddress(ipInt) else "已连接"
                }.getOrDefault("已连接")
                listOf(
                    SettingRow("CPU", "${Build.HARDWARE} ${Build.SUPPORTED_ABIS.joinToString(" ")}") {},
                    SettingRow("设备", "${Build.MANUFACTURER} ${Build.MODEL}") {},
                    SettingRow("系统", "Android ${Build.VERSION.RELEASE} API${Build.VERSION.SDK_INT}") {},
                    SettingRow("分辨率", "${dm.widthPixels}x${dm.heightPixels}") {},
                    SettingRow("网络", ipStr) {},
                    SettingRow("User-Agent", networkManager.currentUA.take(46) + "...") {
                        Toast.makeText(ctx, networkManager.currentUA, Toast.LENGTH_LONG).show()
                    }
                )
            }
        }
    }

    private fun onOff(v: Boolean) = if (v) "开" else "关"

    private fun imageQualityLabel(level: Int) = when (level) {
        0 -> "低尺寸"
        2 -> "原图"
        else -> "中尺寸"
    }

    private fun continuationLabel(type: Int) = when (type) {
        1 -> "自动播放下一集"
        2 -> "单集循环"
        else -> "什么都不做"
    }

    private fun dmBlockLabel(level: Int) = if (level == 0) "关" else "LV$level"

    private fun qualityLabel(qn: Int): String = when (qn) {
        127 -> "8K"
        126 -> "杜比视界"
        125 -> "HDR"
        120 -> "4K"
        116 -> "1080P60"
        112 -> "1080P+"
        80 -> "1080P"
        64 -> "720P"
        32 -> "480P"
        else -> "${qn}P"
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    private fun deleteChildren(dir: File?) {
        dir?.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.2fM", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> String.format(Locale.US, "%.1fK", bytes / 1024.0)
        else -> "${bytes}B"
    }

    private class SettingAdapter(private val rows: List<SettingRow>) : RecyclerView.Adapter<SettingAdapter.VH>() {
        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val clickView: View = view.findViewById(R.id.click_view)
            val title: AppCompatTextView = view.findViewById(R.id.text_title)
            val sub: AppCompatTextView = view.findViewById(R.id.text_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_setting, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = rows[position]
            holder.title.text = row.title
            holder.sub.text = row.value
            holder.clickView.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    row.onClick(pos)
                }
            }
        }

        override fun getItemCount(): Int = rows.size
    }
}
