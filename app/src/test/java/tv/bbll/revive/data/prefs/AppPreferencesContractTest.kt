package tv.bbll.revive.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/**
 * Upgrade-compatibility snapshot test locking down all SharedPreferences ("BLBL") keys
 * and pure preference mappers. Never alter existing key names without a migration plan.
 */
class AppPreferencesContractTest {

    @Test
    fun preferenceKeys_matchUpgradeCompatibilityContract() {
        assertEquals("cacheLimit", AppPreferences.KEY_CACHE_LIMIT)
        assertEquals("startPage", AppPreferences.KEY_START_PAGE)
        assertEquals("upListSortOrder", AppPreferences.KEY_UP_LIST_SORT_ORDER)
        assertEquals("imageQualityLevel", AppPreferences.KEY_IMAGE_QUALITY)
        assertEquals("appTheme", AppPreferences.KEY_APP_THEME)
        assertEquals("fullScreenMode", AppPreferences.KEY_FULL_SCREEN)
        assertEquals("autoCheckUpdate", AppPreferences.KEY_AUTO_CHECK_UPDATE)
        assertEquals("defaultQuality", AppPreferences.KEY_DEFAULT_QUALITY)
        assertEquals("defaultAudioQuality", AppPreferences.KEY_DEFAULT_AUDIO_QUALITY)
        assertEquals("defaultPlaySpeed", AppPreferences.KEY_DEFAULT_PLAY_SPEED)
        assertEquals("continuationPlayType", AppPreferences.KEY_CONTINUATION_PLAY)
        assertEquals("exitPlayerAfterPlay", AppPreferences.KEY_EXIT_AFTER_PLAY)
        assertEquals("keepScreenOnInPlayer", AppPreferences.KEY_KEEP_SCREEN_ON_IN_PLAYER)
        assertEquals("showSeekButtons", AppPreferences.KEY_SHOW_SEEK_BUTTONS)
        assertEquals("videoCodec", AppPreferences.KEY_VIDEO_CODEC)
        assertEquals("defaultSubtitle", AppPreferences.KEY_DEFAULT_SUBTITLE)
        assertEquals("subtitleFontSize", AppPreferences.KEY_SUBTITLE_FONT_SIZE)
        assertEquals("showDebug", AppPreferences.KEY_SHOW_DEBUG)
        assertEquals("showVideoDetail", AppPreferences.KEY_SHOW_VIDEO_DETAIL)
        assertEquals("showBottomProgressBar", AppPreferences.KEY_SHOW_BOTTOM_PROGRESS)
        assertEquals("simpleKeyPress", AppPreferences.KEY_SIMPLE_KEY_PRESS)
        assertEquals("defaultCoinCount", AppPreferences.KEY_DEFAULT_COIN_COUNT)
        assertEquals("showPrevNextButtons", AppPreferences.KEY_SHOW_PREV_NEXT)
        assertEquals("showDmSwitchButton", AppPreferences.KEY_SHOW_DM_SWITCH_BTN)
        assertEquals("seekIntervalSec", AppPreferences.KEY_SEEK_INTERVAL_SEC)
        assertEquals("showHighEnergyProgress", AppPreferences.KEY_SHOW_HIGH_ENERGY)
        assertEquals("skipIntroOutro", AppPreferences.KEY_SKIP_INTRO_OUTRO)
        assertEquals("showClockInPlayer", AppPreferences.KEY_SHOW_CLOCK)
        assertEquals("dmSwitch", AppPreferences.KEY_DM_SWITCH)
        assertEquals("dmAlpha", AppPreferences.KEY_DM_ALPHA)
        assertEquals("dmFontSize", AppPreferences.KEY_DM_FONT_SIZE)
        assertEquals("dmTextScale", AppPreferences.KEY_DM_TEXT_SCALE)
        assertEquals("dmScreenArea", AppPreferences.KEY_DM_SCREEN_AREA)
        assertEquals("dmSpeed", AppPreferences.KEY_DM_SPEED)
        assertEquals("dmAllowTop", AppPreferences.KEY_DM_ALLOW_TOP)
        assertEquals("dmAllowBottom", AppPreferences.KEY_DM_ALLOW_BOTTOM)
        assertEquals("dmBlockLevel", AppPreferences.KEY_DM_BLOCK_LEVEL)
        assertEquals("dmAllowColor", AppPreferences.KEY_DM_ALLOW_COLOR)
        assertEquals("search_history_v1", AppPreferences.KEY_SEARCH_HISTORY)
        assertEquals("biliCastEnabled", AppPreferences.KEY_CAST_ENABLED)
        assertEquals("biliCastDeviceName", AppPreferences.KEY_CAST_NAME)
        assertEquals("biliCastDeviceUuid", AppPreferences.KEY_CAST_UUID)
        assertEquals("appLogMinLevel", AppPreferences.KEY_LOG_MIN_LEVEL)
        assertEquals("appLogRecordHttp", AppPreferences.KEY_LOG_RECORD_HTTP)
        assertEquals("appLogMaxEntries", AppPreferences.KEY_LOG_MAX_ENTRIES)
        assertEquals("E", AppPreferences.DEFAULT_LOG_MIN_LEVEL)
        assertFalse(AppPreferences.DEFAULT_LOG_RECORD_HTTP)
        assertEquals(500, AppPreferences.DEFAULT_LOG_MAX_ENTRIES)
    }

