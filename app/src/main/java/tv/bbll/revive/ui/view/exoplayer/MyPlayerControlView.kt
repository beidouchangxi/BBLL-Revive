package tv.bbll.revive.ui.view.exoplayer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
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
    val textSubTitle: TextView
    val timeBar: DefaultTimeBar
    val highEnergyProgress: HighEnergyProgressView
    val buttonPlay: AppCompatImageView
    val buttonPrevious: AppCompatImageView
    val buttonNext: AppCompatImageView
    val buttonComment: AppCompatImageView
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
        textSubTitle = findViewById(R.id.text_sub_title)
        timeBar = findViewById(R.id.exo_progress)
        highEnergyProgress = findViewById(R.id.high_energy_progress)
        buttonPlay = findViewById(R.id.button_play)
        buttonPrevious = findViewById(R.id.button_previous)
        buttonNext = findViewById(R.id.button_next)
        buttonComment = findViewById(R.id.button_comment)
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
        val showPrevNext = tv.bbll.revive.util.PrefUtil.getBoolean(context, "showPrevNextButtons", false)
        val showSeek = tv.bbll.revive.util.PrefUtil.getBoolean(context, "showSeekButtons", false)
        val showDmBtn = tv.bbll.revive.util.PrefUtil.getBoolean(context, "showDmSwitchButton", true)

        buttonPrevious.visibility = if (showPrevNext) View.VISIBLE else View.GONE
        buttonNext.visibility = if (showPrevNext) View.VISIBLE else View.GONE
        buttonRewind.visibility = if (showSeek) View.VISIBLE else View.GONE
        buttonFastForward.visibility = if (showSeek) View.VISIBLE else View.GONE
        buttonDmSwitch.visibility = if (showDmBtn) View.VISIBLE else View.GONE
        buttonSubtitle.visibility = View.GONE
        buttonLiveSettings.visibility = View.GONE

        val allOrdered = listOf(
            buttonPlay, buttonPrevious, buttonNext, buttonComment,
            buttonRewind, buttonFastForward, buttonDmSwitch, buttonSettings,
            buttonChooseEpisode, buttonMore, buttonUpInfo, buttonRelated,
            buttonRepeat, buttonClose
        )
        val visibleButtons = allOrdered.filter { it.visibility == View.VISIBLE }
        visibleButtons.forEachIndexed { idx, btn ->
            btn.nextFocusLeftId = if (idx > 0) visibleButtons[idx - 1].id else btn.id
            btn.nextFocusRightId = if (idx < visibleButtons.lastIndex) visibleButtons[idx + 1].id else btn.id
            btn.nextFocusUpId = R.id.exo_progress
            btn.nextFocusDownId = btn.id
        }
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
                val stepMs = tv.bbll.revive.util.PrefUtil.getInt(context, "seekIntervalSec", 10) * 1000L
                val target = (it.currentPosition - stepMs).coerceAtLeast(0L)
                onSeekRequested?.invoke(target) ?: it.seekTo(target)
            }
            resetAutoHide()
        }
        buttonFastForward.setOnClickListener {
            player?.let {
                val stepMs = tv.bbll.revive.util.PrefUtil.getInt(context, "seekIntervalSec", 10) * 1000L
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

    fun configureForLive(isLive: Boolean) {
        if (!isLive) return
        timeBar.visibility = View.GONE
        highEnergyProgress.visibility = View.GONE
        findViewById<View>(R.id.exo_time)?.visibility = View.GONE
        listOf(
            buttonPrevious, buttonNext, buttonComment, buttonRewind, buttonFastForward,
            buttonSettings, buttonChooseEpisode, buttonMore, buttonSubtitle,
            buttonRelated, buttonRepeat
        ).forEach { it.visibility = View.GONE }

        val liveButtons = listOf(buttonPlay, buttonDmSwitch, buttonUpInfo, buttonLiveSettings, buttonClose)
        liveButtons.forEach { it.visibility = View.VISIBLE }
        liveButtons.forEachIndexed { idx, btn ->
            btn.nextFocusLeftId = if (idx > 0) liveButtons[idx - 1].id else btn.id
            btn.nextFocusRightId = if (idx < liveButtons.lastIndex) liveButtons[idx + 1].id else btn.id
            btn.nextFocusUpId = btn.id
            btn.nextFocusDownId = btn.id
        }
    }

    fun show() {
        visibility = View.VISIBLE
        updateProgress()
        updatePlayPauseButton()
        buttonPlay.requestFocus()
        handler.removeCallbacks(updateProgressRunnable)
        handler.post(updateProgressRunnable)
        resetAutoHide()
        onVisibilityChange?.invoke(true)
    }

    fun hide() {
        visibility = View.GONE
        handler.removeCallbacks(hideRunnable)
        handler.removeCallbacks(updateProgressRunnable)
        onVisibilityChange?.invoke(false)
    }

    fun isControllerVisible(): Boolean = visibility == View.VISIBLE

    fun resetAutoHide(delayMs: Long = 5000L) {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, delayMs)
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
