package tv.bbll.revive.util

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure-JVM helpers for filtering UP主 videos by a Start / End date range (Asia/Shanghai timezone).
 *
 * - Start bound: `null` means unbounded (from earliest); `(year, null, null)` means `year-01-01 00:00:00`;
 *   `(year, month, null)` means `year-month-01 00:00:00`; `(year, month, day)` means `year-month-day 00:00:00`.
 * - End bound: `null` means "现在" (unbounded upper end); `(year, null, null)` means `year-12-31 23:59:59`;
 *   `(year, month, null)` means the last second of `(year, month)`; `(year, month, day)` means `year-month-day 23:59:59`.
 */
object VideoDateFilter {

    private val cnTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    data class YearMonth(val year: Int, val month: Int) // month: 1..12

    data class YearMonthDay(val year: Int, val month: Int, val day: Int) // month: 1..12, day: 1..31

    data class DateBound(
        val year: Int,
        val month: Int? = null, // null -> Jan 1 (for start) or Dec 31 (for end)
        val day: Int? = null    // null -> 1st (for start) or last day of month (for end); ignored if month == null
    )

    data class YearOption(
        val year: Int?, // null means unbounded ("不限" / "现在")
        val loadedCount: Int,
        val label: String
    )

    data class MonthOption(
        val month: Int?, // null means whole year / Jan 1 or Dec 31
        val loadedCount: Int,
        val label: String
    )

    data class DayOption(
        val day: Int?, // null means whole month / 1st or last day of month
        val loadedCount: Int,
        val label: String
    )

