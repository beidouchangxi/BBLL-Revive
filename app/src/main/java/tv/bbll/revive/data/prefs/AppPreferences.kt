package tv.bbll.revive.data.prefs

import android.content.Context
import tv.bbll.revive.util.PrefUtil
import java.io.File

/**
 * Strongly-typed, centralized configuration repository for all BBLL Revive preferences.
 * Preserves 100% backward compatibility with existing SharedPreferences ("BLBL") keys.
 */
class AppPreferences(private val context: Context) {

    var cacheLimit: String
        get() = PrefUtil.getString(context, KEY_CACHE_LIMIT, "无限制")
        set(value) = PrefUtil.putString(context, KEY_CACHE_LIMIT, value)

    var startPage: String
        get() = PrefUtil.getString(context, KEY_START_PAGE, "推荐")
        set(value) = PrefUtil.putString(context, KEY_START_PAGE, value)

    /**
     * 0 = 按更新时间（最新在最前，默认）
     * 1 = 常看优先（原默认：动态常看列表 + 关注列表）
     * 2 = 按关注时间（最近关注在最前）
     * 3 = 按UP主名字（按名称/拼音升序）
     */
    var upListSortOrder: Int
        get() = PrefUtil.getInt(context, KEY_UP_LIST_SORT_ORDER, UP_LIST_SORT_UPDATE_TIME)
        set(value) = PrefUtil.putInt(context, KEY_UP_LIST_SORT_ORDER, value)

    var imageQualityLevel: Int
        get() = PrefUtil.getInt(context, KEY_IMAGE_QUALITY, 1)
        set(value) = PrefUtil.putInt(context, KEY_IMAGE_QUALITY, value)

    var appTheme: String
        get() = PrefUtil.getString(context, KEY_APP_THEME, "粉红")
        set(value) = PrefUtil.putString(context, KEY_APP_THEME, value)

    var fullScreenMode: Boolean
        get() = PrefUtil.getBoolean(context, KEY_FULL_SCREEN, true)
        set(value) = PrefUtil.putBoolean(context, KEY_FULL_SCREEN, value)

    var autoCheckUpdate: Boolean
        get() = PrefUtil.getBoolean(context, KEY_AUTO_CHECK_UPDATE, true)
        set(value) = PrefUtil.putBoolean(context, KEY_AUTO_CHECK_UPDATE, value)

    var ignoredUpdateTag: String
        get() = PrefUtil.getString(context, KEY_IGNORED_UPDATE_TAG, "")
        set(value) = PrefUtil.putString(context, KEY_IGNORED_UPDATE_TAG, value)

    var defaultQuality: Int
        get() = PrefUtil.getInt(context, KEY_DEFAULT_QUALITY, 80)
        set(value) = PrefUtil.putInt(context, KEY_DEFAULT_QUALITY, value)

    var defaultAudioQuality: String
        get() = PrefUtil.getString(context, KEY_DEFAULT_AUDIO_QUALITY, "192Kbps")
        set(value) = PrefUtil.putString(context, KEY_DEFAULT_AUDIO_QUALITY, value)

    var defaultPlaySpeed: Float
        get() = PrefUtil.getFloat(context, KEY_DEFAULT_PLAY_SPEED, 1.0f)
        set(value) = PrefUtil.putFloat(context, KEY_DEFAULT_PLAY_SPEED, value)

    /**
     * 0 = 什么都不做
     * 1 = 播放推荐视频
     * 2 = 播放列表中的下一个
     * 3 = 播放剧集和 PV 中的下一个
     */
    var continuationPlayType: Int
        get() = PrefUtil.getInt(context, KEY_CONTINUATION_PLAY, CONTINUATION_NONE)
        set(value) = PrefUtil.putInt(context, KEY_CONTINUATION_PLAY, value)

    var exitPlayerAfterPlay: Boolean
        get() = PrefUtil.getBoolean(context, KEY_EXIT_AFTER_PLAY, false)
        set(value) = PrefUtil.putBoolean(context, KEY_EXIT_AFTER_PLAY, value)

    /** 播放视频时保持屏幕常亮，防止电视/盒子在播放中自动进入系统屏保或息屏（默认开启）。 */
    var keepScreenOnInPlayer: Boolean
        get() = PrefUtil.getBoolean(context, KEY_KEEP_SCREEN_ON_IN_PLAYER, true)
        set(value) = PrefUtil.putBoolean(context, KEY_KEEP_SCREEN_ON_IN_PLAYER, value)