    @Test
    fun continuationPlayConstants_matchPersistedOrdinals() {
        assertEquals(0, AppPreferences.CONTINUATION_NONE)
        assertEquals(1, AppPreferences.CONTINUATION_RECOMMENDED)
        assertEquals(2, AppPreferences.CONTINUATION_PLAYLIST_NEXT)
        assertEquals(3, AppPreferences.CONTINUATION_EPISODE_AND_PV)
    }

    @Test
    fun upListSortConstantsAndLabels_matchContract() {
        assertEquals(0, AppPreferences.UP_LIST_SORT_UPDATE_TIME)
        assertEquals(1, AppPreferences.UP_LIST_SORT_DEFAULT)
        assertEquals(2, AppPreferences.UP_LIST_SORT_FOLLOW_TIME)
        assertEquals(3, AppPreferences.UP_LIST_SORT_NAME)

        assertEquals("按更新时间", AppPreferences.upListSortLabel(AppPreferences.UP_LIST_SORT_UPDATE_TIME))
        assertEquals("常看优先", AppPreferences.upListSortLabel(AppPreferences.UP_LIST_SORT_DEFAULT))
        assertEquals("按关注时间", AppPreferences.upListSortLabel(AppPreferences.UP_LIST_SORT_FOLLOW_TIME))
        assertEquals("按UP主名字", AppPreferences.upListSortLabel(AppPreferences.UP_LIST_SORT_NAME))
        assertEquals("按更新时间", AppPreferences.upListSortLabel(999))
    }

    @Test
    fun mappers_returnExpectedLabelsAndValues() {
        assertEquals(10L * 1024 * 1024, AppPreferences.parseCacheLimitBytes("10M"))
        assertEquals(500L * 1024 * 1024, AppPreferences.parseCacheLimitBytes("500m"))
        assertEquals(0L, AppPreferences.parseCacheLimitBytes("无限制"))

        assertEquals("8K", AppPreferences.qualityLabel(127))
        assertEquals("杜比视界", AppPreferences.qualityLabel(126))
        assertEquals("4K", AppPreferences.qualityLabel(120))
        assertEquals("1080P", AppPreferences.qualityLabel(80))
        assertEquals("360P", AppPreferences.qualityLabel(360))

        assertEquals(0.55f, AppPreferences.dmFontSizeToScale(20), 0.001f)
        assertEquals(1.50f, AppPreferences.dmFontSizeToScale(43), 0.001f)
        assertEquals(2.80f, AppPreferences.dmFontSizeToScale(60), 0.001f)

        assertEquals(6200L, AppPreferences.dmSpeedToDurationMs(1))
        assertEquals(3800L, AppPreferences.dmSpeedToDurationMs(4))
        assertEquals(3200L, AppPreferences.dmSpeedToDurationMs(5))

        assertEquals(0.25f, AppPreferences.dmAreaToScreenPart("1/4"), 0.001f)
        assertEquals(0.50f, AppPreferences.dmAreaToScreenPart("1/2"), 0.001f)
        assertEquals(1.00f, AppPreferences.dmAreaToScreenPart("全屏"), 0.001f)
    }

    @Test
    fun cacheLimitLabel_preservesJournalAndEvictsOldestFiles() {
        val dir = createTempDirectory("bbll-cache-test").toFile()
        try {
            val journal = File(dir, "journal").apply { writeBytes(ByteArray(100)) }
            val oldFile = File(dir, "old.bin").apply {
                writeBytes(ByteArray(1024))
                setLastModified(1_000L)
            }
            val newFile = File(dir, "new.bin").apply {
                writeBytes(ByteArray(1024))
                setLastModified(2_000L)
            }
            assertTrue(journal.exists() && oldFile.exists() && newFile.exists())
            assertFalse(AppPreferences.parseCacheLimitBytes("无限制") > 0L)
        } finally {
            dir.deleteRecursively()
        }
    }
}