    fun daysInMonth(year: Int, month: Int): Int {
        val m = month.coerceIn(1, 12)
        val cal = Calendar.getInstance(cnTimeZone)
        cal.clear()
        cal.set(year, m - 1, 1, 0, 0, 0)
        return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    fun extractYearMonth(pubSec: Long): YearMonth? {
        val ymd = extractYearMonthDay(pubSec) ?: return null
        return YearMonth(ymd.year, ymd.month)
    }

    fun extractYearMonthDay(pubSec: Long): YearMonthDay? {
        if (pubSec <= 0L) return null
        val cal = Calendar.getInstance(cnTimeZone)
        cal.timeInMillis = pubSec * 1000L
        return YearMonthDay(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun currentYearMonth(nowMs: Long = System.currentTimeMillis()): YearMonth {
        val ymd = currentYearMonthDay(nowMs)
        return YearMonth(ymd.year, ymd.month)
    }

    fun currentYearMonthDay(nowMs: Long = System.currentTimeMillis()): YearMonthDay {
        val cal = Calendar.getInstance(cnTimeZone)
        cal.timeInMillis = nowMs
        return YearMonthDay(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    /** Inclusive lower bound in Unix seconds (Asia/Shanghai), or null if unbounded. */
    fun startSecOf(bound: DateBound?): Long? {
        if (bound == null) return null
        val m = (bound.month ?: 1).coerceIn(1, 12)
        val maxD = daysInMonth(bound.year, m)
        val d = if (bound.month != null && bound.day != null) bound.day.coerceIn(1, maxD) else 1
        val cal = Calendar.getInstance(cnTimeZone)
        cal.clear()
        cal.set(bound.year, m - 1, d, 0, 0, 0)
        return cal.timeInMillis / 1000L
    }

    /** Inclusive upper bound in Unix seconds (Asia/Shanghai), or null if "现在". */
    fun endSecOf(bound: DateBound?): Long? {
        if (bound == null) return null
        val m = (bound.month ?: 12).coerceIn(1, 12)
        val maxD = daysInMonth(bound.year, m)
        val d = if (bound.month != null && bound.day != null) bound.day.coerceIn(1, maxD) else maxD
        val cal = Calendar.getInstance(cnTimeZone)
        cal.clear()
        cal.set(bound.year, m - 1, d, 23, 59, 59)
        return cal.timeInMillis / 1000L
    }

    fun normalizeBounds(start: DateBound?, end: DateBound?): Pair<DateBound?, DateBound?> {
        if (start == null || end == null) return start to end
        val sSec = startSecOf(start) ?: return start to end
        val eSec = endSecOf(end) ?: return start to end
        return if (sSec > eSec) end to start else start to end
    }

    fun matchesRange(pubSec: Long, start: DateBound?, end: DateBound?): Boolean {
        if (start == null && end == null) return true
        if (pubSec <= 0L) return false
        val minSec = startSecOf(start)
        if (minSec != null && pubSec < minSec) return false
        val maxSec = endSecOf(end)
        if (maxSec != null && pubSec > maxSec) return false
        return true
    }

    /**
     * Returns true when [oldestLoadedPubSec] is already strictly earlier than [start],
     * meaning newer-to-older pagination has passed all possible matches.
     */
    fun hasPassedRange(oldestLoadedPubSec: Long, start: DateBound?): Boolean {
        if (start == null || oldestLoadedPubSec <= 0L) return false
        val minSec = startSecOf(start) ?: return false
        return oldestLoadedPubSec < minSec
    }

    fun formatStartBound(bound: DateBound?): String = when {
        bound == null -> "不限"
        bound.month == null -> "${bound.year}年1月1日"
        bound.day == null -> "${bound.year}年${bound.month}月1日"
        else -> "${bound.year}年${bound.month}月${bound.day}日"
    }

    fun formatEndBound(bound: DateBound?): String = when {
        bound == null -> "现在"
        bound.month == null -> "${bound.year}年12月31日"
        bound.day == null -> "${bound.year}年${bound.month}月底"
        else -> "${bound.year}年${bound.month}月${bound.day}日"
    }

    private fun compactBound(bound: DateBound): String = when {
        bound.month == null -> "${bound.year}"
        bound.day == null -> "${bound.year}.${bound.month}"
        else -> "${bound.year}.${bound.month}.${bound.day}"
    }

    fun rangeButtonLabel(start: DateBound?, end: DateBound?): String = when {
        start == null && end == null -> "全部时间 ▼"
        start != null && end == null -> "${compactBound(start)} - 现在 ▼"
        start == null && end != null -> "最早 - ${compactBound(end)} ▼"
        start == end -> "${compactBound(start!!)} ▼"
        else -> "${compactBound(start!!)} - ${compactBound(end!!)} ▼"
    }

    fun emptyMessage(start: DateBound?, end: DateBound?): String = when {
        start == null && end == null -> "暂无投稿视频"
        else -> "${rangeButtonLabel(start, end).removeSuffix(" ▼")} 暂无投稿视频"
    }

    fun buildYearOptions(
        loadedTimestamps: List<Long>,
        hasMore: Boolean,
        isEndBound: Boolean,
        currentYear: Int = currentYearMonth().year
    ): List<YearOption> {
        val countsByYear = LinkedHashMap<Int, Int>()
        var minYear = currentYear
        var maxYear = currentYear
        var anyValid = false
        for (ts in loadedTimestamps) {
            val ym = extractYearMonth(ts) ?: continue
            countsByYear[ym.year] = (countsByYear[ym.year] ?: 0) + 1
            if (!anyValid) {
                minYear = ym.year
                maxYear = ym.year
                anyValid = true
            } else {
                if (ym.year < minYear) minYear = ym.year
                if (ym.year > maxYear) maxYear = ym.year
            }
        }
        val floorYear = if (hasMore) {
            minOf(minYear, currentYear - 10).coerceAtLeast(2009)
        } else {
            minYear
        }
        val topYear = maxOf(maxYear, currentYear)

        val defaultLabel = if (isEndBound) "现在（不限结束时间）" else "不限（从最早开始）"
        val options = mutableListOf(YearOption(year = null, loadedCount = loadedTimestamps.size, label = defaultLabel))
        for (y in topYear downTo floorYear) {
            val cnt = countsByYear[y] ?: 0
            if (!hasMore && cnt == 0) continue
            val label = if (cnt > 0) "${y}年  (已加载 $cnt)" else "${y}年"
            options.add(YearOption(year = y, loadedCount = cnt, label = label))
        }
        return options
    }

    fun buildMonthOptions(
        year: Int,
        loadedTimestamps: List<Long>,
        hasMore: Boolean,
        isEndBound: Boolean,
        nowYm: YearMonth = currentYearMonth()
    ): List<MonthOption> {
        val countsByMonth = HashMap<Int, Int>()
        for (ts in loadedTimestamps) {
            val ym = extractYearMonth(ts) ?: continue
            if (ym.year == year) {
                countsByMonth[ym.month] = (countsByMonth[ym.month] ?: 0) + 1
            }
        }
        val maxMonth = if (year >= nowYm.year) nowYm.month.coerceIn(1, 12) else 12
        val defaultLabel = if (isEndBound) {
            "不选月份（截至 ${year}年12月31日）"
        } else {
            "不选月份（按 ${year}年1月1日 算）"
        }
        val options = mutableListOf(MonthOption(month = null, loadedCount = 0, label = defaultLabel))
        for (m in 1..maxMonth) {
            val cnt = countsByMonth[m] ?: 0
            if (!hasMore && cnt == 0) continue
            val label = if (cnt > 0) "${m}月  (已加载 $cnt)" else "${m}月"
            options.add(MonthOption(month = m, loadedCount = cnt, label = label))
        }
        return options
    }

    fun buildDayOptions(
        year: Int,
        month: Int,
        loadedTimestamps: List<Long>,
        hasMore: Boolean,
        isEndBound: Boolean,
        nowYmd: YearMonthDay = currentYearMonthDay()
    ): List<DayOption> {
        val safeMonth = month.coerceIn(1, 12)
        val totalDays = daysInMonth(year, safeMonth)
        val countsByDay = HashMap<Int, Int>()
        for (ts in loadedTimestamps) {
            val ymd = extractYearMonthDay(ts) ?: continue
            if (ymd.year == year && ymd.month == safeMonth) {
                countsByDay[ymd.day] = (countsByDay[ymd.day] ?: 0) + 1
            }
        }
        val maxDay = when {
            year > nowYmd.year -> nowYmd.day.coerceIn(1, totalDays)
            year == nowYmd.year && safeMonth >= nowYmd.month -> nowYmd.day.coerceIn(1, totalDays)
            else -> totalDays
        }
        val defaultLabel = if (isEndBound) {
            "不选日期（截至 ${safeMonth}月${totalDays}日）"
        } else {
            "不选日期（按 ${safeMonth}月1日 算）"
        }
        val options = mutableListOf(DayOption(day = null, loadedCount = 0, label = defaultLabel))
        for (d in 1..maxDay) {
            val cnt = countsByDay[d] ?: 0
            if (!hasMore && cnt == 0) continue
            val label = if (cnt > 0) "${d}日  (已加载 $cnt)" else "${d}日"
            options.add(DayOption(day = d, loadedCount = cnt, label = label))
        }
        return options
    }
}
