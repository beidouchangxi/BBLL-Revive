package tv.bbll.revive.ui.view.exoplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.appcompat.widget.AppCompatImageView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.TimeBar
import tv.bbll.revive.R
import tv.bbll.revive.fix.HighEnergyProgressView
import java.util.Formatter
import java.util.Locale

@OptIn(UnstableApi::class)
class MyPlayerControlView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface VisibilityListener {
        fun onVisibilityChange(visibility: Int)
    }

    val textTitle: TextView
    val textUpName: TextView
    val textSubTitle: TextView
    val textStreamQuality: TextView
    val viewStatsRow: LinearLayout
    val buttonStatLike: TextView
    val buttonStatCoin: TextView
    val buttonStatFavorite: TextView
    val buttonStatShare: TextView
    val textOrigFilename: TextView
    val scrollVideoStaff: HorizontalScrollView
    val viewVideoStaff: LinearLayout
    val scrollVideoTags: HorizontalScrollView
    val viewVideoTags: LinearLayout
    val textVideoDesc: TextView
    val timeBar: DefaultTimeBar
    val highEnergyProgress: HighEnergyProgressView
    val buttonPlay: AppCompatImageView
    val buttonPrevious: AppCompatImageView
    val buttonNext: AppCompatImageView
    val buttonComment: AppCompatImageView
    val buttonSpeed: View
    val textSpeedBadge: TextView
    val buttonRewind: AppCompatImageView
    val buttonFastForward: AppCompatImageView
    val buttonDmSwitch: AppCompatImageView
    val buttonSettings: AppCompatImageView
    val buttonChooseEpisode: AppCompatImageView
    val buttonMore: AppCompatImageView
    val buttonUpInfo: AppCompatImageView
    val buttonSubtitle: AppCompatImageView
    val buttonRelated: AppCompatImageView
    val buttonRepeat: AppCompatImageView
    val buttonLiveSettings: AppCompatImageView
    val buttonClose: AppCompatImageView
    val loadingProgressBar: ProgressBar
    val positionView: TextView
    val durationView: TextView

    var player: Player? = null
        set(value) {
            field = value
            updateProgress()
            updatePlayPauseButton()
        }

    var onVisibilityChange: ((Boolean) -> Unit)? = null
    var onSeekRequested: ((Long) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val formatBuilder = StringBuilder()
    private val formatter = Formatter(formatBuilder, Locale.getDefault())
    private var scrubbing = false
    private var isLiveMode = false

    private val hideRunnable = Runnable { hide() }
    private val updateProgressRunnable = object : Runnable {
        override fun run() {
            updateProgress()
            if (visibility == View.VISIBLE) {
                handler.postDelayed(this, 500L)
            }
        }
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.my_player_control_view, this, true)
        textTitle = findViewById(R.id.text_title)
        scrollVideoStaff = findViewById(R.id.scroll_video_staff)
        viewVideoStaff = findViewById(R.id.view_video_staff)
        textUpName = findViewById(R.id.text_up_name)
        textSubTitle = findViewById(R.id.text_sub_title)
        textStreamQuality = findViewById(R.id.text_stream_quality)
        viewStatsRow = findViewById(R.id.view_stats_row)
        buttonStatLike = findViewById(R.id.button_stat_like)
        buttonStatCoin = findViewById(R.id.button_stat_coin)
        buttonStatFavorite = findViewById(R.id.button_stat_favorite)
        buttonStatShare = findViewById(R.id.button_stat_share)
        textOrigFilename = findViewById(R.id.text_orig_filename)
        scrollVideoTags = findViewById(R.id.scroll_video_tags)
        viewVideoTags = findViewById(R.id.view_video_tags)
        textVideoDesc = findViewById(R.id.text_video_desc)
        timeBar = findViewById(R.id.exo_progress)
        highEnergyProgress = findViewById(R.id.high_energy_progress)
        buttonPlay = findViewById(R.id.button_play)
        buttonPrevious = findViewById(R.id.button_previous)
        buttonNext = findViewById(R.id.button_next)
        buttonComment = findViewById(R.id.button_comment)
        buttonSpeed = findViewById(R.id.button_speed)
        textSpeedBadge = findViewById(R.id.text_speed_badge)
        buttonRewind = findViewById(R.id.button_rewind)
        buttonFastForward = findViewById(R.id.button_fast_forward)
        buttonDmSwitch = findViewById(R.id.button_dm_switch)
        buttonSettings = findViewById(R.id.exo_settings)
        buttonChooseEpisode = findViewById(R.id.button_choose_episode)
        buttonMore = findViewById(R.id.button_more)
        buttonUpInfo = findViewById(R.id.button_up_info)
        buttonSubtitle = findViewById(R.id.button_subtitle)
        buttonRelated = findViewById(R.id.button_related)
        buttonRepeat = findViewById(R.id.button_repeat)
        buttonLiveSettings = findViewById(R.id.button_live_settings)
        buttonClose = findViewById(R.id.button_close)
        loadingProgressBar = findViewById(R.id.loading_progress_bar)
        positionView = findViewById(R.id.exo_position)
        durationView = findViewById(R.id.exo_duration)

        // Respect user settings for optional control bar buttons and wire deterministic focus chain
        val appPrefs = tv.bbll.revive.data.prefs.AppPreferences(context)
        buttonSubtitle.visibility = View.GONE
        buttonLiveSettings.visibility = View.GONE
        refreshOptionalButtons(appPrefs)
        timeBar.nextFocusDownId = buttonPlay.id
        timeBar.setKeyTimeIncrement(5_000L)

        buttonPlay.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.isPlaying) p.pause() else p.play()
            updatePlayPauseButton()
            resetAutoHide()
        }
        buttonRewind.setOnClickListener {
            player?.let {
                val stepMs = appPrefs.seekIntervalSec * 1000L
                val target = (it.currentPosition - stepMs).coerceAtLeast(0L)
                onSeekRequested?.invoke(target) ?: it.seekTo(target)
            }
            resetAutoHide()
        }
        buttonFastForward.setOnClickListener {
            player?.let {
                val stepMs = appPrefs.seekIntervalSec * 1000L
                val dur = it.duration.coerceAtLeast(0L)
                val target = (it.currentPosition + stepMs).coerceAtMost(dur)
                onSeekRequested?.invoke(target) ?: it.seekTo(target)
            }
            resetAutoHide()
        }

        timeBar.addListener(object : TimeBar.OnScrubListener {
            override fun onScrubStart(timeBar: TimeBar, position: Long) {
                scrubbing = true
                handler.removeCallbacks(hideRunnable)
            }

            override fun onScrubMove(timeBar: TimeBar, position: Long) {
                positionView.text = formatTime(position)
            }

            override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                scrubbing = false
                if (!canceled) {
                    onSeekRequested?.invoke(position) ?: player?.seekTo(position)
                }
                resetAutoHide()
            }
        })
    }

    fun updateStreamQualityBadge(videoLabel: String, audioLabel: String = "") {
        val text = listOf(videoLabel.trim(), audioLabel.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        if (text.isEmpty()) {
            textStreamQuality.visibility = View.GONE
            textStreamQuality.text = ""
        } else {
            textStreamQuality.text = text
            textStreamQuality.visibility = View.VISIBLE
        }
    }

    fun updateTopMetadataFocusChain() {
        val rows = mutableListOf<List<View>>()
        if (textTitle.visibility == View.VISIBLE && textTitle.isFocusable && !textTitle.text.isNullOrBlank()) {
            rows.add(listOf(textTitle))
        }
        if (scrollVideoStaff.visibility == View.VISIBLE) {
            val staffViews = (0 until viewVideoStaff.childCount)
                .map { viewVideoStaff.getChildAt(it) }
                .filter { it.visibility == View.VISIBLE && it.isFocusable }
            if (staffViews.isNotEmpty()) rows.add(staffViews)
        }
        if (textUpName.visibility == View.VISIBLE && textUpName.isFocusable) {
            rows.add(listOf(textUpName))
        }
        if (viewStatsRow.visibility == View.VISIBLE) {
            val stats = listOf(buttonStatLike, buttonStatCoin, buttonStatFavorite, buttonStatShare, textOrigFilename)
                .filter { it.visibility == View.VISIBLE && it.isFocusable }
            if (stats.isNotEmpty()) rows.add(stats)
        }
        if (textVideoDesc.visibility == View.VISIBLE && textVideoDesc.isFocusable) {
            rows.add(listOf(textVideoDesc))
        }
        if (scrollVideoTags.visibility == View.VISIBLE) {
            val tags = (0 until viewVideoTags.childCount).map { viewVideoTags.getChildAt(it) }
            if (tags.isNotEmpty()) rows.add(tags)
        }

        if (rows.isEmpty()) {
            timeBar.nextFocusUpId = timeBar.id
            return
        }

        timeBar.nextFocusUpId = rows.last().first().id
        rows.forEachIndexed { rowIdx, row ->
            val upId = if (rowIdx > 0) rows[rowIdx - 1].first().id else View.NO_ID
            val downId = if (rowIdx < rows.lastIndex) rows[rowIdx + 1].first().id else timeBar.id
            row.forEachIndexed { colIdx, v ->
                v.nextFocusLeftId = if (colIdx > 0) row[colIdx - 1].id else v.id
                v.nextFocusRightId = if (colIdx < row.lastIndex) row[colIdx + 1].id else v.id
                v.nextFocusUpId = if (upId != View.NO_ID) upId else v.id
                v.nextFocusDownId = downId
            }
        }
    }

    fun refreshOptionalButtons(appPrefs: tv.bbll.revive.data.prefs.AppPreferences) {
        if (isLiveMode) return
        val showPrevNext = appPrefs.showPrevNextButtons
        val showSeek = appPrefs.showSeekButtons
        val showDmBtn = appPrefs.showDmSwitchButton

        buttonPrevious.visibility = if (showPrevNext) View.VISIBLE else View.GONE
        buttonNext.visibility = if (showPrevNext) View.VISIBLE else View.GONE
        buttonRewind.visibility = if (showSeek) View.VISIBLE else View.GONE
        buttonFastForward.visibility = if (showSeek) View.VISIBLE else View.GONE
        buttonDmSwitch.visibility = if (showDmBtn) View.VISIBLE else View.GONE

        val allOrdered = listOf(
            buttonPlay, buttonPrevious, buttonNext, buttonComment, buttonUpInfo,
            buttonSpeed, buttonRewind, buttonFastForward, buttonDmSwitch,
            buttonChooseEpisode, buttonMore, buttonSettings, buttonRelated,
            buttonRepeat, buttonClose
        )
        val visibleButtons = allOrdered.filter { it.visibility == View.VISIBLE }
        visibleButtons.forEachIndexed { idx, btn ->
            btn.nextFocusLeftId = if (idx > 0) visibleButtons[idx - 1].id else btn.id
            btn.nextFocusRightId = if (idx < visibleButtons.lastIndex) visibleButtons[idx + 1].id else btn.id
            btn.nextFocusUpId = R.id.exo_progress
            btn.nextFocusDownId = btn.id
        }
    }

    fun configureForLive(isLive: Boolean) {
        isLiveMode = isLive
        if (!isLive) return
        scrollVideoStaff.visibility = View.GONE
        viewVideoStaff.removeAllViews()
        viewStatsRow.visibility = View.GONE
        scrollVideoTags.visibility = View.GONE
        textVideoDesc.visibility = View.GONE
        timeBar.visibility = View.GONE
        highEnergyProgress.visibility = View.GONE
        findViewById<View>(R.id.exo_time)?.visibility = View.GONE
        listOf(
            buttonPrevious, buttonNext, buttonComment, buttonSpeed, buttonRewind, buttonFastForward,
            buttonSettings, buttonChooseEpisode, buttonMore, buttonSubtitle,
            buttonRelated, buttonRepeat
        ).forEach { it.visibility = View.GONE }

        // Order MUST match the left-to-right XML order in view_bottom_controller:
        // buttonPlay -> buttonUpInfo -> buttonDmSwitch -> buttonLiveSettings -> buttonClose
        val liveButtons = listOf(buttonPlay, buttonUpInfo, buttonDmSwitch, buttonLiveSettings, buttonClose)
        liveButtons.forEach { it.visibility = View.VISIBLE }
        liveButtons.forEachIndexed { idx, btn ->
            btn.nextFocusLeftId = if (idx > 0) liveButtons[idx - 1].id else btn.id
            btn.nextFocusRightId = if (idx < liveButtons.lastIndex) liveButtons[idx + 1].id else btn.id
            btn.nextFocusUpId = btn.id
            btn.nextFocusDownId = btn.id
        }
    }

    fun isBottomControlButton(view: View): Boolean =
        (view.parent as? View)?.id == R.id.view_bottom_controller

    private fun firstTopMetadataFocusTarget(): View? {
        if (scrollVideoTags.visibility == View.VISIBLE && viewVideoTags.childCount > 0) {
            return viewVideoTags.getChildAt(0)
        }
        if (textVideoDesc.visibility == View.VISIBLE && textVideoDesc.isFocusable) {
            return textVideoDesc
        }
        if (scrollVideoStaff.visibility == View.VISIBLE && viewVideoStaff.childCount > 0) {
            return viewVideoStaff.getChildAt(0)
        }
        if (textTitle.visibility == View.VISIBLE && textTitle.isFocusable && !textTitle.text.isNullOrBlank()) {
            return textTitle
        }
        return null
    }

    private var lastHideElapsedMs: Long = 0L

    fun show(preferTopMetadata: Boolean = false) {
        visibility = View.VISIBLE
        lastHideElapsedMs = 0L
        updateProgress()
        updatePlayPauseButton()
        val target = if (preferTopMetadata) {
            firstTopMetadataFocusTarget() ?: buttonPlay
        } else {
            buttonPlay
        }
        target.requestFocus()
        handler.removeCallbacks(updateProgressRunnable)
        handler.post(updateProgressRunnable)
        resetAutoHide()
        onVisibilityChange?.invoke(true)
    }

    fun hide() {
        val wasVisible = (visibility == View.VISIBLE)
        visibility = View.GONE
        handler.removeCallbacks(hideRunnable)
        handler.removeCallbacks(updateProgressRunnable)
        if (wasVisible) {
            lastHideElapsedMs = android.os.SystemClock.elapsedRealtime()
        }
        onVisibilityChange?.invoke(false)
    }

    fun isControllerVisible(): Boolean = visibility == View.VISIBLE

    fun wasRecentlyHidden(windowMs: Long = 1000L): Boolean {
        val hiddenAt = lastHideElapsedMs
        if (hiddenAt <= 0L) return false
        val elapsed = android.os.SystemClock.elapsedRealtime() - hiddenAt
        return elapsed in 0L..windowMs
    }

    fun resetAutoHide(delayMs: Long = 5000L) {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, delayMs)
    }

    fun updateSpeedButton(speed: Float) {
        val label = when {
            kotlin.math.abs(speed - 1.0f) < 0.01f -> "1.0x"
            kotlin.math.abs(speed - 2.0f) < 0.01f -> "2.0x"
            kotlin.math.abs(speed - 3.0f) < 0.01f -> "3.0x"
            kotlin.math.abs(speed * 10f - kotlin.math.round(speed * 10f)) < 0.05f ->
                String.format(Locale.US, "%.1fx", speed)
            else -> String.format(Locale.US, "%.2fx", speed)
        }
        textSpeedBadge.text = label
        val color = if (kotlin.math.abs(speed - 1.0f) < 0.01f) {
            android.graphics.Color.WHITE
        } else {
            tv.bbll.revive.util.ThemePalette.accentTextColor(context)
        }
        textSpeedBadge.setTextColor(color)
    }

    fun updatePlayPauseButton() {
        val playing = player?.isPlaying == true
        buttonPlay.setImageResource(if (playing) R.drawable.icon_pause else R.drawable.icon_play)
    }

    fun updateProgress() {
        val p = player ?: return
        val duration = p.duration.coerceAtLeast(0L)
        val position = p.currentPosition.coerceAtLeast(0L)
        val buffered = p.bufferedPosition.coerceAtLeast(0L)
        if (!scrubbing) {
            positionView.text = formatTime(position)
            timeBar.setPosition(position)
        }
        durationView.text = formatTime(duration)
        timeBar.setDuration(duration)
        timeBar.setBufferedPosition(buffered)
        loadingProgressBar.visibility = if (p.playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
    }

    private fun formatTime(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val seconds = totalSeconds % 60
        val minutes = (totalSeconds / 60) % 60
        val hours = totalSeconds / 3600
        formatBuilder.setLength(0)
        return if (hours > 0) {
            formatter.format("%d:%02d:%02d", hours, minutes, seconds).toString()
        } else {
            formatter.format("%02d:%02d", minutes, seconds).toString()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
    }
}
