package com.nourtube.app.player

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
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

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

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
                // connection instead.
                override fun onDisconnected(controller: MediaController) {
                    this@MediaControllerPlayerConnection.controller = null
                    _isPlaying.value = false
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
    }

    override fun playStream(streamUrl: String, title: String) {
        val activeController = controller ?: return
        val mediaItem = MediaItem.Builder()
            .setUri(streamUrl)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
        activeController.setMediaItem(mediaItem)
        activeController.prepare()
        activeController.play()
    }

    override fun pause() {
        controller?.pause()
    }
}
