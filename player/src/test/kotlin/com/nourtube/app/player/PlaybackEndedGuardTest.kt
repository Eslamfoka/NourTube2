package com.nourtube.app.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackEndedGuardTest {

    @Test
    fun `fires exactly once on transition into STATE_ENDED`() {
        val guard = PlaybackEndedGuard()

        assertTrue(guard.onPlaybackStateChanged(Player.STATE_ENDED))
    }

    @Test
    fun `does not fire again while playbackState stays STATE_ENDED`() {
        val guard = PlaybackEndedGuard()
        guard.onPlaybackStateChanged(Player.STATE_ENDED)

        assertFalse(guard.onPlaybackStateChanged(Player.STATE_ENDED))
        assertFalse(guard.onPlaybackStateChanged(Player.STATE_ENDED))
    }

    @Test
    fun `fires again after leaving and re-entering STATE_ENDED`() {
        val guard = PlaybackEndedGuard()
        guard.onPlaybackStateChanged(Player.STATE_ENDED)

        guard.onPlaybackStateChanged(Player.STATE_READY)

        assertTrue(guard.onPlaybackStateChanged(Player.STATE_ENDED))
    }

    @Test
    fun `non-ended states never fire and reset the guard`() {
        val guard = PlaybackEndedGuard()

        assertFalse(guard.onPlaybackStateChanged(Player.STATE_IDLE))
        assertFalse(guard.onPlaybackStateChanged(Player.STATE_BUFFERING))
        assertFalse(guard.onPlaybackStateChanged(Player.STATE_READY))
    }
}
