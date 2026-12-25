package tv.bbll.revive.ui.view.exoplayer

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.SubtitleView
import com.kuaishou.akdanmaku.ui.DanmakuView
import tv.bbll.revive.R

@OptIn(UnstableApi::class)
class MyPlayerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface ControllerVisibilityListener {
        fun onVisibilityChanged(visibility: Int)
    }

    val contentFrame: AspectRatioFrameLayout
    val surfaceView: SurfaceView
    val shutterView: View
    val subtitleView: SubtitleView
    val bufferingView: ProgressBar
    val errorMessageView: TextView
    val danmakuView: DanmakuView
    val controller: MyPlayerControlView
    val settingView: MyPlayerSettingView

    private var nativeAspectRatio: Float = 0f
    private var forcedAspectRatio: Float? = null

    fun setForcedAspectRatio(ratio: Float?) {
        forcedAspectRatio = ratio
        if (ratio != null && ratio > 0f) {
            contentFrame.setAspectRatio(ratio)
        } else {
            val vs = player?.videoSize
            val restored = when {
                nativeAspectRatio > 0f -> nativeAspectRatio
                vs != null && vs.width > 0 && vs.height > 0 ->
                    (vs.width.toFloat() * vs.pixelWidthHeightRatio) / vs.height.toFloat()
                else -> 16f / 9f
            }
            contentFrame.setAspectRatio(restored)
        }
    }

    var player: Player? = null
        set(value) {
            field?.removeListener(playerListener)
            field?.clearVideoSurfaceView(surfaceView)
            field = value
            controller.player = value
            if (value != null) {
                value.setVideoSurfaceView(surfaceView)
                value.addListener(playerListener)
                updateBuffering(value.playbackState)
            }
        }

    private val playerListener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.height > 0 && videoSize.width > 0) {
                val ratio = (videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat()
                nativeAspectRatio = ratio
                if (forcedAspectRatio == null) {
                    contentFrame.setAspectRatio(ratio)
                }
            }
        }

        override fun onRenderedFirstFrame() {
            shutterView.visibility = View.INVISIBLE
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            updateBuffering(playbackState)
            controller.updatePlayPauseButton()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            controller.updatePlayPauseButton()
        }
    }

    init {
        LayoutInflater.from(context).inflate(R.layout.my_exo_styled_player_view, this, true)
        contentFrame = findViewById(R.id.exo_content_frame)
        shutterView = findViewById(R.id.exo_shutter)
        subtitleView = findViewById(R.id.exo_subtitles)
        bufferingView = findViewById(R.id.exo_buffering)
        errorMessageView = findViewById(R.id.exo_error_message)
        danmakuView = findViewById(R.id.dmk_view)
        settingView = findViewById(R.id.setting_view)

        surfaceView = SurfaceView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        contentFrame.addView(surfaceView, 0)

        // Replace exo_controller_placeholder with MyPlayerControlView
        val placeholder = findViewById<View>(R.id.exo_controller_placeholder)
        controller = MyPlayerControlView(context).apply {
            id = R.id.exo_controller
            layoutParams = placeholder.layoutParams
            visibility = View.GONE
        }
        val idx = indexOfChild(placeholder)
        removeView(placeholder)
        addView(controller, idx)

        errorMessageView.visibility = View.GONE
        bufferingView.visibility = View.GONE
    }

    private fun updateBuffering(state: Int) {
        bufferingView.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
    }

    fun showError(message: String) {
        errorMessageView.text = message
        errorMessageView.visibility = View.VISIBLE
        bufferingView.visibility = View.GONE
    }

    fun hideError() {
        errorMessageView.visibility = View.GONE
    }
}
