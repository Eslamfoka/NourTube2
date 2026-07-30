package com.nourtube.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent
import java.io.File

/**
 * Handle onto a live [VlcVideo] player, so a screen can act on what's playing — e.g. take a
 * screenshot. Held by the caller with [rememberVlcController] and handed to [VlcVideo].
 */
class VlcController {
    internal var component: EmbeddedMediaPlayerComponent? = null

    /** Save a PNG snapshot of the current frame to [file]. Returns false if nothing is playing. */
    fun snapshot(file: File): Boolean =
        runCatching { component?.mediaPlayer()?.snapshots()?.save(file, 0, 0) == true }.getOrDefault(false)

    // Playback controls — used by the Movies/Series player bar (seek only makes sense for VOD).
    fun togglePause() = runCatching { component?.mediaPlayer()?.controls()?.pause() }
    fun isPlaying(): Boolean = runCatching { component?.mediaPlayer()?.status()?.isPlaying == true }.getOrDefault(false)
    fun position(): Float = runCatching { component?.mediaPlayer()?.status()?.position() ?: 0f }.getOrDefault(0f)
    fun setPosition(p: Float) { runCatching { component?.mediaPlayer()?.controls()?.setPosition(p.coerceIn(0f, 1f)) } }
    fun timeMs(): Long = runCatching { component?.mediaPlayer()?.status()?.time() ?: 0L }.getOrDefault(0L)
    fun lengthMs(): Long = runCatching { component?.mediaPlayer()?.status()?.length() ?: 0L }.getOrDefault(0L)
}

@Composable
fun rememberVlcController(): VlcController = remember { VlcController() }

/**
 * A video surface backed by libVLC (via VLCJ) — the same engine the Android app's IPTV player uses,
 * so it handles the same Xtream/HLS/TS streams. The player is a Swing component bridged into Compose
 * with [SwingPanel]; it's released when the composable leaves. Pass a [controller] to take
 * screenshots of what's playing.
 */
@Composable
fun VlcVideo(mrl: String, modifier: Modifier = Modifier, controller: VlcController? = null) {
    val component = remember { EmbeddedMediaPlayerComponent() }
    DisposableEffect(component) {
        controller?.component = component
        onDispose {
            controller?.component = null
            component.release()
        }
    }
    LaunchedEffect(mrl) {
        if (mrl.isNotBlank()) component.mediaPlayer().media().play(mrl)
    }
    SwingPanel(factory = { component }, modifier = modifier)
}
