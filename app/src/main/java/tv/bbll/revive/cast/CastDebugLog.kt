package tv.bbll.revive.cast

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

object CastDebugLog {
    private const val TAG = "BiliCast"
    private const val MAX_ENTRIES = 250

    data class Entry(
        val timeMs: Long,
        val category: String,
        val message: String
    ) {
        fun formatted(): String {
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timeMs))
            return "[$ts][$category] $message"
        }
    }

    private val entries = ArrayDeque<Entry>(MAX_ENTRIES)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile var isRunning: Boolean = false
    @Volatile var deviceName: String = ""
    @Volatile var deviceUuid: String = ""
    @Volatile var listenIp: String = ""
    @Volatile var listenPort: Int = 0
    @Volatile var lastClientIp: String = ""
    @Volatile var activeSessionId: String = ""
    @Volatile var lastCommand: String = ""
    @Volatile var lastError: String = ""

    val ssdpSearchCount = AtomicInteger(0)
    val httpRequestCount = AtomicInteger(0)
    val nvaSessionCount = AtomicInteger(0)
    val nvaFrameCount = AtomicInteger(0)

    fun log(category: String, message: String) {
        Log.d(TAG, "[$category] $message")
        synchronized(entries) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(Entry(System.currentTimeMillis(), category, message))
        }
        if (category == "ERR") {
            lastError = message
        }
        notifyListeners()
    }

    fun snapshot(): List<Entry> = synchronized(entries) { entries.toList() }

    fun clear() {
        synchronized(entries) { entries.clear() }
        lastError = ""
        notifyListeners()
    }

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyListeners() {
        listeners.forEach { runCatching { it.invoke() } }
    }

    fun statusSummary(): String {
        val state = if (isRunning) "运行中" else "已停止"
        val endpoint = if (listenIp.isNotEmpty() && listenPort > 0) "http://$listenIp:$listenPort" else "未绑定"
        val debugUrl = if (listenIp.isNotEmpty() && listenPort > 0) "http://$listenIp:$listenPort/debug" else "-"
        return buildString {
            appendLine("状态: $state  |  设备名: $deviceName")
            appendLine("地址: $endpoint  |  UUID: ${deviceUuid.take(18)}...")
            appendLine("网页调试: $debugUrl")
            appendLine("统计: SSDP=${ssdpSearchCount.get()}  HTTP=${httpRequestCount.get()}  NVA会话=${nvaSessionCount.get()}  帧=${nvaFrameCount.get()}")
            if (lastClientIp.isNotEmpty() || lastCommand.isNotEmpty()) {
                appendLine("最近客户端: ${lastClientIp.ifEmpty { "-" }}  |  最近指令: ${lastCommand.ifEmpty { "-" }}")
            }
            if (lastError.isNotEmpty()) {
                append("最近错误: $lastError")
            }
        }.trimEnd()
    }

    fun toHex(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset, maxBytes: Int = 96): String {
        val count = length.coerceAtMost(maxBytes).coerceAtLeast(0)
        val sb = StringBuilder(count * 3 + 16)
        for (i in 0 until count) {
            if (i > 0) sb.append(' ')
            sb.append(String.format(Locale.US, "%02X", bytes[offset + i].toInt() and 0xFF))
        }
        if (length > maxBytes) {
            sb.append(" ...(${length}B)")
        }
        return sb.toString()
    }
}
