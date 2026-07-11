package com.nourtube.app.player

import androidx.media3.common.Player
import com.nourtube.app.core.model.SubtitleTrack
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

    /**
     * Sets and starts playback of [streamUrl] with the given [title] as media metadata.
     * [subtitles], when non-empty, are attached to the media item as selectable text tracks (off
     * by default) -- see [selectSubtitle] to turn one on.
     */
    fun playStream(streamUrl: String, title: String, subtitles: List<SubtitleTrack> = emptyList())

    /**
     * Switches the currently playing media to [streamUrl] (a different quality of the same video)
     * while preserving playback position and play/pause state -- used by the quality selector.
     * [subtitles] are re-attached the same way [playStream] attaches them, since replacing the
     * media item also replaces its subtitle configurations.
     */
    fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack> = emptyList())

    /** Sets the playback speed (e.g. `1f` = normal, `1.5f` = 1.5x). */
    fun setPlaybackSpeed(speed: Float)

    /**
     * Selects the text track for [languageCode] (matching [SubtitleTrack.languageCode]), or turns
     * captions off entirely when [languageCode] is `null`.
     */
    fun selectSubtitle(languageCode: String?)

    /** Pauses playback. */
    fun pause()

    /**
     * Loops the current video ([Player.REPEAT_MODE_ONE]) when [enabled], otherwise turns repeat off
     * ([Player.REPEAT_MODE_OFF]) -- backs the settings sheet's "Repeat" toggle.
     *
     * [Player.REPEAT_MODE_ONE] never transitions the player into [Player.STATE_ENDED], so `enabled
     * = true` inherently (and, per a Round 5 Task 8 review decision, intentionally) blocks T3's
     * queue auto-advance for as long as repeat stays on -- see
     * [PlayerViewModel.setRepeatEnabled]'s doc for the full rationale.
     */
    fun setRepeatMode(enabled: Boolean)

    /**
     * Sets player volume directly (`0f` = muted, `1f` = full) -- backs the settings sheet's "Sound"
     * toggle. Session-only: unlike [setPlaybackSpeed]'s persisted-elsewhere counterpart, nothing
     * remembers this across a fresh [PlayerViewModel]/video.
     */
    fun setVolume(volume: Float)
}
