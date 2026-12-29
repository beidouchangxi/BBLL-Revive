package tv.bbll.revive.ui.fragment

import android.content.Context
import android.os.Build
import android.widget.Toast
import tv.bbll.revive.BuildConfig
import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.dialog.AppLogDialog
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.DeviceCapabilityDetector
import java.util.Locale

internal enum class SettingSection {
    COMMON, PLAY, DANMAKU, CAST, LOG, ABOUT, DEVICE
}

/**
 * Per-section preference row builders extracted from [SettingsFragment] so each category
 * stays concise, strongly typed, and easy to evolve independently.
 */
internal class SettingsSectionBuilder(
    private val appPrefs: AppPreferences,
    private val networkManager: NetworkManager,
    private val castManager: CastManager,
    private val host: Host
) {

    interface Host {
        fun requireHostContext(): Context
        fun screenResolutionPrefix(): String
        fun cachedCacheSizeText(): String
        fun cachedDeviceCap(): DeviceCapabilityDetector.DeviceReport?
        fun cachedLanIp(): String?
        fun refreshRow(pos: Int)
        fun reloadSection(section: SettingSection)
        fun showOptionDialog(title: String, options: List<String>, currentIndex: Int, onSelected: (Int) -> Unit)
        fun showBooleanOptionDialog(title: String, currentValue: Boolean, rowPos: Int, onSave: (Boolean) -> Unit)
        fun clearCacheAsync(rowPos: Int)
        fun checkForGitHubUpdate()
        fun onThemeChanged()
        fun onFullScreenChanged()
        fun showCastNameDialog(rowPos: Int)
        fun showCastDebugDialog()
        fun showHardwareDetailDialog(title: String, detailText: String)
    }

    fun buildRows(section: SettingSection): List<SettingsFragment.SettingRow> = when (section) {
        SettingSection.COMMON -> buildCommonRows()
        SettingSection.PLAY -> buildPlayRows()
        SettingSection.DANMAKU -> buildDanmakuRows()
        SettingSection.CAST -> buildCastRows()
        SettingSection.LOG -> buildLogRows()
        SettingSection.DEVICE -> buildDeviceRows()
        SettingSection.ABOUT -> emptyList()
    }

    private fun buildCommonRows(): List<SettingsFragment.SettingRow> = listOf(
        SettingsFragment.SettingRow("清除缓存", host.cachedCacheSizeText()) { pos ->
            host.showOptionDialog("清除缓存", listOf("确认清除缓存", "取消"), 0) { idx ->
                if (idx == 0) host.clearCacheAsync(pos)
            }
        },
        SettingsFragment.SettingRow("缓存限制", appPrefs.cacheLimit) { pos ->
            val opts = listOf("无限制", "10M", "30M", "50M", "100M", "500M")
            host.showOptionDialog("缓存限制", opts, opts.indexOf(appPrefs.cacheLimit)) { idx ->
                appPrefs.cacheLimit = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("检查更新", BuildConfig.VERSION_NAME) {
            host.checkForGitHubUpdate()
        },
        SettingsFragment.SettingRow("启动时自动检查更新", onOff(appPrefs.autoCheckUpdate)) { pos ->
            host.showBooleanOptionDialog("启动时自动检查更新", appPrefs.autoCheckUpdate, pos) {
                appPrefs.autoCheckUpdate = it
            }
        },
        SettingsFragment.SettingRow("默认启动页面", appPrefs.startPage) { pos ->
            val opts = listOf("推荐", "热门", "番剧", "影视", "分区", "动态", "历史", "稍后观看")
            host.showOptionDialog("默认启动页面", opts, opts.indexOf(appPrefs.startPage)) { idx ->
                appPrefs.startPage = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("UP主列表排序", AppPreferences.upListSortLabel(appPrefs.upListSortOrder)) { pos ->
            val opts = listOf("按更新时间", "常看优先", "按关注时间", "按UP主名字")
            val cur = appPrefs.upListSortOrder.coerceIn(0, opts.lastIndex)
            host.showOptionDialog("UP主列表排序", opts, cur) { idx ->
                appPrefs.upListSortOrder = idx
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("图片质量", imageQualityLabel(appPrefs.imageQualityLevel)) { pos ->
            val opts = listOf("低尺寸", "中尺寸", "原图")
            host.showOptionDialog("图片质量", opts, appPrefs.imageQualityLevel) { idx ->
                appPrefs.imageQualityLevel = idx
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("主题", appPrefs.appTheme) { pos ->
            val opts = listOf("粉红", "黑色", "灰色")
            host.showOptionDialog("主题", opts, opts.indexOf(appPrefs.appTheme)) { idx ->
                appPrefs.appTheme = opts[idx]
                host.onThemeChanged()
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("以全屏模式运行", onOff(appPrefs.fullScreenMode)) { pos ->
            host.showBooleanOptionDialog("以全屏模式运行", appPrefs.fullScreenMode, pos) {
                appPrefs.fullScreenMode = it
                host.onFullScreenChanged()
            }
        }
    )

    private fun buildPlayRows(): List<SettingsFragment.SettingRow> = listOf(
        SettingsFragment.SettingRow("默认画质", AppPreferences.qualityLabel(appPrefs.defaultQuality)) { pos ->
            val qns = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
            val labels = qns.map { AppPreferences.qualityLabel(it) }
            host.showOptionDialog("默认画质", labels, qns.indexOf(appPrefs.defaultQuality)) { idx ->
                appPrefs.defaultQuality = qns[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("默认音轨", appPrefs.defaultAudioQuality) { pos ->
            val opts = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
            host.showOptionDialog("默认音轨", opts, opts.indexOf(appPrefs.defaultAudioQuality)) { idx ->
                appPrefs.defaultAudioQuality = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("默认播放速度", String.format(Locale.US, "%.2g", appPrefs.defaultPlaySpeed)) { pos ->
            val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
            val labels = speeds.map { "${it}x" }
            val cur = appPrefs.defaultPlaySpeed
            val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
            host.showOptionDialog("默认播放速度", labels, curIdx) { idx ->
                appPrefs.defaultPlaySpeed = speeds[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("播放完成后", AppPreferences.continuationLabel(appPrefs.continuationPlayType)) { pos ->
            val opts = listOf(
                "什么都不做",
                "播放推荐视频",
                "播放列表中的下一个",
                "播放剧集和 PV 中的下一个"
            )
            val cur = appPrefs.continuationPlayType.coerceIn(0, opts.lastIndex)
            host.showOptionDialog("播放完成后", opts, cur) { idx ->
                appPrefs.continuationPlayType = idx
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("都播完后退出播放器", onOff(appPrefs.exitPlayerAfterPlay)) { pos ->
            host.showBooleanOptionDialog("都播完后退出播放器", appPrefs.exitPlayerAfterPlay, pos) {
                appPrefs.exitPlayerAfterPlay = it
            }
        },
        SettingsFragment.SettingRow("播放时保持屏幕常亮", onOff(appPrefs.keepScreenOnInPlayer)) { pos ->
            host.showBooleanOptionDialog("播放时保持屏幕常亮", appPrefs.keepScreenOnInPlayer, pos) {
                appPrefs.keepScreenOnInPlayer = it
            }
        },
        SettingsFragment.SettingRow("显示快进快退按钮", onOff(appPrefs.showSeekButtons)) { pos ->
            host.showBooleanOptionDialog("显示快进快退按钮", appPrefs.showSeekButtons, pos) {
                appPrefs.showSeekButtons = it
            }
        },
        SettingsFragment.SettingRow("视频编码", appPrefs.videoCodec) { pos ->
            val opts = listOf("HEVC", "AVC", "AV1")
            host.showOptionDialog("视频编码", opts, opts.indexOf(appPrefs.videoCodec)) { idx ->
                appPrefs.videoCodec = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("默认启用字幕", onOff(appPrefs.defaultSubtitle)) { pos ->
            host.showBooleanOptionDialog("默认启用字幕", appPrefs.defaultSubtitle, pos) {
                appPrefs.defaultSubtitle = it
            }
        },
        SettingsFragment.SettingRow("字幕字号", appPrefs.subtitleFontSize.toString()) { pos ->
            val sizes = listOf(35, 40, 45, 50, 55)
            host.showOptionDialog("字幕字号", sizes.map { it.toString() }, sizes.indexOf(appPrefs.subtitleFontSize)) { idx ->
                appPrefs.subtitleFontSize = sizes[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("显示视频调试信息", onOff(appPrefs.showDebug)) { pos ->
            host.showBooleanOptionDialog("显示视频调试信息", appPrefs.showDebug, pos) {
                appPrefs.showDebug = it
            }
        },
        SettingsFragment.SettingRow("显示视频详情页", onOff(appPrefs.showVideoDetail)) { pos ->
            host.showBooleanOptionDialog("显示视频详情页", appPrefs.showVideoDetail, pos) {
                appPrefs.showVideoDetail = it
            }
        },
        SettingsFragment.SettingRow("显示底部常驻进度条", onOff(appPrefs.showBottomProgressBar)) { pos ->
            host.showBooleanOptionDialog("显示底部常驻进度条", appPrefs.showBottomProgressBar, pos) {
                appPrefs.showBottomProgressBar = it
            }
        },
        SettingsFragment.SettingRow("简化操作按键", onOff(appPrefs.simpleKeyPress)) { pos ->
            host.showBooleanOptionDialog("简化操作按键", appPrefs.simpleKeyPress, pos) {
                appPrefs.simpleKeyPress = it
            }
        },
        SettingsFragment.SettingRow("默认投币数", appPrefs.defaultCoinCount.toString()) { pos ->
            val opts = listOf("1", "2")
            host.showOptionDialog("默认投币数", opts, if (appPrefs.defaultCoinCount == 1) 0 else 1) { idx ->
                appPrefs.defaultCoinCount = if (idx == 0) 1 else 2
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("显示上下集切换按钮", onOff(appPrefs.showPrevNextButtons)) { pos ->
            host.showBooleanOptionDialog("显示上下集切换按钮", appPrefs.showPrevNextButtons, pos) {
                appPrefs.showPrevNextButtons = it
            }
        },
        SettingsFragment.SettingRow("显示弹幕开关按钮", onOff(appPrefs.showDmSwitchButton)) { pos ->
            host.showBooleanOptionDialog("显示弹幕开关按钮", appPrefs.showDmSwitchButton, pos) {
                appPrefs.showDmSwitchButton = it
            }
        },
        SettingsFragment.SettingRow("快进快退时间间隔", "${appPrefs.seekIntervalSec}s") { pos ->
            val opts = listOf(5, 10, 15, 30)
            host.showOptionDialog("快进快退时间间隔", opts.map { "${it}s" }, opts.indexOf(appPrefs.seekIntervalSec)) { idx ->
                appPrefs.seekIntervalSec = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("高能进度条", onOff(appPrefs.showHighEnergyProgress)) { pos ->
            host.showBooleanOptionDialog("高能进度条", appPrefs.showHighEnergyProgress, pos) {
                appPrefs.showHighEnergyProgress = it
            }
        },
        SettingsFragment.SettingRow("跳过片头片尾", onOff(appPrefs.skipIntroOutro)) { pos ->
            host.showBooleanOptionDialog("跳过片头片尾", appPrefs.skipIntroOutro, pos) {
                appPrefs.skipIntroOutro = it
            }
        },
        SettingsFragment.SettingRow("播放时显示时间", onOff(appPrefs.showClockInPlayer)) { pos ->
            host.showBooleanOptionDialog("播放时显示时间", appPrefs.showClockInPlayer, pos) {
                appPrefs.showClockInPlayer = it
            }
        }
    )

    private fun buildDanmakuRows(): List<SettingsFragment.SettingRow> = listOf(
        SettingsFragment.SettingRow("弹幕开关", onOff(appPrefs.dmSwitch)) { pos ->
            host.showBooleanOptionDialog("弹幕开关", appPrefs.dmSwitch, pos) {
                appPrefs.dmSwitch = it
            }
        },
        SettingsFragment.SettingRow("弹幕透明度", String.format(Locale.US, "%.2f", appPrefs.dmAlpha)) { pos ->
            val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
            val cur = appPrefs.dmAlpha
            val curIdx = opts.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f }
            host.showOptionDialog("弹幕透明度", opts.map { String.format(Locale.US, "%.2f", it) }, curIdx) { idx ->
                appPrefs.dmAlpha = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("弹幕字体大小", appPrefs.dmFontSize.toString()) { pos ->
            val opts = (30..55).toList()
            val cur = appPrefs.dmFontSize.coerceIn(30, 55)
            host.showOptionDialog("弹幕字体大小", opts.map { it.toString() }, opts.indexOf(cur)) { idx ->
                appPrefs.dmFontSize = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("弹幕占屏比", appPrefs.dmScreenArea) { pos ->
            val opts = listOf("1/4", "1/2", "3/4", "全屏")
            host.showOptionDialog("弹幕占屏比", opts, opts.indexOf(appPrefs.dmScreenArea)) { idx ->
                appPrefs.dmScreenArea = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("弹幕速度", appPrefs.dmSpeed.toString()) { pos ->
            val opts = listOf(1, 2, 3, 4, 5)
            host.showOptionDialog("弹幕速度", opts.map { it.toString() }, opts.indexOf(appPrefs.dmSpeed)) { idx ->
                appPrefs.dmSpeed = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("允许顶部悬停弹幕", onOff(appPrefs.dmAllowTop)) { pos ->
            host.showBooleanOptionDialog("允许顶部悬停弹幕", appPrefs.dmAllowTop, pos) {
                appPrefs.dmAllowTop = it
            }
        },
        SettingsFragment.SettingRow("允许底部悬停弹幕", onOff(appPrefs.dmAllowBottom)) { pos ->
            host.showBooleanOptionDialog("允许底部悬停弹幕", appPrefs.dmAllowBottom, pos) {
                appPrefs.dmAllowBottom = it
            }
        },
        SettingsFragment.SettingRow("弹幕智能屏蔽等级", AppPreferences.dmBlockLabel(appPrefs.dmBlockLevel)) { pos ->
            val opts = listOf(0, 1, 3, 5, 7, 9)
            host.showOptionDialog("弹幕智能屏蔽等级", opts.map { AppPreferences.dmBlockLabel(it) }, opts.indexOf(appPrefs.dmBlockLevel)) { idx ->
                appPrefs.dmBlockLevel = opts[idx]
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("允许会员彩色弹幕", onOff(appPrefs.dmAllowColor)) { pos ->
            host.showBooleanOptionDialog("允许会员彩色弹幕", appPrefs.dmAllowColor, pos) {
                appPrefs.dmAllowColor = it
            }
        }
    )

    private fun buildCastRows(): List<SettingsFragment.SettingRow> = listOf(
        SettingsFragment.SettingRow(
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
            host.showOptionDialog(
                "哔哩必连投屏（局域网接收）",
                listOf("开", "关"),
                if (castManager.isEnabled()) 0 else 1
            ) { idx ->
                castManager.setEnabled(idx == 0)
                host.refreshRow(pos)
            }
        },
        SettingsFragment.SettingRow("投屏设备名称", castManager.getDeviceName()) { pos ->
            host.showCastNameDialog(pos)
        },
        SettingsFragment.SettingRow(
            "投屏状态与调试日志",
            "SSDP:${CastDebugLog.ssdpSearchCount.get()} NVA:${CastDebugLog.nvaFrameCount.get()}"
        ) {
            host.showCastDebugDialog()
        }
    )

    private fun buildLogRows(): List<SettingsFragment.SettingRow> {
        val ctx = host.requireHostContext()
        val webUrl = if (CastDebugLog.isRunning && CastDebugLog.listenIp.isNotEmpty()) {
            "http://${CastDebugLog.listenIp}:${CastDebugLog.listenPort}/debug"
        } else {
            "开启投屏服务后可用"
        }
        val levelCodes = listOf("E", "W", "I", "D")
        val levelLabels = listOf("ERROR", "WARN", "INFO", "DEBUG (全部)")
        val curLevelLabel = levelLabels.getOrElse(levelCodes.indexOf(appPrefs.logMinLevel)) { "ERROR" }
        return listOf(
            SettingsFragment.SettingRow("查看应用日志", "${AppLog.count()} 条") {
                AppLogDialog.show(ctx, AppLogDialog.Mode.APP) {
                    host.reloadSection(SettingSection.LOG)
                }
            },
            SettingsFragment.SettingRow("查看进程 Logcat", "实时抓取") {
                AppLogDialog.show(ctx, AppLogDialog.Mode.LOGCAT)
            },
            SettingsFragment.SettingRow("查看最近崩溃日志", if (AppLog.hasLastCrash()) "有记录" else "无") {
                AppLogDialog.show(ctx, AppLogDialog.Mode.CRASH) {
                    host.reloadSection(SettingSection.LOG)
                }
            },
            SettingsFragment.SettingRow("局域网网页日志", webUrl),
            SettingsFragment.SettingRow("日志记录级别", curLevelLabel) { pos ->
                val curIdx = levelCodes.indexOf(appPrefs.logMinLevel).coerceAtLeast(0)
                host.showOptionDialog("日志记录级别", levelLabels, curIdx) { idx ->
                    appPrefs.logMinLevel = levelCodes[idx]
                    AppLog.applyConfig(appPrefs.logMinLevel, appPrefs.logMaxEntries, appPrefs.logRecordHttp)
                    host.refreshRow(pos)
                }
            },
            SettingsFragment.SettingRow("记录网络接口日志", onOff(appPrefs.logRecordHttp)) { pos ->
                host.showBooleanOptionDialog("记录网络接口日志", appPrefs.logRecordHttp, pos) {
                    appPrefs.logRecordHttp = it
                    AppLog.applyConfig(appPrefs.logMinLevel, appPrefs.logMaxEntries, appPrefs.logRecordHttp)
                }
            },
            SettingsFragment.SettingRow("日志缓存上限", "${appPrefs.logMaxEntries} 条") { pos ->
                val opts = listOf(500, 1000, 2000, 5000)
                val curIdx = opts.indexOf(appPrefs.logMaxEntries).let { if (it >= 0) it else 0 }
                host.showOptionDialog("日志缓存上限", opts.map { "$it 条" }, curIdx) { idx ->
                    appPrefs.logMaxEntries = opts[idx]
                    AppLog.applyConfig(appPrefs.logMinLevel, appPrefs.logMaxEntries, appPrefs.logRecordHttp)
                    host.refreshRow(pos)
                }
            },
            SettingsFragment.SettingRow("清空所有日志", "内存 + 崩溃记录") {
                host.showOptionDialog("清空所有日志", listOf("确认清空", "取消"), 0) { idx ->
                    if (idx == 0) {
                        AppLog.clear()
                        AppLog.clearLastCrash()
                        Toast.makeText(ctx, "日志已清空", Toast.LENGTH_SHORT).show()
                        host.reloadSection(SettingSection.LOG)
                    }
                }
            },
            SettingsFragment.SettingRow("重置日志设置", "恢复默认配置") {
                host.showOptionDialog("重置日志设置", listOf("确认重置", "取消"), 0) { idx ->
                    if (idx == 0) {
                        appPrefs.resetLogSettings()
                        AppLog.applyConfig(appPrefs.logMinLevel, appPrefs.logMaxEntries, appPrefs.logRecordHttp)
                        Toast.makeText(ctx, "已重置为默认日志设置", Toast.LENGTH_SHORT).show()
                        host.reloadSection(SettingSection.LOG)
                    }
                }
            }
        )
    }

    private fun buildDeviceRows(): List<SettingsFragment.SettingRow> {
        val cap = host.cachedDeviceCap()
        val ipStr = host.cachedLanIp() ?: "检测中..."
        val resWithHz = buildString {
            append(host.screenResolutionPrefix())
            if ((cap?.refreshRateHz ?: 0) > 0) append(" @ ${cap!!.refreshRateHz}Hz")
        }
        return listOf(
            SettingsFragment.SettingRow("视频硬解能力", cap?.videoSummary() ?: "检测中...") {
                cap?.let { host.showHardwareDetailDialog("视频硬解能力详情", it.videoDetailText()) }
            },
            SettingsFragment.SettingRow("HDR 显示能力", cap?.hdrSummary() ?: "检测中...") {
                cap?.let { host.showHardwareDetailDialog("HDR 显示能力详情", it.hdrDetailText()) }
            },
            SettingsFragment.SettingRow("音频解码能力", cap?.audioSummary() ?: "检测中...") {
                cap?.let { host.showHardwareDetailDialog("音频解码能力详情", it.audioDetailText()) }
            },
            SettingsFragment.SettingRow("运行内存", cap?.memorySummary ?: "检测中..."),
            SettingsFragment.SettingRow("内部存储", cap?.storageSummary ?: "检测中..."),
            SettingsFragment.SettingRow("分辨率", resWithHz),
            SettingsFragment.SettingRow("CPU", "${Build.HARDWARE} ${Build.SUPPORTED_ABIS.joinToString(" ")}"),
            SettingsFragment.SettingRow("设备", "${Build.MANUFACTURER} ${Build.MODEL}"),
            SettingsFragment.SettingRow("系统", "Android ${Build.VERSION.RELEASE} API${Build.VERSION.SDK_INT}"),
            SettingsFragment.SettingRow("网络", ipStr),
            SettingsFragment.SettingRow("User-Agent", networkManager.currentUA.take(46) + "...") {
                host.showHardwareDetailDialog("User-Agent 详情", networkManager.currentUA)
            }
        )
    }

    private fun onOff(v: Boolean) = if (v) "开" else "关"

    private fun imageQualityLabel(level: Int) = when (level) {
        0 -> "低尺寸"
        2 -> "原图"
        else -> "中尺寸"
    }
}
