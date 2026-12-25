package tv.bbll.revive.ui.fragment

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.BuildConfig
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.cast.ui.CastDebugDialog
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.update.AppUpdater
import tv.bbll.revive.util.DeviceCapabilityDetector
import tv.bbll.revive.util.ThemePalette
import org.koin.android.ext.android.inject
import java.io.File
import java.util.Locale

class SettingsFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appPrefs: AppPreferences by inject()
    private val castManager: CastManager by inject()
    private val appUpdater by lazy { AppUpdater(networkManager.httpClient) }

    data class SettingRow(val title: String, var value: String, val onClick: ((Int) -> Unit)? = null)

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
        val btnCast = view.findViewById<View>(R.id.button_setting_cast)
        val btnAbout = view.findViewById<View>(R.id.button_setting_about)
        val btnDevice = view.findViewById<View>(R.id.button_setting_device)

        val sectionButtons = listOf(btnCommon, btnPlay, btnDm, btnCast, btnAbout, btnDevice)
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
        if (section == 4) {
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

    private fun showOptionDialog(
        title: String,
        options: List<String>,
        currentIndex: Int,
        onSelected: (Int) -> Unit
    ) {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F02A2D36"))
                cornerRadius = 10f * dp
                setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
            }
            setPadding(0, (14f * dp).toInt(), 0, (14f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams((460f * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val titleTv = TextView(ctx).apply {
            text = title
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding((24f * dp).toInt(), (8f * dp).toInt(), (24f * dp).toInt(), (14f * dp).toInt())
        }
        container.addView(titleTv)

        val rv = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            val maxH = (420f * dp).toInt()
            val estH = (options.size * 56f * dp).toInt().coerceAtMost(maxH)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                estH
            )
        }

        val safeIdx = currentIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        rv.adapter = object : RecyclerView.Adapter<OptionVH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OptionVH {
                val tv = TextView(parent.context).apply {
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isClickable = true
                    setPadding((24f * dp).toInt(), (14f * dp).toInt(), (24f * dp).toInt(), (14f * dp).toInt())
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT
                    )
                    setOnFocusChangeListener { v, hasFocus ->
                        v.setBackgroundColor(
                            if (hasFocus) tv.bbll.revive.util.ThemePalette.focusHighlightColor(v.context)
                            else Color.TRANSPARENT
                        )
                    }
                }
                return OptionVH(tv)
            }

            override fun onBindViewHolder(holder: OptionVH, position: Int) {
                val label = options[position]
                holder.tv.text = if (position == safeIdx) "$label   ✓" else label
                holder.tv.setOnClickListener {
                    dialog.dismiss()
                    onSelected(position)
                }
            }

            override fun getItemCount(): Int = options.size
        }

        container.addView(rv)
        dialog.setContentView(container)
        dialog.show()
        val dm = resources.displayMetrics
        dialog.window?.setLayout(
            (dm.widthPixels * 0.42f).toInt().coerceAtLeast((420f * dp).toInt()),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        rv.scrollToPosition(safeIdx)
        rv.post {
            rv.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
                ?: rv.getChildAt(0)?.requestFocus()
        }
    }

    private fun showBooleanOptionDialog(
        title: String,
        currentValue: Boolean,
        rowPos: Int,
        onSave: (Boolean) -> Unit
    ) {
        showOptionDialog(title, listOf("开", "关"), if (currentValue) 0 else 1) { idx ->
            val newVal = (idx == 0)
            onSave(newVal)
            refreshRow(rowPos)
        }
    }

    private fun buildRowsForSection(section: Int): List<SettingRow> {
        val ctx = requireContext()
        return when (section) {
            // 1. 通用设置
            0 -> listOf(
                SettingRow("清除缓存", formatSize(dirSize(ctx.cacheDir))) { pos ->
                    showOptionDialog("清除缓存", listOf("确认清除缓存", "取消"), 0) { idx ->
                        if (idx == 0) {
                            deleteChildren(ctx.cacheDir)
                            Toast.makeText(ctx, "缓存已清理", Toast.LENGTH_SHORT).show()
                            refreshRow(pos)
                        }
                    }
                },
                SettingRow("缓存限制", appPrefs.cacheLimit) { pos ->
                    val opts = listOf("无限制", "10M", "30M", "50M", "100M", "500M")
                    showOptionDialog("缓存限制", opts, opts.indexOf(appPrefs.cacheLimit)) { idx ->
                        appPrefs.cacheLimit = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("检查更新", BuildConfig.VERSION_NAME) {
                    checkForGitHubUpdate()
                },
                SettingRow("启动时自动检查更新", onOff(appPrefs.autoCheckUpdate)) { pos ->
                    showBooleanOptionDialog("启动时自动检查更新", appPrefs.autoCheckUpdate, pos) {
                        appPrefs.autoCheckUpdate = it
                    }
                },
                SettingRow("默认启动页面", appPrefs.startPage) { pos ->
                    val opts = listOf("推荐", "热门", "番剧", "影视", "分区", "动态", "历史", "稍后观看")
                    showOptionDialog("默认启动页面", opts, opts.indexOf(appPrefs.startPage)) { idx ->
                        appPrefs.startPage = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("图片质量", imageQualityLabel(appPrefs.imageQualityLevel)) { pos ->
                    val opts = listOf("低尺寸", "中尺寸", "原图")
                    showOptionDialog("图片质量", opts, appPrefs.imageQualityLevel) { idx ->
                        appPrefs.imageQualityLevel = idx
                        refreshRow(pos)
                    }
                },
                SettingRow("主题", appPrefs.appTheme) { pos ->
                    val opts = listOf("粉红", "黑色")
                    showOptionDialog("主题", opts, opts.indexOf(appPrefs.appTheme)) { idx ->
                        appPrefs.appTheme = opts[idx]
                        (activity as? MainActivity)?.applyTheme()
                        refreshRow(pos)
                    }
                },
                SettingRow("以全屏模式运行", onOff(appPrefs.fullScreenMode)) { pos ->
                    showBooleanOptionDialog("以全屏模式运行", appPrefs.fullScreenMode, pos) {
                        appPrefs.fullScreenMode = it
                        (activity as? MainActivity)?.applyFullScreenMode()
                    }
                }
            )

            // 2. 播放设置
            1 -> listOf(
                SettingRow("默认画质", qualityLabel(appPrefs.defaultQuality)) { pos ->
                    val qns = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
                    val labels = qns.map { qualityLabel(it) }
                    showOptionDialog("默认画质", labels, qns.indexOf(appPrefs.defaultQuality)) { idx ->
                        appPrefs.defaultQuality = qns[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("默认音轨", appPrefs.defaultAudioQuality) { pos ->
                    val opts = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
                    showOptionDialog("默认音轨", opts, opts.indexOf(appPrefs.defaultAudioQuality)) { idx ->
                        appPrefs.defaultAudioQuality = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("默认播放速度", String.format(Locale.US, "%.2g", appPrefs.defaultPlaySpeed)) { pos ->
                    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    val labels = speeds.map { "${it}x" }
                    val cur = appPrefs.defaultPlaySpeed
                    val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
                    showOptionDialog("默认播放速度", labels, curIdx) { idx ->
                        appPrefs.defaultPlaySpeed = speeds[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("播放完成后", continuationLabel(appPrefs.continuationPlayType)) { pos ->
                    val opts = listOf(
                        "什么都不做",
                        "播放推荐视频",
                        "播放列表中的下一个",
                        "播放剧集和 PV 中的下一个"
                    )
                    val cur = appPrefs.continuationPlayType.coerceIn(0, opts.lastIndex)
                    showOptionDialog("播放完成后", opts, cur) { idx ->
                        appPrefs.continuationPlayType = idx
                        refreshRow(pos)
                    }
                },
                SettingRow("都播完后退出播放器", onOff(appPrefs.exitPlayerAfterPlay)) { pos ->
                    showBooleanOptionDialog("都播完后退出播放器", appPrefs.exitPlayerAfterPlay, pos) {
                        appPrefs.exitPlayerAfterPlay = it
                    }
                },
                SettingRow("显示快进快退按钮", onOff(appPrefs.showSeekButtons)) { pos ->
                    showBooleanOptionDialog("显示快进快退按钮", appPrefs.showSeekButtons, pos) {
                        appPrefs.showSeekButtons = it
                    }
                },
                SettingRow("视频编码", appPrefs.videoCodec) { pos ->
                    val opts = listOf("HEVC", "AVC", "AV1")
                    showOptionDialog("视频编码", opts, opts.indexOf(appPrefs.videoCodec)) { idx ->
                        appPrefs.videoCodec = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("默认启用字幕", onOff(appPrefs.defaultSubtitle)) { pos ->
                    showBooleanOptionDialog("默认启用字幕", appPrefs.defaultSubtitle, pos) {
                        appPrefs.defaultSubtitle = it
                    }
                },
                SettingRow("字幕字号", appPrefs.subtitleFontSize.toString()) { pos ->
                    val sizes = listOf(35, 40, 45, 50, 55)
                    showOptionDialog("字幕字号", sizes.map { it.toString() }, sizes.indexOf(appPrefs.subtitleFontSize)) { idx ->
                        appPrefs.subtitleFontSize = sizes[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("显示视频调试信息", onOff(appPrefs.showDebug)) { pos ->
                    showBooleanOptionDialog("显示视频调试信息", appPrefs.showDebug, pos) {
                        appPrefs.showDebug = it
                    }
                },
                SettingRow("显示视频详情页", onOff(appPrefs.showVideoDetail)) { pos ->
                    showBooleanOptionDialog("显示视频详情页", appPrefs.showVideoDetail, pos) {
                        appPrefs.showVideoDetail = it
                    }
                },
                SettingRow("显示底部常驻进度条", onOff(appPrefs.showBottomProgressBar)) { pos ->
                    showBooleanOptionDialog("显示底部常驻进度条", appPrefs.showBottomProgressBar, pos) {
                        appPrefs.showBottomProgressBar = it
                    }
                },
                SettingRow("简化操作按键", onOff(appPrefs.simpleKeyPress)) { pos ->
                    showBooleanOptionDialog("简化操作按键", appPrefs.simpleKeyPress, pos) {
                        appPrefs.simpleKeyPress = it
                    }
                },
                SettingRow("默认投币数", appPrefs.defaultCoinCount.toString()) { pos ->
                    val opts = listOf("1", "2")
                    showOptionDialog("默认投币数", opts, if (appPrefs.defaultCoinCount == 1) 0 else 1) { idx ->
                        appPrefs.defaultCoinCount = if (idx == 0) 1 else 2
                        refreshRow(pos)
                    }
                },
                SettingRow("显示上下集切换按钮", onOff(appPrefs.showPrevNextButtons)) { pos ->
                    showBooleanOptionDialog("显示上下集切换按钮", appPrefs.showPrevNextButtons, pos) {
                        appPrefs.showPrevNextButtons = it
                    }
                },
                SettingRow("显示弹幕开关按钮", onOff(appPrefs.showDmSwitchButton)) { pos ->
                    showBooleanOptionDialog("显示弹幕开关按钮", appPrefs.showDmSwitchButton, pos) {
                        appPrefs.showDmSwitchButton = it
                    }
                },
                SettingRow("快进快退时间间隔", "${appPrefs.seekIntervalSec}s") { pos ->
                    val opts = listOf(5, 10, 15, 30)
                    showOptionDialog("快进快退时间间隔", opts.map { "${it}s" }, opts.indexOf(appPrefs.seekIntervalSec)) { idx ->
                        appPrefs.seekIntervalSec = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("高能进度条", onOff(appPrefs.showHighEnergyProgress)) { pos ->
                    showBooleanOptionDialog("高能进度条", appPrefs.showHighEnergyProgress, pos) {
                        appPrefs.showHighEnergyProgress = it
                    }
                },
                SettingRow("跳过片头片尾", onOff(appPrefs.skipIntroOutro)) { pos ->
                    showBooleanOptionDialog("跳过片头片尾", appPrefs.skipIntroOutro, pos) {
                        appPrefs.skipIntroOutro = it
                    }
                },
                SettingRow("播放时显示时间", onOff(appPrefs.showClockInPlayer)) { pos ->
                    showBooleanOptionDialog("播放时显示时间", appPrefs.showClockInPlayer, pos) {
                        appPrefs.showClockInPlayer = it
                    }
                }
            )

            // 3. 弹幕设置
            2 -> listOf(
                SettingRow("弹幕开关", onOff(appPrefs.dmSwitch)) { pos ->
                    showBooleanOptionDialog("弹幕开关", appPrefs.dmSwitch, pos) {
                        appPrefs.dmSwitch = it
                    }
                },
                SettingRow("弹幕透明度", String.format(Locale.US, "%.2f", appPrefs.dmAlpha)) { pos ->
                    val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                    val cur = appPrefs.dmAlpha
                    val curIdx = opts.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
                    showOptionDialog("弹幕透明度", opts.map { String.format(Locale.US, "%.2f", it) }, curIdx) { idx ->
                        appPrefs.dmAlpha = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("弹幕字体大小", appPrefs.dmFontSize.toString()) { pos ->
                    val opts = (30..55).toList()
                    val cur = appPrefs.dmFontSize.coerceIn(30, 55)
                    showOptionDialog("弹幕字体大小", opts.map { it.toString() }, opts.indexOf(cur)) { idx ->
                        appPrefs.dmFontSize = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("弹幕占屏比", appPrefs.dmScreenArea) { pos ->
                    val opts = listOf("1/4", "1/2", "3/4", "全屏")
                    showOptionDialog("弹幕占屏比", opts, opts.indexOf(appPrefs.dmScreenArea)) { idx ->
                        appPrefs.dmScreenArea = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("弹幕速度", appPrefs.dmSpeed.toString()) { pos ->
                    val opts = listOf(1, 2, 3, 4, 5)
                    showOptionDialog("弹幕速度", opts.map { it.toString() }, opts.indexOf(appPrefs.dmSpeed)) { idx ->
                        appPrefs.dmSpeed = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("允许顶部悬停弹幕", onOff(appPrefs.dmAllowTop)) { pos ->
                    showBooleanOptionDialog("允许顶部悬停弹幕", appPrefs.dmAllowTop, pos) {
                        appPrefs.dmAllowTop = it
                    }
                },
                SettingRow("允许底部悬停弹幕", onOff(appPrefs.dmAllowBottom)) { pos ->
                    showBooleanOptionDialog("允许底部悬停弹幕", appPrefs.dmAllowBottom, pos) {
                        appPrefs.dmAllowBottom = it
                    }
                },
                SettingRow("弹幕智能屏蔽等级", dmBlockLabel(appPrefs.dmBlockLevel)) { pos ->
                    val opts = listOf(0, 1, 3, 5, 7, 9)
                    showOptionDialog("弹幕智能屏蔽等级", opts.map { dmBlockLabel(it) }, opts.indexOf(appPrefs.dmBlockLevel)) { idx ->
                        appPrefs.dmBlockLevel = opts[idx]
                        refreshRow(pos)
                    }
                },
                SettingRow("允许会员彩色弹幕", onOff(appPrefs.dmAllowColor)) { pos ->
                    showBooleanOptionDialog("允许会员彩色弹幕", appPrefs.dmAllowColor, pos) {
                        appPrefs.dmAllowColor = it
                    }
                }
            )

            // 4. 投屏设置
            3 -> listOf(
                SettingRow(
                    "哔哩必连投屏",
                    if (castManager.isEnabled()) {
                        if (CastDebugLog.isRunning && CastDebugLog.listenIp.isNotEmpty()) {
                            "开 (${CastDebugLog.listenIp}:${CastDebugLog.listenPort})"
                        } else {
                            "开 (等待网络)"
                        }
                    } else {
                        "关"
                    }
                ) { pos ->
                    showOptionDialog(
                        "哔哩必连投屏（局域网接收）",
                        listOf("开", "关"),
                        if (castManager.isEnabled()) 0 else 1
                    ) { idx ->
                        castManager.setEnabled(idx == 0)
                        refreshRow(pos)
                    }
                },
                SettingRow("投屏设备名称", castManager.getDeviceName()) { pos ->
                    showCastNameDialog(pos)
                },
                SettingRow(
                    "投屏状态与调试日志",
                    "SSDP:${CastDebugLog.ssdpSearchCount.get()} NVA:${CastDebugLog.nvaFrameCount.get()}"
                ) {
                    showCastDebugDialog()
                }
            )

            // 5. 设备信息
            else -> {
                val dm = resources.displayMetrics
                val ipStr = runCatching {
                    val lanIp = castManager.resolveLanIpv4()
                    if (lanIp.isNotEmpty()) {
                        lanIp
                    } else {
                        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                        @Suppress("DEPRECATION")
                        val ipInt = wm?.connectionInfo?.ipAddress ?: 0
                        if (ipInt != 0) Formatter.formatIpAddress(ipInt) else "已连接"
                    }
                }.getOrDefault("已连接")
                val cap = DeviceCapabilityDetector.detect(ctx)
                val resWithHz = buildString {
                    append("${dm.widthPixels}x${dm.heightPixels}")
                    if (cap.refreshRateHz > 0) append(" @ ${cap.refreshRateHz}Hz")
                }
                listOf(
                    SettingRow("视频硬解能力", cap.videoSummary()) {
                        showHardwareDetailDialog("视频硬解能力详情", cap.videoDetailText())
                    },
                    SettingRow("HDR 显示能力", cap.hdrSummary()) {
                        showHardwareDetailDialog("HDR 显示能力详情", cap.hdrDetailText())
                    },
                    SettingRow("音频解码能力", cap.audioSummary()) {
                        showHardwareDetailDialog("音频解码能力详情", cap.audioDetailText())
                    },
                    SettingRow("运行内存", cap.memorySummary),
                    SettingRow("内部存储", cap.storageSummary),
                    SettingRow("分辨率", resWithHz),
                    SettingRow("CPU", "${Build.HARDWARE} ${Build.SUPPORTED_ABIS.joinToString(" ")}"),
                    SettingRow("设备", "${Build.MANUFACTURER} ${Build.MODEL}"),
                    SettingRow("系统", "Android ${Build.VERSION.RELEASE} API${Build.VERSION.SDK_INT}"),
                    SettingRow("网络", ipStr),
                    SettingRow("User-Agent", networkManager.currentUA.take(46) + "...") {
                        showHardwareDetailDialog("User-Agent 详情", networkManager.currentUA)
                    }
                )
            }
        }
    }

    private fun showHardwareDetailDialog(title: String, detailText: String) {
        val ctx = requireContext()
        val dm = resources.displayMetrics
        val dp = dm.density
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
            setPadding((32f * dp).toInt(), (24f * dp).toInt(), (32f * dp).toInt(), (24f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleTv = TextView(ctx).apply {
            text = title
            textSize = 22f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, (14f * dp).toInt())
        }
        container.addView(titleTv)

        val scroll = android.widget.ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            scrollBarStyle = View.SCROLLBARS_OUTSIDE_INSET
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (dm.heightPixels * 0.56f).toInt()
            )
            val bodyTv = TextView(ctx).apply {
                text = detailText
                textSize = 16f
                setTextColor(Color.parseColor("#E6ECF5"))
                setLineSpacing(6f * dp, 1f)
                setPadding(0, 0, (12f * dp).toInt(), (8f * dp).toInt())
            }
            addView(bodyTv)
        }
        container.addView(scroll)

        val footerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (14f * dp).toInt()
            }
        }
        val hintTv = TextView(ctx).apply {
            text = "遥控器上下键滚动 · 确认/返回键关闭"
            textSize = 13f
            setTextColor(Color.parseColor("#88AABBCC"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(ctx).apply {
            text = "关闭"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isFocusable = true
            isFocusableInTouchMode = true
            background = GradientDrawable().apply {
                setColor(tv.bbll.revive.util.ThemePalette.focusHighlightColor(ctx))
                cornerRadius = 8f * dp
            }
            setPadding((32f * dp).toInt(), (10f * dp).toInt(), (32f * dp).toInt(), (10f * dp).toInt())
            setOnClickListener { dialog.dismiss() }
        }
        footerRow.addView(hintTv)
        footerRow.addView(closeBtn)
        container.addView(footerRow)

        val scrollStepPx = (120f * dp).toInt()
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                        scroll.smoothScrollBy(0, scrollStepPx)
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                        scroll.smoothScrollBy(0, -scrollStepPx)
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        }

        dialog.setContentView(container)
        dialog.show()
        dialog.window?.setLayout(
            (dm.widthPixels * 0.72f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        closeBtn.requestFocus()
    }

    private fun showCastNameDialog(rowPos: Int) {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F22A2D36"))
                cornerRadius = 12f * dp
                setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
            }
            setPadding((24f * dp).toInt(), (20f * dp).toInt(), (24f * dp).toInt(), (20f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams((480f * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val titleTv = TextView(ctx).apply {
            text = "投屏设备名称"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, (12f * dp).toInt())
        }
        container.addView(titleTv)

        val input = EditText(ctx).apply {
            setText(castManager.getDeviceName())
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#88FFFFFF"))
            hint = "例如: 客厅电视 BBLL"
            textSize = 17f
            setSingleLine(true)
            setPadding((14f * dp).toInt(), (10f * dp).toInt(), (14f * dp).toInt(), (10f * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF1B1E26"))
                cornerRadius = 8f * dp
                setStroke((1f * dp).toInt(), Color.parseColor("#44FFFFFF"))
            }
        }
        container.addView(input)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, (16f * dp).toInt(), 0, 0)
        }

        fun makeBtn(label: String, accent: Boolean, onClick: () -> Unit): TextView = TextView(ctx).apply {
            text = label
            textSize = 16f
            setTextColor(Color.WHITE)
            isFocusable = true
            isClickable = true
            setPadding((18f * dp).toInt(), (10f * dp).toInt(), (18f * dp).toInt(), (10f * dp).toInt())
            val normalBg = GradientDrawable().apply {
                setColor(
                    if (accent) tv.bbll.revive.util.ThemePalette.activeHighlightColor(ctx)
                    else Color.parseColor("#FF3C4152")
                )
                cornerRadius = 8f * dp
            }
            val focusBg = GradientDrawable().apply {
                setColor(tv.bbll.revive.util.ThemePalette.focusHighlightColor(ctx))
                cornerRadius = 8f * dp
            }
            background = normalBg
            setOnFocusChangeListener { v, hasFocus -> v.background = if (hasFocus) focusBg else normalBg }
            setOnClickListener { onClick() }
        }

        val cancelBtn = makeBtn("取消", false) { dialog.dismiss() }
        val saveBtn = makeBtn("保存", true) {
            val newName = input.text?.toString()?.trim().orEmpty()
            castManager.setDeviceName(newName)
            refreshRow(rowPos)
            dialog.dismiss()
        }
        (cancelBtn.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )).apply {
            marginEnd = (12f * dp).toInt()
            cancelBtn.layoutParams = this
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(saveBtn)
        container.addView(btnRow)

        dialog.setContentView(container)
        dialog.show()
        val dm = resources.displayMetrics
        dialog.window?.setLayout(
            (dm.widthPixels * 0.48f).toInt().coerceAtLeast((460f * dp).toInt()),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun showCastDebugDialog() {
        CastDebugDialog.show(requireContext(), castManager) {
            showSection(currentSection)
        }
    }

    private fun onOff(v: Boolean) = if (v) "开" else "关"

    private fun imageQualityLabel(level: Int) = when (level) {
        0 -> "低尺寸"
        2 -> "原图"
        else -> "中尺寸"
    }

    private fun continuationLabel(type: Int) = when (type) {
        AppPreferences.CONTINUATION_RECOMMENDED -> "播放推荐视频"
        AppPreferences.CONTINUATION_PLAYLIST_NEXT -> "播放列表中的下一个"
        AppPreferences.CONTINUATION_EPISODE_AND_PV -> "播放剧集和 PV 中的下一个"
        else -> "什么都不做"
    }

    private fun dmBlockLabel(level: Int) = if (level == 0) "关" else "LV$level"

    private fun checkForGitHubUpdate() {
        val ctx = context ?: return
        appUpdater.checkForUpdate(ctx, viewLifecycleOwner.lifecycleScope) { isAdded }
    }

    private fun qualityLabel(qn: Int): String = AppPreferences.qualityLabel(qn)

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

    private class OptionVH(val tv: TextView) : RecyclerView.ViewHolder(tv)

    private class SettingAdapter(private val rows: List<SettingRow>) : RecyclerView.Adapter<SettingAdapter.VH>() {
        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val clickView: View = view.findViewById(R.id.click_view)
            val title: AppCompatTextView = view.findViewById(R.id.text_title)
            val sub: AppCompatTextView = view.findViewById(R.id.text_sub)
            val arrow: View = view.findViewById(R.id.image_arrow)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_setting, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = rows[position]
            holder.title.text = row.title
            holder.sub.text = row.value
            val action = row.onClick
            holder.arrow.visibility = if (action != null) View.VISIBLE else View.GONE
            if (action != null) {
                holder.clickView.setOnClickListener {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        action(pos)
                    }
                }
            } else {
                holder.clickView.setOnClickListener(null)
            }
        }

        override fun getItemCount(): Int = rows.size
    }
}
