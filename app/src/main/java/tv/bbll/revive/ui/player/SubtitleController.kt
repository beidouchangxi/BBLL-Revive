package tv.bbll.revive.ui.player

import android.util.TypedValue
import android.view.View
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import tv.bbll.revive.network.BiliExtApi

/**
 * Loads Bilibili CC / AI JSON subtitles and renders time-synced cues into the player overlay.
 */
class SubtitleController(
    private val subtitleTextView: TextView,
    private val scope: CoroutineScope,
    private val extApi: BiliExtApi
) {
    private var loadJob: Job? = null
    private var cues: List<BiliExtApi.SubtitleCue> = emptyList()
    private var enabled: Boolean = false
    private var loadedCid: Long = 0L

    fun configure(isEnabled: Boolean, fontSizePref: Int) {
        enabled = isEnabled
        // Map original BBLL preference (35..55) to readable TV sp size (~20..32sp)
        val spSize = (fontSizePref.coerceIn(30, 60) * 0.58f)
        subtitleTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize)
        if (!enabled) {
            subtitleTextView.visibility = View.GONE
            subtitleTextView.text = ""
        }
    }

    fun load(aid: Long?, bvid: String?, cid: Long) {
        if (cid <= 0L) return
        if (cid == loadedCid && cues.isNotEmpty()) return
        loadedCid = cid
        cues = emptyList()
        subtitleTextView.visibility = View.GONE
        loadJob?.cancel()
        loadJob = scope.launch {
            val fetched = extApi.fetchVideoSubtitles(aid, bvid, cid)
            if (loadedCid == cid) {
                cues = fetched
            }
        }
    }

    fun onPositionTick(positionMs: Long) {
        if (!enabled || cues.isEmpty()) {
            if (subtitleTextView.visibility != View.GONE) {
                subtitleTextView.visibility = View.GONE
            }
            return
        }
        val active = findCueAt(cues, positionMs)
        if (active != null) {
            if (subtitleTextView.text != active.content) {
                subtitleTextView.text = active.content
            }
            if (subtitleTextView.visibility != View.VISIBLE) {
                subtitleTextView.visibility = View.VISIBLE
            }
        } else if (subtitleTextView.visibility != View.GONE) {
            subtitleTextView.visibility = View.GONE
        }
    }

    fun release() {
        loadJob?.cancel()
        loadJob = null
        cues = emptyList()
        loadedCid = 0L
        subtitleTextView.visibility = View.GONE
    }

    companion object {
        fun findCueAt(cues: List<BiliExtApi.SubtitleCue>, positionMs: Long): BiliExtApi.SubtitleCue? {
            var lo = 0
            var hi = cues.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = cues[mid]
                when {
                    positionMs < c.fromMs -> hi = mid - 1
                    positionMs > c.toMs -> lo = mid + 1
                    else -> return c
                }
            }
            return null
        }
    }
}