    var showSeekButtons: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_SEEK_BUTTONS, false)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_SEEK_BUTTONS, value)

    var videoCodec: String
        get() = PrefUtil.getString(context, KEY_VIDEO_CODEC, "HEVC")
        set(value) = PrefUtil.putString(context, KEY_VIDEO_CODEC, value)

    var defaultSubtitle: Boolean
        get() = PrefUtil.getBoolean(context, KEY_DEFAULT_SUBTITLE, false)
        set(value) = PrefUtil.putBoolean(context, KEY_DEFAULT_SUBTITLE, value)

    var subtitleFontSize: Int
        get() = PrefUtil.getInt(context, KEY_SUBTITLE_FONT_SIZE, 45)
        set(value) = PrefUtil.putInt(context, KEY_SUBTITLE_FONT_SIZE, value)

    var showDebug: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_DEBUG, false)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_DEBUG, value)

    var showVideoDetail: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_VIDEO_DETAIL, false)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_VIDEO_DETAIL, value)

    var showBottomProgressBar: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_BOTTOM_PROGRESS, true)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_BOTTOM_PROGRESS, value)

    var simpleKeyPress: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SIMPLE_KEY_PRESS, false)
        set(value) = PrefUtil.putBoolean(context, KEY_SIMPLE_KEY_PRESS, value)

    var defaultCoinCount: Int
        get() = PrefUtil.getInt(context, KEY_DEFAULT_COIN_COUNT, 2)
        set(value) = PrefUtil.putInt(context, KEY_DEFAULT_COIN_COUNT, value)

    var showPrevNextButtons: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_PREV_NEXT, false)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_PREV_NEXT, value)

    var showDmSwitchButton: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_DM_SWITCH_BTN, true)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_DM_SWITCH_BTN, value)

    var seekIntervalSec: Int
        get() = PrefUtil.getInt(context, KEY_SEEK_INTERVAL_SEC, 10)
        set(value) = PrefUtil.putInt(context, KEY_SEEK_INTERVAL_SEC, value)

    var showHighEnergyProgress: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_HIGH_ENERGY, true)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_HIGH_ENERGY, value)

    var skipIntroOutro: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SKIP_INTRO_OUTRO, true)
        set(value) = PrefUtil.putBoolean(context, KEY_SKIP_INTRO_OUTRO, value)

    var showClockInPlayer: Boolean
        get() = PrefUtil.getBoolean(context, KEY_SHOW_CLOCK, false)
        set(value) = PrefUtil.putBoolean(context, KEY_SHOW_CLOCK, value)

    var dmSwitch: Boolean
        get() = PrefUtil.getBoolean(context, KEY_DM_SWITCH, true)
        set(value) = PrefUtil.putBoolean(context, KEY_DM_SWITCH, value)

    var dmAlpha: Float
        get() = PrefUtil.getFloat(context, KEY_DM_ALPHA, 1.0f)
        set(value) = PrefUtil.putFloat(context, KEY_DM_ALPHA, value)

    var dmFontSize: Int
        get() = PrefUtil.getInt(context, KEY_DM_FONT_SIZE, 43)
        set(value) {
            PrefUtil.putInt(context, KEY_DM_FONT_SIZE, value)
            PrefUtil.putFloat(context, KEY_DM_TEXT_SCALE, dmFontSizeToScale(value))
        }

    var dmScreenArea: String
        get() = PrefUtil.getString(context, KEY_DM_SCREEN_AREA, "1/4")
        set(value) = PrefUtil.putString(context, KEY_DM_SCREEN_AREA, value)

    var dmSpeed: Int
        get() = PrefUtil.getInt(context, KEY_DM_SPEED, 4)
        set(value) = PrefUtil.putInt(context, KEY_DM_SPEED, value)

    var dmAllowTop: Boolean
        get() = PrefUtil.getBoolean(context, KEY_DM_ALLOW_TOP, false)
        set(value) = PrefUtil.putBoolean(context, KEY_DM_ALLOW_TOP, value)

    var dmAllowBottom: Boolean
        get() = PrefUtil.getBoolean(context, KEY_DM_ALLOW_BOTTOM, false)
        set(value) = PrefUtil.putBoolean(context, KEY_DM_ALLOW_BOTTOM, value)

    var dmBlockLevel: Int
        get() = PrefUtil.getInt(context, KEY_DM_BLOCK_LEVEL, 0)
        set(value) = PrefUtil.putInt(context, KEY_DM_BLOCK_LEVEL, value)

    var dmAllowColor: Boolean
        get() = PrefUtil.getBoolean(context, KEY_DM_ALLOW_COLOR, false)
        set(value) = PrefUtil.putBoolean(context, KEY_DM_ALLOW_COLOR, value)

    var searchHistoryJson: String
        get() = PrefUtil.getString(context, KEY_SEARCH_HISTORY, "[]")
        set(value) = PrefUtil.putString(context, KEY_SEARCH_HISTORY, value)

    var castEnabled: Boolean
        get() = PrefUtil.getBoolean(context, KEY_CAST_ENABLED, true)
        set(value) = PrefUtil.putBoolean(context, KEY_CAST_ENABLED, value)

    var castDeviceName: String
        get() = PrefUtil.getString(context, KEY_CAST_NAME, "")
        set(value) = PrefUtil.putString(context, KEY_CAST_NAME, value)

    var castDeviceUuid: String
        get() = PrefUtil.getString(context, KEY_CAST_UUID, "")
        set(value) = PrefUtil.putString(context, KEY_CAST_UUID, value)

    var logMinLevel: String
        get() = PrefUtil.getString(context, KEY_LOG_MIN_LEVEL, DEFAULT_LOG_MIN_LEVEL)
        set(value) = PrefUtil.putString(context, KEY_LOG_MIN_LEVEL, value)

    var logRecordHttp: Boolean
        get() = PrefUtil.getBoolean(context, KEY_LOG_RECORD_HTTP, DEFAULT_LOG_RECORD_HTTP)
        set(value) = PrefUtil.putBoolean(context, KEY_LOG_RECORD_HTTP, value)

    var logMaxEntries: Int
        get() = PrefUtil.getInt(context, KEY_LOG_MAX_ENTRIES, DEFAULT_LOG_MAX_ENTRIES)
        set(value) = PrefUtil.putInt(context, KEY_LOG_MAX_ENTRIES, value)

    fun resetLogSettings() {
        logMinLevel = DEFAULT_LOG_MIN_LEVEL
        logRecordHttp = DEFAULT_LOG_RECORD_HTTP
        logMaxEntries = DEFAULT_LOG_MAX_ENTRIES
    }

    fun enforceCacheLimit(cacheDir: File?) {
        val limitBytes = parseCacheLimitBytes(cacheLimit)
        if (limitBytes <= 0L || cacheDir == null || !cacheDir.exists()) return
        runCatching {
            val files = cacheDir.walkTopDown()
                .filter { it.isFile && !it.name.equals("journal", ignoreCase = true) }
                .sortedBy { it.lastModified() }
                .toList()
            var total = files.sumOf { it.length() }
            if (total <= limitBytes) return
            for (f in files) {
                if (total <= limitBytes) break
                val len = f.length()
                if (f.delete()) {
                    total -= len
                }
            }
        }
    }

    companion object {
        const val KEY_CACHE_LIMIT = "cacheLimit"
        const val KEY_START_PAGE = "startPage"
        const val KEY_UP_LIST_SORT_ORDER = "upListSortOrder"
        const val UP_LIST_SORT_UPDATE_TIME = 0
        const val UP_LIST_SORT_DEFAULT = 1
        const val UP_LIST_SORT_FOLLOW_TIME = 2
        const val UP_LIST_SORT_NAME = 3
        const val KEY_IMAGE_QUALITY = "imageQualityLevel"
        const val KEY_APP_THEME = "appTheme"
        const val KEY_FULL_SCREEN = "fullScreenMode"
        const val KEY_AUTO_CHECK_UPDATE = "autoCheckUpdate"
        const val KEY_IGNORED_UPDATE_TAG = "ignoredUpdateTag"
        const val KEY_DEFAULT_QUALITY = "defaultQuality"
        const val KEY_DEFAULT_AUDIO_QUALITY = "defaultAudioQuality"
        const val KEY_DEFAULT_PLAY_SPEED = "defaultPlaySpeed"
        const val KEY_CONTINUATION_PLAY = "continuationPlayType"
        const val CONTINUATION_NONE = 0
        const val CONTINUATION_RECOMMENDED = 1
        const val CONTINUATION_PLAYLIST_NEXT = 2
        const val CONTINUATION_EPISODE_AND_PV = 3
        const val KEY_EXIT_AFTER_PLAY = "exitPlayerAfterPlay"
        const val KEY_KEEP_SCREEN_ON_IN_PLAYER = "keepScreenOnInPlayer"
        const val KEY_SHOW_SEEK_BUTTONS = "showSeekButtons"
        const val KEY_VIDEO_CODEC = "videoCodec"
        const val KEY_DEFAULT_SUBTITLE = "defaultSubtitle"
        const val KEY_SUBTITLE_FONT_SIZE = "subtitleFontSize"
        const val KEY_SHOW_DEBUG = "showDebug"
        const val KEY_SHOW_VIDEO_DETAIL = "showVideoDetail"
        const val KEY_SHOW_BOTTOM_PROGRESS = "showBottomProgressBar"
        const val KEY_SIMPLE_KEY_PRESS = "simpleKeyPress"
        const val KEY_DEFAULT_COIN_COUNT = "defaultCoinCount"
        const val KEY_SHOW_PREV_NEXT = "showPrevNextButtons"
        const val KEY_SHOW_DM_SWITCH_BTN = "showDmSwitchButton"
        const val KEY_SEEK_INTERVAL_SEC = "seekIntervalSec"
        const val KEY_SHOW_HIGH_ENERGY = "showHighEnergyProgress"
        const val KEY_SKIP_INTRO_OUTRO = "skipIntroOutro"
        const val KEY_SHOW_CLOCK = "showClockInPlayer"
        const val KEY_DM_SWITCH = "dmSwitch"
        const val KEY_DM_ALPHA = "dmAlpha"
        const val KEY_DM_FONT_SIZE = "dmFontSize"
        const val KEY_DM_TEXT_SCALE = "dmTextScale"
        const val KEY_DM_SCREEN_AREA = "dmScreenArea"
        const val KEY_DM_SPEED = "dmSpeed"
        const val KEY_DM_ALLOW_TOP = "dmAllowTop"
        const val KEY_DM_ALLOW_BOTTOM = "dmAllowBottom"
        const val KEY_DM_BLOCK_LEVEL = "dmBlockLevel"
        const val KEY_DM_ALLOW_COLOR = "dmAllowColor"
        const val KEY_SEARCH_HISTORY = "search_history_v1"
        const val KEY_CAST_ENABLED = "biliCastEnabled"
        const val KEY_CAST_NAME = "biliCastDeviceName"
        const val KEY_CAST_UUID = "biliCastDeviceUuid"
        const val KEY_LOG_MIN_LEVEL = "appLogMinLevel"
        const val KEY_LOG_RECORD_HTTP = "appLogRecordHttp"
        const val KEY_LOG_MAX_ENTRIES = "appLogMaxEntries"
        const val DEFAULT_LOG_MIN_LEVEL = "E"
        const val DEFAULT_LOG_RECORD_HTTP = false
        const val DEFAULT_LOG_MAX_ENTRIES = 500

        fun parseCacheLimitBytes(label: String): Long = when (label.trim().uppercase()) {
            "10M" -> 10L * 1024L * 1024L
            "30M" -> 30L * 1024L * 1024L
            "50M" -> 50L * 1024L * 1024L
            "100M" -> 100L * 1024L * 1024L
            "500M" -> 500L * 1024L * 1024L
            else -> 0L
        }

        fun upListSortLabel(order: Int): String = when (order) {
            UP_LIST_SORT_DEFAULT -> "常看优先"
            UP_LIST_SORT_FOLLOW_TIME -> "按关注时间"
            UP_LIST_SORT_NAME -> "按UP主名字"
            else -> "按更新时间"
        }

        fun qualityLabel(qn: Int): String = when (qn) {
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

        fun continuationLabel(type: Int): String = when (type) {
            CONTINUATION_RECOMMENDED -> "播放推荐视频"
            CONTINUATION_PLAYLIST_NEXT -> "播放列表中的下一个"
            CONTINUATION_EPISODE_AND_PV -> "播放剧集和 PV 中的下一个"
            else -> "什么都不做"
        }

        fun dmBlockLabel(level: Int): String = if (level == 0) "关" else "LV$level"
    }
}
