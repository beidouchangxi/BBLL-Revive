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
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.AppState
import tv.bbll.revive.BuildConfig
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.util.PrefUtil
import org.json.JSONObject
import org.koin.android.ext.android.inject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class SettingsFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()
    private val castManager: CastManager by inject()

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
                        v.setBackgroundColor(if (hasFocus) Color.parseColor("#FF9575CD") else Color.TRANSPARENT)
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
        rv.scrollToPosition(safeIdx)
        rv.post {
            rv.findViewHolderForAdapterPosition(safeIdx)?.itemView?.requestFocus()
                ?: rv.getChildAt(0)?.requestFocus()
        }
    }

    private fun showBooleanOptionDialog(
        title: String,
        prefKey: String,
        defaultValue: Boolean,
        rowPos: Int,
        afterChange: ((Boolean) -> Unit)? = null
    ) {
        val ctx = requireContext()
        val cur = PrefUtil.getBoolean(ctx, prefKey, defaultValue)
        showOptionDialog(title, listOf("开", "关"), if (cur) 0 else 1) { idx ->
            val newVal = (idx == 0)
            PrefUtil.putBoolean(ctx, prefKey, newVal)
            afterChange?.invoke(newVal)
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
                SettingRow("缓存限制", PrefUtil.getString(ctx, "cacheLimit", "无限制")) { pos ->
                    val opts = listOf("无限制", "10M", "30M", "50M", "100M", "500M")
                    val cur = PrefUtil.getString(ctx, "cacheLimit", "无限制")
                    showOptionDialog("缓存限制", opts, opts.indexOf(cur)) { idx ->
                        PrefUtil.putString(ctx, "cacheLimit", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("检查更新", BuildConfig.VERSION_NAME) {
                    checkForGitHubUpdate()
                },
                SettingRow("默认启动页面", PrefUtil.getString(ctx, "startPage", "推荐")) { pos ->
                    val opts = listOf("推荐", "热门", "番剧", "影视", "分区", "动态", "历史", "稍后观看")
                    val cur = PrefUtil.getString(ctx, "startPage", "推荐")
                    showOptionDialog("默认启动页面", opts, opts.indexOf(cur)) { idx ->
                        PrefUtil.putString(ctx, "startPage", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("图片质量", imageQualityLabel(PrefUtil.getInt(ctx, "imageQualityLevel", 1))) { pos ->
                    val opts = listOf("低尺寸", "中尺寸", "原图")
                    val cur = PrefUtil.getInt(ctx, "imageQualityLevel", 1)
                    showOptionDialog("图片质量", opts, cur) { idx ->
                        PrefUtil.putInt(ctx, "imageQualityLevel", idx)
                        appState.imageQualityLevel = idx
                        refreshRow(pos)
                    }
                },
                SettingRow("主题", PrefUtil.getString(ctx, "appTheme", "粉红")) { pos ->
                    val opts = listOf("粉红", "黑色")
                    val cur = PrefUtil.getString(ctx, "appTheme", "粉红")
                    showOptionDialog("主题", opts, opts.indexOf(cur)) { idx ->
                        PrefUtil.putString(ctx, "appTheme", opts[idx])
                        (activity as? MainActivity)?.applyTheme()
                        refreshRow(pos)
                    }
                },
                SettingRow("以全屏模式运行", onOff(PrefUtil.getBoolean(ctx, "fullScreenMode", true))) { pos ->
                    showBooleanOptionDialog("以全屏模式运行", "fullScreenMode", true, pos) {
                        (activity as? MainActivity)?.applyFullScreenMode()
                    }
                },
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

            // 2. 播放设置
            1 -> listOf(
                SettingRow("默认画质", qualityLabel(PrefUtil.getInt(ctx, "defaultQuality", 80))) { pos ->
                    val qns = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
                    val labels = qns.map { qualityLabel(it) }
                    val cur = PrefUtil.getInt(ctx, "defaultQuality", 80)
                    showOptionDialog("默认画质", labels, qns.indexOf(cur)) { idx ->
                        PrefUtil.putInt(ctx, "defaultQuality", qns[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("默认音轨", PrefUtil.getString(ctx, "defaultAudioQuality", "192Kbps")) { pos ->
                    val opts = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
                    val cur = PrefUtil.getString(ctx, "defaultAudioQuality", "192Kbps")
                    showOptionDialog("默认音轨", opts, opts.indexOf(cur)) { idx ->
                        PrefUtil.putString(ctx, "defaultAudioQuality", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("默认播放速度", String.format(Locale.US, "%.2g", PrefUtil.getFloat(ctx, "defaultPlaySpeed", 1.0f))) { pos ->
                    val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    val labels = speeds.map { "${it}x" }
                    val cur = PrefUtil.getFloat(ctx, "defaultPlaySpeed", 1.0f)
                    val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
                    showOptionDialog("默认播放速度", labels, curIdx) { idx ->
                        PrefUtil.putFloat(ctx, "defaultPlaySpeed", speeds[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("播放完成后", continuationLabel(PrefUtil.getInt(ctx, "continuationPlayType", 0))) { pos ->
                    val opts = listOf("什么都不做", "自动播放下一集", "单集循环")
                    val cur = PrefUtil.getInt(ctx, "continuationPlayType", 0)
                    showOptionDialog("播放完成后", opts, cur) { idx ->
                        PrefUtil.putInt(ctx, "continuationPlayType", idx)
                        appState.continuationPlayType = idx
                        refreshRow(pos)
                    }
                },
                SettingRow("都播完后退出播放器", onOff(PrefUtil.getBoolean(ctx, "exitPlayerAfterPlay", false))) { pos ->
                    showBooleanOptionDialog("都播完后退出播放器", "exitPlayerAfterPlay", false, pos)
                },
                SettingRow("显示快进快退按钮", onOff(PrefUtil.getBoolean(ctx, "showSeekButtons", false))) { pos ->
                    showBooleanOptionDialog("显示快进快退按钮", "showSeekButtons", false, pos)
                },
                SettingRow("视频编码", PrefUtil.getString(ctx, "videoCodec", "HEVC")) { pos ->
                    val opts = listOf("HEVC", "AVC", "AV1")
                    val cur = PrefUtil.getString(ctx, "videoCodec", "HEVC")
                    showOptionDialog("视频编码", opts, opts.indexOf(cur)) { idx ->
                        PrefUtil.putString(ctx, "videoCodec", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("默认启用字幕", onOff(PrefUtil.getBoolean(ctx, "defaultSubtitle", false))) { pos ->
                    showBooleanOptionDialog("默认启用字幕", "defaultSubtitle", false, pos)
                },
                SettingRow("字幕字号", PrefUtil.getInt(ctx, "subtitleFontSize", 45).toString()) { pos ->
                    val sizes = listOf(35, 40, 45, 50, 55)
                    val cur = PrefUtil.getInt(ctx, "subtitleFontSize", 45)
                    showOptionDialog("字幕字号", sizes.map { it.toString() }, sizes.indexOf(cur)) { idx ->
                        PrefUtil.putInt(ctx, "subtitleFontSize", sizes[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("显示视频调试信息", onOff(PrefUtil.getBoolean(ctx, "showDebug", false))) { pos ->
                    showBooleanOptionDialog("显示视频调试信息", "showDebug", false, pos)
                },
                SettingRow("显示视频详情页", onOff(PrefUtil.getBoolean(ctx, "showVideoDetail", false))) { pos ->
                    showBooleanOptionDialog("显示视频详情页", "showVideoDetail", false, pos) {
                        appState.showVideoDetail = it
                    }
                },
                SettingRow("显示底部常驻进度条", onOff(PrefUtil.getBoolean(ctx, "showBottomProgressBar", true))) { pos ->
                    showBooleanOptionDialog("显示底部常驻进度条", "showBottomProgressBar", true, pos)
                },
                SettingRow("简化操作按键", onOff(PrefUtil.getBoolean(ctx, "simpleKeyPress", false))) { pos ->
                    showBooleanOptionDialog("简化操作按键", "simpleKeyPress", false, pos) {
                        appState.simpleKeyPress = it
                    }
                },
                SettingRow("默认投币数", PrefUtil.getInt(ctx, "defaultCoinCount", 2).toString()) { pos ->
                    val opts = listOf("1", "2")
                    val cur = PrefUtil.getInt(ctx, "defaultCoinCount", 2)
                    showOptionDialog("默认投币数", opts, if (cur == 1) 0 else 1) { idx ->
                        PrefUtil.putInt(ctx, "defaultCoinCount", if (idx == 0) 1 else 2)
                        refreshRow(pos)
                    }
                },
                SettingRow("显示上下集切换按钮", onOff(PrefUtil.getBoolean(ctx, "showPrevNextButtons", false))) { pos ->
                    showBooleanOptionDialog("显示上下集切换按钮", "showPrevNextButtons", false, pos)
                },
                SettingRow("显示弹幕开关按钮", onOff(PrefUtil.getBoolean(ctx, "showDmSwitchButton", true))) { pos ->
                    showBooleanOptionDialog("显示弹幕开关按钮", "showDmSwitchButton", true, pos)
                },
                SettingRow("快进快退时间间隔", "${PrefUtil.getInt(ctx, "seekIntervalSec", 10)}s") { pos ->
                    val opts = listOf(5, 10, 15, 30)
                    val cur = PrefUtil.getInt(ctx, "seekIntervalSec", 10)
                    showOptionDialog("快进快退时间间隔", opts.map { "${it}s" }, opts.indexOf(cur)) { idx ->
                        PrefUtil.putInt(ctx, "seekIntervalSec", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("高能进度条", onOff(PrefUtil.getBoolean(ctx, "showHighEnergyProgress", true))) { pos ->
                    showBooleanOptionDialog("高能进度条", "showHighEnergyProgress", true, pos)
                },
                SettingRow("跳过片头片尾", onOff(PrefUtil.getBoolean(ctx, "skipIntroOutro", true))) { pos ->
                    showBooleanOptionDialog("跳过片头片尾", "skipIntroOutro", true, pos)
                },
                SettingRow("播放时显示时间", onOff(PrefUtil.getBoolean(ctx, "showClockInPlayer", false))) { pos ->
                    showBooleanOptionDialog("播放时显示时间", "showClockInPlayer", false, pos)
                }
            )

            // 3. 弹幕设置
            2 -> listOf(
                SettingRow("弹幕开关", onOff(PrefUtil.getBoolean(ctx, "dmSwitch", true))) { pos ->
                    showBooleanOptionDialog("弹幕开关", "dmSwitch", true, pos)
                },
                SettingRow("弹幕透明度", String.format(Locale.US, "%.2f", PrefUtil.getFloat(ctx, "dmAlpha", 1.0f))) { pos ->
                    val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                    val cur = PrefUtil.getFloat(ctx, "dmAlpha", 1.0f)
                    val curIdx = opts.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
                    showOptionDialog("弹幕透明度", opts.map { String.format(Locale.US, "%.2f", it) }, curIdx) { idx ->
                        PrefUtil.putFloat(ctx, "dmAlpha", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("弹幕字体大小", PrefUtil.getInt(ctx, "dmFontSize", 43).toString()) { pos ->
                    val opts = (30..55).toList()
                    val cur = PrefUtil.getInt(ctx, "dmFontSize", 43).coerceIn(30, 55)
                    showOptionDialog("弹幕字体大小", opts.map { it.toString() }, opts.indexOf(cur)) { idx ->
                        val size = opts[idx]
                        PrefUtil.putInt(ctx, "dmFontSize", size)
                        PrefUtil.putFloat(ctx, "dmTextScale", dmFontSizeToScale(size))
                        refreshRow(pos)
                    }
                },
                SettingRow("弹幕占屏比", PrefUtil.getString(ctx, "dmScreenArea", "1/4")) { pos ->
                    val opts = listOf("1/4", "1/2", "3/4", "全屏")
                    val cur = PrefUtil.getString(ctx, "dmScreenArea", "1/4")
                    showOptionDialog("弹幕占屏比", opts, opts.indexOf(cur)) { idx ->
                        PrefUtil.putString(ctx, "dmScreenArea", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("弹幕速度", PrefUtil.getInt(ctx, "dmSpeed", 4).toString()) { pos ->
                    val opts = listOf(1, 2, 3, 4, 5)
                    val cur = PrefUtil.getInt(ctx, "dmSpeed", 4)
                    showOptionDialog("弹幕速度", opts.map { it.toString() }, opts.indexOf(cur)) { idx ->
                        PrefUtil.putInt(ctx, "dmSpeed", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("允许顶部悬停弹幕", onOff(PrefUtil.getBoolean(ctx, "dmAllowTop", false))) { pos ->
                    showBooleanOptionDialog("允许顶部悬停弹幕", "dmAllowTop", false, pos)
                },
                SettingRow("允许底部悬停弹幕", onOff(PrefUtil.getBoolean(ctx, "dmAllowBottom", false))) { pos ->
                    showBooleanOptionDialog("允许底部悬停弹幕", "dmAllowBottom", false, pos)
                },
                SettingRow("弹幕智能屏蔽等级", dmBlockLabel(PrefUtil.getInt(ctx, "dmBlockLevel", 0))) { pos ->
                    val opts = listOf(0, 1, 3, 5, 7, 9)
                    val cur = PrefUtil.getInt(ctx, "dmBlockLevel", 0)
                    showOptionDialog("弹幕智能屏蔽等级", opts.map { dmBlockLabel(it) }, opts.indexOf(cur)) { idx ->
                        PrefUtil.putInt(ctx, "dmBlockLevel", opts[idx])
                        refreshRow(pos)
                    }
                },
                SettingRow("允许会员彩色弹幕", onOff(PrefUtil.getBoolean(ctx, "dmAllowColor", false))) { pos ->
                    showBooleanOptionDialog("允许会员彩色弹幕", "dmAllowColor", false, pos)
                }
            )

            // 4. 设备信息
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
                setColor(Color.parseColor(if (accent) "#FFFB7299" else "#FF3C4152"))
                cornerRadius = 8f * dp
            }
            val focusBg = GradientDrawable().apply {
                setColor(Color.parseColor("#FF9575CD"))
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
    }

    private fun showCastDebugDialog() {
        val ctx = requireContext()
        val dp = resources.displayMetrics.density
        val dm = resources.displayMetrics
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dialogW = (dm.widthPixels * 0.84f).toInt().coerceAtLeast((560f * dp).toInt())
        val dialogH = (dm.heightPixels * 0.82f).toInt().coerceAtLeast((380f * dp).toInt())

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F51A1D24"))
                cornerRadius = 12f * dp
                setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
            }
            setPadding((20f * dp).toInt(), (16f * dp).toInt(), (20f * dp).toInt(), (16f * dp).toInt())
            layoutParams = ViewGroup.LayoutParams(dialogW, dialogH)
        }

        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10f * dp).toInt())
        }
        val titleTv = TextView(ctx).apply {
            text = "哔哩必连投屏调试台"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFFB7299"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerRow.addView(titleTv)

        fun makeActionBtn(label: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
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
                setColor(Color.parseColor("#FFFB7299"))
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

        val restartBtn = makeActionBtn("重启服务") {
            castManager.restart()
            Toast.makeText(ctx, "投屏服务已重启", Toast.LENGTH_SHORT).show()
        }
        val clearBtn = makeActionBtn("清空日志") {
            CastDebugLog.clear()
        }
        val closeBtn = makeActionBtn("关闭") {
            dialog.dismiss()
        }
        headerRow.addView(restartBtn)
        headerRow.addView(clearBtn)
        headerRow.addView(closeBtn)
        container.addView(headerRow)

        val statusTv = TextView(ctx).apply {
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

        val logTv = TextView(ctx).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FFB8C0D4"))
            setLineSpacing(2f * dp, 1f)
            setPadding((12f * dp).toInt(), (10f * dp).toInt(), (12f * dp).toInt(), (10f * dp).toInt())
        }
        val scrollView = ScrollView(ctx).apply {
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF0F1117"))
                cornerRadius = 8f * dp
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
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
            showSection(currentSection)
        }

        dialog.setContentView(container)
        dialog.show()
        render()
        closeBtn.requestFocus()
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

    private fun checkForGitHubUpdate() {
        val ctx = context ?: return
        val mainHandler = Handler(Looper.getMainLooper())
        Toast.makeText(ctx, "正在检查 GitHub 最新版本...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val conn = (URL("https://api.github.com/repos/beidouchangxi/BBLL-Revive/releases/latest")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 8000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "BBLL-Revive/${BuildConfig.VERSION_NAME}")
                }
                val code = conn.responseCode
                var latestTag = ""
                var notes = ""
                var htmlUrl = "https://github.com/beidouchangxi/BBLL-Revive/releases"
                var apkUrl = ""
                var apkSize = 0L

                if (code == 200) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                    conn.disconnect()
                    val json = JSONObject(body)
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
                } else {
                    conn.disconnect()
                    // Fallback to web /releases/latest 302 redirect (no api.github.com 403 rate limit)
                    val webConn = (URL("https://github.com/beidouchangxi/BBLL-Revive/releases/latest")
                        .openConnection() as HttpURLConnection).apply {
                        connectTimeout = 6000
                        readTimeout = 8000
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "Mozilla/5.0")
                    }
                    val webCode = webConn.responseCode
                    val loc = webConn.getHeaderField("Location").orEmpty()
                    webConn.disconnect()
                    if (webCode in 300..399 && loc.contains("/releases/tag/")) {
                        latestTag = loc.substringAfter("/releases/tag/").substringBefore("?").trim()
                        htmlUrl = loc
                        apkUrl = "https://github.com/beidouchangxi/BBLL-Revive/releases/download/$latestTag/BBLL-Revive-$latestTag-release.apk"
                    } else {
                        mainHandler.post {
                            if (!isAdded) return@post
                            Toast.makeText(requireContext(), "检查更新失败 (HTTP $code / $webCode)", Toast.LENGTH_SHORT).show()
                        }
                        return@Thread
                    }
                }
                mainHandler.post {
                    if (!isAdded) return@post
                    if (latestTag.isEmpty()) {
                        Toast.makeText(requireContext(), "未获取到版本信息", Toast.LENGTH_SHORT).show()
                    } else if (isRemoteVersionNewer(latestTag, BuildConfig.VERSION_NAME)) {
                        showUpdateDialog(latestTag, notes, apkUrl, apkSize, htmlUrl)
                    } else {
                        Toast.makeText(
                            requireContext(),
                            "当前已是最新版本 (${BuildConfig.VERSION_NAME})",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!isAdded) return@post
                    Toast.makeText(
                        requireContext(),
                        "检查更新失败: ${e.message ?: "网络异常"}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun isRemoteVersionNewer(remoteTag: String, localVersion: String): Boolean {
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

    private fun showUpdateDialog(
        latestTag: String,
        notes: String,
        apkUrl: String,
        apkSize: Long,
        htmlUrl: String
    ) {
        val ctx = context ?: return
        val dp = resources.displayMetrics.density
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

        val sizeInfo = if (apkSize > 0L) "  (${formatSize(apkSize)})" else ""
        val titleTv = TextView(ctx).apply {
            text = "发现新版本 $latestTag$sizeInfo"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        container.addView(titleTv)

        val subTv = TextView(ctx).apply {
            text = "当前版本：${BuildConfig.VERSION_NAME}"
            textSize = 14f
            setTextColor(Color.parseColor("#B0FFFFFF"))
            setPadding(0, (6f * dp).toInt(), 0, (12f * dp).toInt())
        }
        container.addView(subTv)

        val scroll = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (220f * dp).toInt()
            )
        }
        val notesTv = TextView(ctx).apply {
            text = notes.ifEmpty { "点击下方按钮下载并安装最新版本。" }
            textSize = 14f
            setTextColor(Color.parseColor("#E6FFFFFF"))
            setLineSpacing(0f, 1.3f)
        }
        scroll.addView(notesTv)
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
        val downloadBtn = makeActionBtn(if (apkUrl.isNotEmpty()) "立即下载安装" else "打开下载页").apply {
            setOnClickListener {
                if (apkUrl.isNotEmpty()) {
                    isEnabled = false
                    downloadAndInstallApk(apkUrl, statusTv, this, dialog)
                } else {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl)))
                    }
                    dialog.dismiss()
                }
            }
        }
        btnRow.addView(laterBtn)
        btnRow.addView(downloadBtn)
        container.addView(btnRow)

        dialog.setContentView(container)
        dialog.show()
        downloadBtn.requestFocus()
    }

    private fun downloadAndInstallApk(
        apkUrl: String,
        statusTv: TextView,
        downloadBtn: TextView,
        dialog: Dialog
    ) {
        val ctx = context ?: return
        val mainHandler = Handler(Looper.getMainLooper())
        statusTv.visibility = View.VISIBLE
        statusTv.text = "正在下载安装包..."
        Thread {
            try {
                val outFile = File(ctx.cacheDir, "bbll_revive_update.apk")
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "BBLL-Revive/${BuildConfig.VERSION_NAME}")
                }
                val total = conn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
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
                                    mainHandler.post {
                                        if (dialog.isShowing) {
                                            statusTv.text = "正在下载安装包... $pct%"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                mainHandler.post {
                    if (!isAdded) return@post
                    dialog.dismiss()
                    val apkUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", outFile)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(apkUri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { startActivity(intent) }.onFailure {
                        Toast.makeText(requireContext(), "无法调起安装器: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!isAdded) return@post
                    downloadBtn.isEnabled = true
                    statusTv.text = "下载失败: ${e.message ?: "网络异常"}"
                }
            }
        }.start()
    }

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

    private class OptionVH(val tv: TextView) : RecyclerView.ViewHolder(tv)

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

    companion object {
        /**
         * Exact original BBLL mapping from dmFontSize (30..55) to AkDanmaku textSizeScale.
         */
        fun dmFontSizeToScale(size: Int): Float = when (size) {
            30 -> 0.55f
            31 -> 0.60f
            32 -> 0.65f
            33 -> 0.70f
            34 -> 0.75f
            35 -> 0.80f
            36 -> 0.85f
            37 -> 0.90f
            38 -> 0.95f
            39 -> 1.00f
            40 -> 1.14f
            41 -> 1.30f
            42 -> 1.40f
            43 -> 1.50f
            44 -> 1.60f
            45 -> 1.70f
            46 -> 1.80f
            47 -> 2.00f
            48 -> 2.10f
            49 -> 2.20f
            50 -> 2.30f
            51 -> 2.40f
            52 -> 2.50f
            53 -> 2.60f
            54 -> 2.70f
            55 -> 2.80f
            else -> if (size < 30) 0.55f else 2.80f
        }

        fun dmSpeedToDurationMs(speed: Int): Long = when (speed) {
            1 -> 6200L
            2 -> 5200L
            3 -> 4500L
            4 -> 3800L
            5 -> 3200L
            else -> 3800L
        }

        fun dmAreaToScreenPart(area: String): Float = when (area) {
            "1/4" -> 0.25f
            "1/2" -> 0.50f
            "3/4" -> 0.75f
            "全屏" -> 1.00f
            else -> 0.25f
        }
    }
}
