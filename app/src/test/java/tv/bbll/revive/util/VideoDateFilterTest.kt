package tv.bbll.revive.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class VideoDateFilterTest {

    private fun cnEpochSec(year: Int, month: Int, day: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        cal.set(year, month - 1, day, 12, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 1000L
    }

    @Test
    fun matchesRangeAndHasPassedRange_respectsStartAndEndBounds() {
        val dec2025 = cnEpochSec(2025, 12, 10)
        val may2025 = cnEpochSec(2025, 5, 29)
        val jan2025 = cnEpochSec(2025, 1, 1)
        val dec2024 = cnEpochSec(2024, 12, 31)

        // Start = 2025 (no month -> Jan 1, 2025), End = null ("现在")
        val start2025 = VideoDateFilter.DateBound(2025, null)
        assertTrue(VideoDateFilter.matchesRange(dec2025, start2025, null))
        assertTrue(VideoDateFilter.matchesRange(jan2025, start2025, null))
        assertFalse(VideoDateFilter.matchesRange(dec2024, start2025, null))
        assertFalse(VideoDateFilter.hasPassedRange(jan2025, start2025))
        assertTrue(VideoDateFilter.hasPassedRange(dec2024, start2025))

        // Start = 2025-05, End = 2025-11
        val startMay = VideoDateFilter.DateBound(2025, 5)
        val endNov = VideoDateFilter.DateBound(2025, 11)
        assertFalse(VideoDateFilter.matchesRange(dec2025, startMay, endNov))
        assertTrue(VideoDateFilter.matchesRange(may2025, startMay, endNov))
        assertFalse(VideoDateFilter.matchesRange(jan2025, startMay, endNov))

        // Inverted bounds normalize automatically
        val (normS, normE) = VideoDateFilter.normalizeBounds(endNov, startMay)
        assertEquals(startMay, normS)
        assertEquals(endNov, normE)
    }

    @Test
    fun labelsAndOptions_formatCorrectly() {
        assertEquals("全部时间 ▼", VideoDateFilter.rangeButtonLabel(null, null))
        assertEquals("2025 - 现在 ▼", VideoDateFilter.rangeButtonLabel(VideoDateFilter.DateBound(2025, null), null))
        assertEquals("2025.5 - 现在 ▼", VideoDateFilter.rangeButtonLabel(VideoDateFilter.DateBound(2025, 5), null))
        assertEquals(
            "2024.3 - 2025.6 ▼",
            VideoDateFilter.rangeButtonLabel(VideoDateFilter.DateBound(2024, 3), VideoDateFilter.DateBound(2025, 6))
        )
        assertEquals("2025年1月1日", VideoDateFilter.formatStartBound(VideoDateFilter.DateBound(2025, null)))
        assertEquals("现在", VideoDateFilter.formatEndBound(null))

        val loaded = listOf(cnEpochSec(2026, 3, 1), cnEpochSec(2025, 5, 29))
        val startYears = VideoDateFilter.buildYearOptions(loaded, hasMore = false, isEndBound = false, currentYear = 2026)
        assertEquals(listOf(null, 2026, 2025), startYears.map { it.year })
        assertTrue(startYears[0].label.contains("不限"))

        val endYears = VideoDateFilter.buildYearOptions(loaded, hasMore = false, isEndBound = true, currentYear = 2026)
        assertTrue(endYears[0].label.contains("现在"))
    }

    @Test
    fun dayBoundsAndOptions_workForExactDatesAndLeapYears() {
        assertEquals(29, VideoDateFilter.daysInMonth(2024, 2))
        assertEquals(28, VideoDateFilter.daysInMonth(2025, 2))

        val mar01 = cnEpochSec(2023, 3, 1)
        val mar02 = cnEpochSec(2023, 3, 2)
        val mar05 = cnEpochSec(2023, 3, 5)
        val mar06 = cnEpochSec(2023, 3, 6)

        val start = VideoDateFilter.DateBound(2023, 3, 2)
        val end = VideoDateFilter.DateBound(2023, 3, 5)
        assertFalse(VideoDateFilter.matchesRange(mar01, start, end))
        assertTrue(VideoDateFilter.matchesRange(mar02, start, end))
        assertTrue(VideoDateFilter.matchesRange(mar05, start, end))
        assertFalse(VideoDateFilter.matchesRange(mar06, start, end))

        assertEquals("2023年3月2日", VideoDateFilter.formatStartBound(start))
        assertEquals("2023年3月5日", VideoDateFilter.formatEndBound(end))
        assertEquals("2023.3.2 - 2023.3.5 ▼", VideoDateFilter.rangeButtonLabel(start, end))
        assertEquals("2023.3.2 ▼", VideoDateFilter.rangeButtonLabel(start, start))

        val dayOpts = VideoDateFilter.buildDayOptions(
            year = 2023,
            month = 3,
            loadedTimestamps = listOf(mar02, mar05),
            hasMore = false,
            isEndBound = false,
            nowYmd = VideoDateFilter.YearMonthDay(2026, 12, 27)
        )
        assertEquals(listOf(null, 2, 5), dayOpts.map { it.day })
        assertTrue(dayOpts[0].label.contains("3月1日"))
        assertTrue(dayOpts[1].label.contains("2日"))

        val allDaysWithMore = VideoDateFilter.buildDayOptions(
            year = 2026,
            month = 12,
            loadedTimestamps = emptyList(),
            hasMore = true,
            isEndBound = true,
            nowYmd = VideoDateFilter.YearMonthDay(2026, 12, 27)
        )
        // null + 1..27 = 28 entries
        assertEquals(28, allDaysWithMore.size)
        assertEquals(27, allDaysWithMore.last().day)
    }
}
