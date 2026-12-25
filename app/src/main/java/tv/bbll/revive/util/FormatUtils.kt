package tv.bbll.revive.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Shared human-readable formatting helpers for counts, durations, timestamps, and file sizes.
 */
object FormatUtils {

    fun formatCount(n: Long): String = when {
        n >= 100_000_000L -> String.format(Locale.US, "%.1f亿", n / 100_000_000.0)
        n >= 10_000L -> String.format(Locale.US, "%.1f万", n / 10_000.0)
        else -> n.toString()
    }

    fun formatDuration(sec: Long): String {
        if (sec <= 0L) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatRelativeTime(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        val nowSec = System.currentTimeMillis() / 1000L
        val diff = nowSec - epochSec
        if (diff < 60L) return "刚刚"
        if (diff < 3600L) return "${diff / 60L}分钟前"
        if (diff < 86400L) return "${diff / 3600L}小时前"
        val nowCal = Calendar.getInstance()
        val itemCal = Calendar.getInstance().apply { timeInMillis = epochSec * 1000L }
        val pattern = if (nowCal.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR)) "MM-dd" else "yyyy-MM-dd"
        return SimpleDateFormat(pattern, Locale.CHINA).format(Date(epochSec * 1000L))
    }

    fun formatCommentTime(ctimeSec: Long): String {
        val diff = (System.currentTimeMillis() / 1000L - ctimeSec).coerceAtLeast(0L)
        return when {
            diff < 60 -> "刚刚发布"
            diff < 3600 -> "${diff / 60}分钟前发布"
            diff < 86400 -> "${diff / 3600}小时前发布"
            diff < 86400 * 30 -> "${diff / 86400}天前发布"
            diff < 86400 * 365 -> "${diff / (86400 * 30)}个月前发布"
            else -> "${diff / (86400 * 365)}年前发布"
        }
    }

    fun formatByteSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.2fM", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> String.format(Locale.US, "%.1fK", bytes / 1024.0)
        else -> "${bytes}B"
    }
}
