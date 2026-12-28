package tv.bbll.revive.ui.player

import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.ui.view.exoplayer.MyPlayerSettingView
import java.util.Locale
import kotlin.math.abs

/**
 * Self-contained controller building and dispatching all in-player multi-level settings menus
 * (live quality, VOD quality, playback speed, subtitles, codec, audio track, aspect ratio,
 * complete danmaku settings, and complete playback settings matching SettingsFragment).
 */
class PlayerSettingsMenuController(
    private val settingView: MyPlayerSettingView,
    private val appPrefs: AppPreferences,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun getSelectedQuality(): Int
        fun onQualitySelected(qn: Int)
        fun getLiveQuality(): Int
        fun onLiveQualitySelected(qn: Int)
        fun getSelectedSpeed(): Float
        fun onSpeedSelected(speed: Float)
        fun getSelectedScreenRatio(): String
        fun onScreenRatioSelected(ratio: String)
        fun onSubtitleToggled(enabled: Boolean)
        fun onSubtitleFontSizeChanged(size: Int)
        fun onCodecOrAudioChanged()
        fun onPlaySettingsChanged()
        fun isDanmakuEnabled(): Boolean
        fun onDanmakuToggled(enabled: Boolean)
        fun onDanmakuConfigChanged(speedChanged: Boolean)
        fun onDanmakuFilterChanged()
    }

    fun openLiveQualityMenu() {
        val current = callbacks.getLiveQuality()
        val qualities = listOf(10000 to "原画", 400 to "蓝光", 250 to "超清", 150 to "高清")
        val curIdx = qualities.indexOfFirst { it.first == current }.coerceAtLeast(0)
        val opts = qualities.map { (qn, label) ->
            MyPlayerSettingView.Option(
                title = label,
                isChecked = (qn == current)
            ) {
                settingView.hide()
                callbacks.onLiveQualitySelected(qn)
            }
        }
        settingView.showRootMenu("画质", opts, curIdx)
    }

    fun openMainMenu(focusIndex: Int = 0) {
        settingView.showRootMenu("设置", buildMainOptions(), focusIndex) { buildMainOptions() }
    }

    private fun buildMainOptions(): List<MyPlayerSettingView.Option> {
        val subtitleOn = appPrefs.defaultSubtitle
        val codec = appPrefs.videoCodec
        val audio = appPrefs.defaultAudioQuality
        return listOf(
            MyPlayerSettingView.Option(
                title = "画质",
                value = AppPreferences.qualityLabel(callbacks.getSelectedQuality()),
                iconRes = R.drawable.icon_video_play_count,
                hasSubmenu = true
            ) { showQualitySubMenu() },
            MyPlayerSettingView.Option(
                title = "播放速度",
                value = "${callbacks.getSelectedSpeed()}x",
                iconRes = R.drawable.exo_styled_controls_speed,
                hasSubmenu = true
            ) { showSpeedSubMenu() },
            MyPlayerSettingView.Option(
                title = "字幕",
                value = if (subtitleOn) "开" else "关",
                iconRes = R.drawable.icon_subtitles,
                hasSubmenu = true
            ) { showSubtitleSubMenu() },
            MyPlayerSettingView.Option(
                title = "视频编码",
                value = codec,
                iconRes = R.drawable.icon_setting,
                hasSubmenu = true
            ) { showCodecSubMenu() },
            MyPlayerSettingView.Option(
                title = "音轨",
                value = audio,
                iconRes = R.drawable.exo_styled_controls_audiotrack,
                hasSubmenu = true
            ) { showAudioSubMenu() },
            MyPlayerSettingView.Option(
                title = "画面缩放",
                value = callbacks.getSelectedScreenRatio(),
                iconRes = R.drawable.icon_screen_ratio,
                hasSubmenu = true
            ) { showScreenRatioSubMenu() },
            MyPlayerSettingView.Option(
                title = "弹幕设置",
                value = "",
                iconRes = R.drawable.icon_dm_enable,
                hasSubmenu = true
            ) { showDanmakuSubMenu(push = true) },
            MyPlayerSettingView.Option(
                title = "播放设置",
                value = "",
                iconRes = R.drawable.icon_play,
                hasSubmenu = true
            ) { showPlaySettingsSubMenu(push = true) }
        )
    }

    private fun showQualitySubMenu() {
        val current = callbacks.getSelectedQuality()
        val qualities = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
        val curIdx = qualities.indexOf(current).coerceAtLeast(0)
        val items = qualities.map { qn ->
            MyPlayerSettingView.Option(
                title = AppPreferences.qualityLabel(qn),
                isChecked = (qn == current)
            ) {
                appPrefs.defaultQuality = qn
                settingView.hide()
                callbacks.onQualitySelected(qn)
            }
        }
        settingView.pushSubMenu("画质", items, curIdx)
    }

    private fun showSpeedSubMenu() {
        val current = callbacks.getSelectedSpeed()
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val curIdx = speeds.indexOfFirst { abs(it - current) < 0.05f }.coerceAtLeast(0)
        val items = speeds.map { sp ->
            MyPlayerSettingView.Option(
                title = "${sp}x",
                isChecked = abs(sp - current) < 0.05f
            ) {
                callbacks.onSpeedSelected(sp)
                openMainMenu(focusIndex = 1)
            }
        }
        settingView.pushSubMenu("播放速度", items, curIdx)
    }

    private fun showSubtitleSubMenu() {
        val cur = appPrefs.defaultSubtitle
        val items = listOf(
            MyPlayerSettingView.Option(title = "关", isChecked = !cur) {
                appPrefs.defaultSubtitle = false
                callbacks.onSubtitleToggled(false)
                openMainMenu(focusIndex = 2)
            },
            MyPlayerSettingView.Option(title = "开", isChecked = cur) {
                appPrefs.defaultSubtitle = true
                callbacks.onSubtitleToggled(true)
                openMainMenu(focusIndex = 2)
            }
        )
        settingView.pushSubMenu("字幕", items, if (cur) 1 else 0)
    }

    private fun showCodecSubMenu() {
        val codecs = listOf("HEVC", "AVC", "AV1")
        val cur = appPrefs.videoCodec
        val curIdx = codecs.indexOf(cur).coerceAtLeast(0)
        val items = codecs.map { c ->
            MyPlayerSettingView.Option(title = c, isChecked = (c == cur)) {
                appPrefs.videoCodec = c
                settingView.hide()
                callbacks.onCodecOrAudioChanged()
            }
        }
        settingView.pushSubMenu("视频编码", items, curIdx)
    }

    private fun showAudioSubMenu() {
        val audios = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
        val cur = appPrefs.defaultAudioQuality
        val curIdx = audios.indexOf(cur).coerceAtLeast(0)
        val items = audios.map { a ->
            MyPlayerSettingView.Option(title = a, isChecked = (a == cur)) {
                appPrefs.defaultAudioQuality = a
                settingView.hide()
                callbacks.onCodecOrAudioChanged()
            }
        }
        settingView.pushSubMenu("音轨", items, curIdx)
    }

    private fun showScreenRatioSubMenu() {
        val current = callbacks.getSelectedScreenRatio()
        val ratios = listOf("自适应", "填充", "拉伸", "16:9", "4:3")
        val curIdx = ratios.indexOf(current).coerceAtLeast(0)
        val items = ratios.map { r ->
            MyPlayerSettingView.Option(title = r, isChecked = (r == current)) {
                callbacks.onScreenRatioSelected(r)
                openMainMenu(focusIndex = 5)
            }
        }
        settingView.pushSubMenu("画面缩放", items, curIdx)
    }

    private fun buildDanmakuOptions(): List<MyPlayerSettingView.Option> {
        val dmOn = callbacks.isDanmakuEnabled()
        val alpha = appPrefs.dmAlpha
        val fontSize = appPrefs.dmFontSize
        val area = appPrefs.dmScreenArea
        val speed = appPrefs.dmSpeed
        val allowTop = appPrefs.dmAllowTop
        val allowBottom = appPrefs.dmAllowBottom
        val blockLevel = appPrefs.dmBlockLevel
        val allowColor = appPrefs.dmAllowColor

        return listOf(
            MyPlayerSettingView.Option("弹幕开关", toggleState = dmOn) {
                callbacks.onDanmakuToggled(!dmOn)
                showDanmakuSubMenu(push = false, focusIndex = 0)
            },
            MyPlayerSettingView.Option("弹幕透明度", String.format(Locale.US, "%.2f", alpha), hasSubmenu = true) {
                val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                val curIdx = opts.indexOfFirst { abs(it - alpha) < 0.05f }.coerceAtLeast(0)
                settingView.pushSubMenu("弹幕透明度", opts.map { v ->
                    MyPlayerSettingView.Option(
                        String.format(Locale.US, "%.2f", v),
                        isChecked = abs(v - alpha) < 0.05f
                    ) {
                        appPrefs.dmAlpha = v
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕字体大小", fontSize.toString(), hasSubmenu = true) {
                val opts = (30..55).toList()
                val curIdx = opts.indexOf(fontSize.coerceIn(30, 55)).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕字体大小", opts.map { sz ->
                    MyPlayerSettingView.Option(sz.toString(), isChecked = (sz == fontSize)) {
                        appPrefs.dmFontSize = sz
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕占屏比", area, hasSubmenu = true) {
                val opts = listOf("1/4", "1/2", "3/4", "全屏")
                val curIdx = opts.indexOf(area).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕占屏比", opts.map { a ->
                    MyPlayerSettingView.Option(a, isChecked = (a == area)) {
                        appPrefs.dmScreenArea = a
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("弹幕速度", speed.toString(), hasSubmenu = true) {
                val opts = listOf(1, 2, 3, 4, 5)
                val curIdx = opts.indexOf(speed).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕速度", opts.map { sp ->
                    MyPlayerSettingView.Option(sp.toString(), isChecked = (sp == speed)) {
                        appPrefs.dmSpeed = sp
                        callbacks.onDanmakuConfigChanged(true)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("允许顶部悬停弹幕", toggleState = allowTop) {
                appPrefs.dmAllowTop = !allowTop
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 5)
            },
            MyPlayerSettingView.Option("允许底部悬停弹幕", toggleState = allowBottom) {
                appPrefs.dmAllowBottom = !allowBottom
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 6)
            },
            MyPlayerSettingView.Option("弹幕智能屏蔽等级", AppPreferences.dmBlockLabel(blockLevel), hasSubmenu = true) {
                val opts = listOf(0, 1, 3, 5, 7, 9)
                val curIdx = opts.indexOf(blockLevel).coerceAtLeast(0)
                settingView.pushSubMenu("弹幕智能屏蔽等级", opts.map { lv ->
                    MyPlayerSettingView.Option(
                        AppPreferences.dmBlockLabel(lv),
                        isChecked = (lv == blockLevel)
                    ) {
                        appPrefs.dmBlockLevel = lv
                        callbacks.onDanmakuFilterChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("允许会员彩色弹幕", toggleState = allowColor) {
                appPrefs.dmAllowColor = !allowColor
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 8)
            }
        )
    }

    private fun showDanmakuSubMenu(push: Boolean, focusIndex: Int = 0) {
        val items = buildDanmakuOptions()
        if (push) {
            settingView.pushSubMenu("弹幕设置", items, focusIndex) { buildDanmakuOptions() }
        } else {
            settingView.replaceCurrentMenu("弹幕设置", items, focusIndex) { buildDanmakuOptions() }
        }
    }

    private fun buildPlaySettingsOptions(): List<MyPlayerSettingView.Option> {
        val defaultQuality = appPrefs.defaultQuality
        val defaultAudio = appPrefs.defaultAudioQuality
        val defaultSpeed = appPrefs.defaultPlaySpeed
        val continuation = appPrefs.continuationPlayType
        val exitAfterPlay = appPrefs.exitPlayerAfterPlay
        val showSeek = appPrefs.showSeekButtons
        val videoCodec = appPrefs.videoCodec
        val defaultSub = appPrefs.defaultSubtitle
        val subFontSize = appPrefs.subtitleFontSize
        val showDebug = appPrefs.showDebug
        val showVideoDetail = appPrefs.showVideoDetail
        val showBottomProgress = appPrefs.showBottomProgressBar
        val simpleKey = appPrefs.simpleKeyPress
        val coinCount = appPrefs.defaultCoinCount
        val showPrevNext = appPrefs.showPrevNextButtons
        val showDmBtn = appPrefs.showDmSwitchButton
        val seekInterval = appPrefs.seekIntervalSec
        val highEnergy = appPrefs.showHighEnergyProgress
        val skipIntro = appPrefs.skipIntroOutro
        val showClock = appPrefs.showClockInPlayer

        return listOf(
            MyPlayerSettingView.Option("默认画质", AppPreferences.qualityLabel(defaultQuality), hasSubmenu = true) {
                val qns = listOf(127, 126, 125, 120, 116, 112, 80, 64, 32)
                val curIdx = qns.indexOf(defaultQuality).coerceAtLeast(0)
                settingView.pushSubMenu("默认画质", qns.map { qn ->
                    MyPlayerSettingView.Option(AppPreferences.qualityLabel(qn), isChecked = (qn == defaultQuality)) {
                        appPrefs.defaultQuality = qn
                        callbacks.onQualitySelected(qn)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("默认音轨", defaultAudio, hasSubmenu = true) {
                val opts = listOf("Hi-Res", "杜比全景声", "192Kbps", "132Kbps", "64Kbps")
                val curIdx = opts.indexOf(defaultAudio).coerceAtLeast(0)
                settingView.pushSubMenu("默认音轨", opts.map { a ->
                    MyPlayerSettingView.Option(a, isChecked = (a == defaultAudio)) {
                        appPrefs.defaultAudioQuality = a
                        callbacks.onCodecOrAudioChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option(
                "默认播放速度",
                String.format(Locale.US, "%.2g", defaultSpeed),
                hasSubmenu = true
            ) {
                val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                val curIdx = speeds.indexOfFirst { abs(it - defaultSpeed) < 0.05f }.coerceAtLeast(0)
                settingView.pushSubMenu("默认播放速度", speeds.map { sp ->
                    MyPlayerSettingView.Option("${sp}x", isChecked = abs(sp - defaultSpeed) < 0.05f) {
                        appPrefs.defaultPlaySpeed = sp
                        callbacks.onSpeedSelected(sp)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option(
                "播放完成后",
                AppPreferences.continuationLabel(continuation),
                hasSubmenu = true
            ) {
                val opts = listOf(
                    "什么都不做",
                    "播放推荐视频",
                    "播放列表中的下一个",
                    "播放剧集和 PV 中的下一个"
                )
                val curIdx = continuation.coerceIn(0, opts.lastIndex)
                settingView.pushSubMenu("播放完成后", opts.mapIndexed { idx, label ->
                    MyPlayerSettingView.Option(label, isChecked = (idx == curIdx)) {
                        appPrefs.continuationPlayType = idx
                        callbacks.onPlaySettingsChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("都播完后退出播放器", toggleState = exitAfterPlay) {
                appPrefs.exitPlayerAfterPlay = !exitAfterPlay
                showPlaySettingsSubMenu(push = false, focusIndex = 4)
            },
            MyPlayerSettingView.Option("显示快进快退按钮", toggleState = showSeek) {
                appPrefs.showSeekButtons = !showSeek
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 5)
            },
            MyPlayerSettingView.Option("视频编码", videoCodec, hasSubmenu = true) {
                val opts = listOf("HEVC", "AVC", "AV1")
                val curIdx = opts.indexOf(videoCodec).coerceAtLeast(0)
                settingView.pushSubMenu("视频编码", opts.map { c ->
                    MyPlayerSettingView.Option(c, isChecked = (c == videoCodec)) {
                        appPrefs.videoCodec = c
                        callbacks.onCodecOrAudioChanged()
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("默认启用字幕", toggleState = defaultSub) {
                val next = !defaultSub
                appPrefs.defaultSubtitle = next
                callbacks.onSubtitleToggled(next)
                showPlaySettingsSubMenu(push = false, focusIndex = 7)
            },
            MyPlayerSettingView.Option("字幕字号", subFontSize.toString(), hasSubmenu = true) {
                val sizes = listOf(35, 40, 45, 50, 55)
                val curIdx = sizes.indexOf(subFontSize).coerceAtLeast(0)
                settingView.pushSubMenu("字幕字号", sizes.map { sz ->
                    MyPlayerSettingView.Option(sz.toString(), isChecked = (sz == subFontSize)) {
                        appPrefs.subtitleFontSize = sz
                        callbacks.onSubtitleFontSizeChanged(sz)
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("显示视频调试信息", toggleState = showDebug) {
                appPrefs.showDebug = !showDebug
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 9)
            },
            MyPlayerSettingView.Option("显示视频详情页", toggleState = showVideoDetail) {
                appPrefs.showVideoDetail = !showVideoDetail
                showPlaySettingsSubMenu(push = false, focusIndex = 10)
            },
            MyPlayerSettingView.Option("显示底部常驻进度条", toggleState = showBottomProgress) {
                appPrefs.showBottomProgressBar = !showBottomProgress
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 11)
            },
            MyPlayerSettingView.Option("简化操作按键", toggleState = simpleKey) {
                appPrefs.simpleKeyPress = !simpleKey
                showPlaySettingsSubMenu(push = false, focusIndex = 12)
            },
            MyPlayerSettingView.Option("默认投币数", coinCount.toString(), hasSubmenu = true) {
                val opts = listOf(1, 2)
                val curIdx = if (coinCount == 1) 0 else 1
                settingView.pushSubMenu("默认投币数", opts.map { c ->
                    MyPlayerSettingView.Option(c.toString(), isChecked = (c == coinCount)) {
                        appPrefs.defaultCoinCount = c
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("显示上下集切换按钮", toggleState = showPrevNext) {
                appPrefs.showPrevNextButtons = !showPrevNext
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 14)
            },
            MyPlayerSettingView.Option("显示弹幕开关按钮", toggleState = showDmBtn) {
                appPrefs.showDmSwitchButton = !showDmBtn
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 15)
            },
            MyPlayerSettingView.Option("快进快退时间间隔", "${seekInterval}s", hasSubmenu = true) {
                val opts = listOf(5, 10, 15, 30)
                val curIdx = opts.indexOf(seekInterval).coerceAtLeast(0)
                settingView.pushSubMenu("快进快退时间间隔", opts.map { sec ->
                    MyPlayerSettingView.Option("${sec}s", isChecked = (sec == seekInterval)) {
                        appPrefs.seekIntervalSec = sec
                        settingView.popOrHide()
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("高能进度条", toggleState = highEnergy) {
                appPrefs.showHighEnergyProgress = !highEnergy
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 17)
            },
            MyPlayerSettingView.Option("跳过片头片尾", toggleState = skipIntro) {
                appPrefs.skipIntroOutro = !skipIntro
                showPlaySettingsSubMenu(push = false, focusIndex = 18)
            },
            MyPlayerSettingView.Option("播放时显示时间", toggleState = showClock) {
                appPrefs.showClockInPlayer = !showClock
                callbacks.onPlaySettingsChanged()
                showPlaySettingsSubMenu(push = false, focusIndex = 19)
            }
        )
    }

    private fun showPlaySettingsSubMenu(push: Boolean, focusIndex: Int = 0) {
        val items = buildPlaySettingsOptions()
        if (push) {
            settingView.pushSubMenu("播放设置", items, focusIndex) { buildPlaySettingsOptions() }
        } else {
            settingView.replaceCurrentMenu("播放设置", items, focusIndex) { buildPlaySettingsOptions() }
        }
    }
}
