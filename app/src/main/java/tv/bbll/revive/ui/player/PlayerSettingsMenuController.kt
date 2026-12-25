package tv.bbll.revive.ui.player

import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.ui.view.exoplayer.MyPlayerSettingView
import java.util.Locale

/**
 * Self-contained controller building and dispatching all in-player multi-level settings menus
 * (live quality, VOD quality, playback speed, subtitles, codec, audio track, aspect ratio,
 * danmaku appearance/filters, and auto-skip intro/outro).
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
        fun onCodecOrAudioChanged()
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
        settingView.showRootMenu("设置", buildMainOptions(), focusIndex)
    }

    private fun buildMainOptions(): List<MyPlayerSettingView.Option> {
        val subtitleOn = appPrefs.defaultSubtitle
        val codec = appPrefs.videoCodec
        val audio = appPrefs.defaultAudioQuality
        val skipIntro = appPrefs.skipIntroOutro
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
                title = "自动跳过片头片尾",
                value = if (skipIntro) "已开启" else "已关闭",
                iconRes = R.drawable.icon_fast_forward,
                hasSubmenu = true
            ) { showSkipIntroSubMenu() }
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
        val curIdx = speeds.indexOfFirst { kotlin.math.abs(it - current) < 0.05f }.coerceAtLeast(0)
        val items = speeds.map { sp ->
            MyPlayerSettingView.Option(
                title = "${sp}x",
                isChecked = kotlin.math.abs(sp - current) < 0.05f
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

    private fun showDanmakuSubMenu(push: Boolean, focusIndex: Int = 0) {
        val dmOn = callbacks.isDanmakuEnabled()
        val alpha = appPrefs.dmAlpha
        val fontSize = appPrefs.dmFontSize
        val area = appPrefs.dmScreenArea
        val speed = appPrefs.dmSpeed
        val allowTop = appPrefs.dmAllowTop
        val allowBottom = appPrefs.dmAllowBottom
        val items = listOf(
            MyPlayerSettingView.Option("弹幕开关", if (dmOn) "开" else "关", hasSubmenu = true) {
                callbacks.onDanmakuToggled(!dmOn)
                showDanmakuSubMenu(push = false, focusIndex = 0)
            },
            MyPlayerSettingView.Option("弹幕透明度", String.format(Locale.US, "%.2f", alpha), hasSubmenu = true) {
                val opts = listOf(0.4f, 0.6f, 0.8f, 1.0f)
                val curIdx = opts.indexOfFirst { kotlin.math.abs(it - alpha) < 0.05f }.coerceAtLeast(0)
                settingView.pushSubMenu("弹幕透明度", opts.map { v ->
                    MyPlayerSettingView.Option(
                        String.format(Locale.US, "%.2f", v),
                        isChecked = kotlin.math.abs(v - alpha) < 0.05f
                    ) {
                        appPrefs.dmAlpha = v
                        callbacks.onDanmakuConfigChanged(false)
                        settingView.popOrHide()
                        showDanmakuSubMenu(push = false, focusIndex = 1)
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
                        showDanmakuSubMenu(push = false, focusIndex = 2)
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
                        showDanmakuSubMenu(push = false, focusIndex = 3)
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
                        showDanmakuSubMenu(push = false, focusIndex = 4)
                    }
                }, curIdx)
            },
            MyPlayerSettingView.Option("允许顶部悬停弹幕", if (allowTop) "开" else "关", hasSubmenu = true) {
                appPrefs.dmAllowTop = !allowTop
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 5)
            },
            MyPlayerSettingView.Option("允许底部悬停弹幕", if (allowBottom) "开" else "关", hasSubmenu = true) {
                appPrefs.dmAllowBottom = !allowBottom
                callbacks.onDanmakuFilterChanged()
                showDanmakuSubMenu(push = false, focusIndex = 6)
            }
        )
        if (push) {
            settingView.pushSubMenu("弹幕设置", items, focusIndex)
        } else {
            settingView.replaceCurrentMenu("弹幕设置", items, focusIndex)
        }
    }

    private fun showSkipIntroSubMenu() {
        val cur = appPrefs.skipIntroOutro
        val items = listOf(
            MyPlayerSettingView.Option("已开启", isChecked = cur) {
                appPrefs.skipIntroOutro = true
                openMainMenu(focusIndex = 7)
            },
            MyPlayerSettingView.Option("已关闭", isChecked = !cur) {
                appPrefs.skipIntroOutro = false
                openMainMenu(focusIndex = 7)
            }
        )
        settingView.pushSubMenu("自动跳过片头片尾", items, if (cur) 0 else 1)
    }
}
