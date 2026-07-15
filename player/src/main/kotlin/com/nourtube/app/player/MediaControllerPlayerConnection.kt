package com.nourtube.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nourtube.app.core.model.SubtitleTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real [PlayerConnection] backed by a [MediaController] connected to [PlaybackService]'s session.
 */
@Singleton
class MediaControllerPlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
) : PlayerConnection {

    private var controller: MediaController? = null

    /**
     * The title of the media item currently playing, cached here so [switchVariant] (which has no
     * title of its own -- it's only ever given a new stream URL for the *same* video) can carry it
     * over onto the rebuilt [MediaItem] instead of losing the title on a quality switch.
     */
    private var currentTitle: String = ""

    /**
     * The channel/uploader name of the media item currently playing, cached here for the same
     * reason [currentTitle] is: [switchVariant] rebuilds the [MediaItem] from scratch and would
     * otherwise drop the artist metadata (the notification's subtitle line) on a quality switch.
     */
    private var currentChannelName: String = ""

    /**
     * The video ID of the media item currently playing, cached here for the same reason
     * [currentTitle] is: [switchVariant] rebuilds the [MediaItem] from scratch (a fresh
     * [MediaItem.Builder]) and would otherwise drop the media ID [playStream] stamped on it,
     * breaking [currentMediaId] the moment a quality switch happens.
     */
    private var currentVideoId: String? = null

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    override val player: Player?
        get() = controller

    override suspend fun connect() {
        if (controller != null) return
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val newController = MediaController.Builder(context, sessionToken)
            .setListener(object : MediaController.Listener {
                // Without this, a disconnected session (PlaybackService stopped/killed, or the
                // session otherwise torn down) would leave `controller` pointing at a dead
                // MediaController forever: connect()'s early-return above only rebuilds when
                // `controller == null`, so a subsequent connect() call would be a permanent no-op.
                // Clearing the cache here lets the next connect() actually establish a fresh
                // connection instead. Also flips isConnected false so any long-lived consumer
                // holding the old Player directly (see isConnected's doc -- PopupPlayerService)
                // finds out the session died instead of freezing on it silently.
                override fun onDisconnected(controller: MediaController) {
                    this@MediaControllerPlayerConnection.controller = null
                    _isPlaying.value = false
                    _isConnected.value = false
                }
            })
            .buildAsync()
            .await()
        newController.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
            }
        })
        controller = newController
        _isConnected.value = true
    }

    override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>) {
        val activeController = controller ?: return
        currentTitle = title
        currentChannelName = channelName
        currentVideoId = videoId
        activeController.setMediaItem(buildMediaItem(streamUrl, videoId, title, channelName, subtitles))
        activeController.prepare()
        activeController.play()
    }

    /**
     * Replaces the current media item's URI with [streamUrl] (a different quality of the same
     * video) via [Player.setMediaItem]'s `startPositionMs` overload, so playback resumes at
     * [Player.getCurrentPosition] rather than restarting from zero. Media3 always requires a fresh
     * [Player.prepare] after [Player.setMediaItem] (it resets to `STATE_IDLE`); [Player.isPlaying]
     * is captured beforehand and explicitly restored afterward (rather than relying on
     * `playWhenReady` implicitly carrying over) so the switch can't silently start playback that
     * was paused, or leave playback paused that should have kept playing.
     *
     * This flows through [controller] (the [MediaController] connected to [PlaybackService]'s
     * session) exactly like every other playback command here -- the actual [Player]/[MediaItem]
     * live in the service, not in this UI-side connection.
     */
    override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) {
        val activeController = controller ?: return
        val positionMs = activeController.currentPosition
        val wasPlaying = activeController.isPlaying
        activeController.setMediaItem(
            buildMediaItem(streamUrl, currentVideoId.orEmpty(), currentTitle, currentChannelName, subtitles),
            positionMs,
        )
        activeController.prepare()
        if (wasPlaying) activeController.play() else activeController.pause()
    }

    override fun setPlaybackSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
    }

    /**
     * Selects (or clears) the preferred text-track language via [Player.getTrackSelectionParameters]/
     * [Player.setTrackSelectionParameters] rather than rebuilding the media item -- the
     * Media3-recommended way to change which already-attached subtitle track is active, and (unlike
     * [switchVariant]) doesn't need to touch playback position/state at all.
     */
    override fun selectSubtitle(languageCode: String?) {
        val activeController = controller ?: return
        val current = activeController.trackSelectionParameters
        activeController.trackSelectionParameters = if (languageCode == null) {
            current.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        } else {
            current.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage(languageCode)
                .build()
        }
    }

    override fun pause() {
        controller?.pause()
    }

    override fun play() {
        controller?.play()
    }

    override fun setRepeatMode(enabled: Boolean) {
        controller?.repeatMode = if (enabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    override fun setVolume(volume: Float) {
        controller?.volume = volume
    }

    override fun setVideoTrackDisabled(disabled: Boolean) {
        val activeController = controller ?: return
        val current = activeController.trackSelectionParameters
        activeController.trackSelectionParameters =
            current.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled).build()
    }

    override fun currentMediaId(): String? = controller?.currentMediaItem?.mediaId

    override fun isIdleOrEnded(): Boolean {
        val state = controller?.playbackState ?: return true
        return state == Player.STATE_IDLE || state == Player.STATE_ENDED
    }

    override fun getVolume(): Float = controller?.volume ?: 1f

    override fun isVideoTrackDisabled(): Boolean {
        val activeController = controller ?: return false
        return activeController.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
    }

    override fun getPlaybackSpeed(): Float = controller?.playbackParameters?.speed ?: 1f

    private fun buildMediaItem(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(videoId)
            .setUri(streamUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(channelName)
                    .build(),
            )
        if (subtitles.isNotEmpty()) {
            builder.setSubtitleConfigurations(subtitles.map(::toSubtitleConfiguration))
        }
        return builder.build()
    }

    private fun toSubtitleConfiguration(track: SubtitleTrack): MediaItem.SubtitleConfiguration =
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
            .setMimeType(toMedia3SubtitleMimeType(track.mimeType))
            .setLanguage(track.languageCode)
            .setLabel(track.languageName)
            .build()
}
