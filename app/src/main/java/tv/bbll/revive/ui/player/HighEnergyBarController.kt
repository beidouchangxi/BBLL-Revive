package tv.bbll.revive.ui.player

import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.bbll.revive.fix.HighEnergyProgressData
import tv.bbll.revive.fix.HighEnergyProgressView
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

/**
 * Native controller for Bilibili's high-energy progress bar curve (PBP data).
 * Replaces the legacy reflection-based HighEnergyProgressBridge.
 */
class HighEnergyBarController(
    private val curveView: HighEnergyProgressView,
    private val scope: CoroutineScope,
    private val userAgentProvider: () -> String
) {
    private var loadJob: Job? = null
    private var currentCid: Long = 0L
    private var currentData: FloatArray? = null
    private var enabled: Boolean = true
    private var controllerVisible: Boolean = false

    fun load(cid: Long, isEnabled: Boolean) {
        enabled = isEnabled
        if (!isEnabled || cid <= 0L) {
            clear()
            return
        }
        if (cid == currentCid && currentData != null) {
            syncVisibility()
            return
        }
        currentCid = cid
        currentData = null
        curveView.clearData()
        curveView.visibility = View.GONE

        val cached = getCached(cid)
        if (cached != null) {
            applyData(cid, cached)
            return
        }

        loadJob?.cancel()
        loadJob = scope.launch {
            val data = withContext(Dispatchers.IO) { fetchPbpData(cid, userAgentProvider()) }
            putCached(cid, data)
            applyData(cid, data)
        }
    }

    fun setControllerVisible(visible: Boolean) {
        controllerVisible = visible
        syncVisibility()
    }

    fun clear() {
        loadJob?.cancel()
        loadJob = null
        currentCid = 0L
        currentData = null
        curveView.clearData()
        curveView.visibility = View.GONE
    }

    fun release() {
        clear()
    }

    private fun applyData(cid: Long, values: FloatArray) {
        if (cid != currentCid || !enabled || values.size < 2) {
            currentData = null
            curveView.clearData()
            curveView.visibility = View.GONE
            return
        }
        currentData = values
        curveView.setData(values)
        syncVisibility()
    }

    private fun syncVisibility() {
        val show = enabled && controllerVisible && (currentData?.size ?: 0) >= 2
        val targetVis = if (show) View.VISIBLE else View.GONE
        if (curveView.visibility != targetVis) {
            curveView.visibility = targetVis
        }
    }

    private fun fetchPbpData(cid: Long, userAgent: String): FloatArray {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$ENDPOINT$cid").openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Referer", "https://www.bilibili.com")
            }
            if (conn.responseCode in 200..299) {
                val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        sb.append(line)
                        if (sb.length > MAX_RESPONSE_BYTES) {
                            return FloatArray(0)
                        }
                    }
                    sb.toString()
                }
                HighEnergyProgressData.parseAndNormalize(body)
            } else {
                FloatArray(0)
            }
        } catch (_: Exception) {
            FloatArray(0)
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val ENDPOINT = "https://bvc.bilivideo.com/pbp/data?cid="
        private const val CONNECT_TIMEOUT_MS = 3500
        private const val READ_TIMEOUT_MS = 4500
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private const val CACHE_SIZE = 12

        private val cache: MutableMap<Long, FloatArray> = Collections.synchronizedMap(
            object : LinkedHashMap<Long, FloatArray>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, FloatArray>?): Boolean =
                    size > CACHE_SIZE
            }
        )

        private fun getCached(cid: Long): FloatArray? = synchronized(cache) { cache[cid] }

        private fun putCached(cid: Long, data: FloatArray) = synchronized(cache) {
            cache[cid] = data
        }
    }
}
