package com.nourtube.app.player

import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow

/**
 * UI-side abstraction over the connection to [PlaybackService]'s [androidx.media3.session.MediaSession].
 *
 * The ViewModel and Composable layer talk only to this interface — never to `ExoPlayer` or
 * `MediaController` directly — so that playback can keep running in [PlaybackService] independent
 * of this connection's lifecycle (e.g. background playback), and so tests can substitute a fake.
 */
interface PlayerConnection {

    /** Whether the underlying player is currently playing. */
    val isPlaying: StateFlow<Boolean>

    /** The connected [Player] instance, or `null` until [connect] has completed. */
    val player: Player?

    /** Connects to [PlaybackService], creating the [Player] if not already connected. */
    suspend fun connect()

    /** Sets and starts playback of [streamUrl] with the given [title] as media metadata. */
    fun playStream(streamUrl: String, title: String)

    /** Pauses playback. */
    fun pause()
}
