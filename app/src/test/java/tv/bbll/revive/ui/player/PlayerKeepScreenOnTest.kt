package tv.bbll.revive.ui.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerKeepScreenOnTest {

    @Test
    fun keepsScreenOnWhilePlaying() {
        assertTrue(
            VideoPlayerFragment.shouldKeepScreenOn(
                isPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY
            )
        )
    }

    @Test
    fun keepsScreenOnWhileBufferingToPlay() {
        assertTrue(
            VideoPlayerFragment.shouldKeepScreenOn(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING
            )
        )
    }

    @Test
    fun releasesScreenOnWhenPaused() {
        assertFalse(
            VideoPlayerFragment.shouldKeepScreenOn(
                isPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY
            )
        )
        assertFalse(
            VideoPlayerFragment.shouldKeepScreenOn(
                isPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_BUFFERING
            )
        )
    }

    @Test
    fun releasesScreenOnWhenEndedOrIdle() {
        assertFalse(
            VideoPlayerFragment.shouldKeepScreenOn(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_ENDED
            )
        )
        assertFalse(
            VideoPlayerFragment.shouldKeepScreenOn(
                isPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_IDLE
            )
        )
    }
}
