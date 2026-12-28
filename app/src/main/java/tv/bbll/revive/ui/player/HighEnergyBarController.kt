package tv.bbll.revive.ui.player

import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.bbll.revive.fix.HighEnergyProgressData
import tv.bbll.revive.fix.HighEnergyProgressView
import java.util.Collections

/**
 * Native controller for Bilibili's high-energy progress bar curve (PBP data).
 * Replaces the legacy reflection-based HighEnergyProgressBridge.
 */
class HighEnergyBarController(
    private val curveView: HighEnergyProgressView,
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient
) {
    private var loadJob: Job? = null
    private var currentCid: Long = 0L
    private var currentData: FloatArray? = null
    private var enabled: Boolean = true
    private var controllerVisible: Boolean = false

    fun load(cid: Long, aid: Long?, bvid: String?, isEnabled: Boolean) {
        enabled = isEnabled
        if (!isEnabled || cid <= 0L) {
            clear()
            return
        }
        if (cid == currentCid && currentData != null) {
            syncVisibility()
            return
        }
        if (aid == null || aid <= 0L) {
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
            val data = withContext(Dispatchers.IO) { fetchPbpData(cid, aid, bvid) }
            if (data != null) {
                putCached(cid, data)
                applyData(cid, data)
            } else {
                applyData(cid, FloatArray(0))
            }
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

    private fun fetchPbpData(cid: Long, aid: Long, bvid: String?): FloatArray? {
        return try {
            val req = Request.Builder()
                .url(buildRequestUrl(cid, aid, bvid))
                .header("Referer", "https://www.bilibili.com/")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string().orEmpty()
                if (body.length > MAX_RESPONSE_BYTES) return FloatArray(0)
                HighEnergyProgressData.parseAndNormalize(body)
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val ENDPOINT = "https://bvc.bilivideo.com/pbp/data"
        private const val CONNECT_TIMEOUT_MS = 3500
        private const val READ_TIMEOUT_MS = 4500
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private const val CACHE_SIZE = 12

        internal fun buildRequestUrl(cid: Long, aid: Long?, bvid: String?): String {
            val sb = StringBuilder(ENDPOINT)
                .append("?cid=").append(cid)
            if (aid != null && aid > 0L) {
                sb.append("&aid=").append(aid)
            }
            if (!bvid.isNullOrBlank()) {
                sb.append("&bvid=").append(bvid.trim())
            }
            sb.append("&r=loader")
            return sb.toString()
        }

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
