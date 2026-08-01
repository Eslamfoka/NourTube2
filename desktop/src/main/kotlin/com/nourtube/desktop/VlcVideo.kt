package com.nourtube.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    internal var currentMrl: String? = null

    var recording by mutableStateOf(false)
        private set

    /** Save a PNG snapshot of the current frame to [file]. Returns false if nothing is playing. */
    fun snapshot(file: File): Boolean =
        runCatching { component?.mediaPlayer()?.snapshots()?.save(file, 0, 0) == true }.getOrDefault(false)

    /**
     * Start recording the current stream to [file] while it keeps playing. libVLC 3.x has no live
     * record toggle, so this re-opens the stream with a `sout` that duplicates it to the screen and to
     * a `.ts` file — the standard VLC recording trick. Best-effort; returns false if nothing's playing.
     */
    fun startRecording(file: File): Boolean {
        val mrl = currentMrl ?: return false
        val sout = ":sout=#duplicate{dst=display,dst=std{access=file,mux=ts,dst=\"${file.absolutePath}\"}}"
        val ok = runCatching { component?.mediaPlayer()?.media()?.play(mrl, sout, ":sout-keep") == true }.getOrDefault(false)
        if (ok) recording = true
        return ok
    }

    /** Stop recording and return to plain playback of the current stream. */
    fun stopRecording() {
        recording = false
        val mrl = currentMrl ?: return
        runCatching { component?.mediaPlayer()?.media()?.play(mrl) }
    }

    // Playback controls — used by the Movies/Series player bar (seek only makes sense for VOD).
    fun togglePause() = runCatching { component?.mediaPlayer()?.controls()?.pause() }
    fun isPlaying(): Boolean = runCatching { component?.mediaPlayer()?.status()?.isPlaying == true }.getOrDefault(false)
    fun position(): Float = runCatching { component?.mediaPlayer()?.status()?.position() ?: 0f }.getOrDefault(0f)
    fun setPosition(p: Float) { runCatching { component?.mediaPlayer()?.controls()?.setPosition(p.coerceIn(0f, 1f)) } }
    fun timeMs(): Long = runCatching { component?.mediaPlayer()?.status()?.time() ?: 0L }.getOrDefault(0L)
    fun lengthMs(): Long = runCatching { component?.mediaPlayer()?.status()?.length() ?: 0L }.getOrDefault(0L)

    /** Jump [deltaMs] (negative = back). The -10s / +10s buttons. */
    fun skip(deltaMs: Long) { runCatching { component?.mediaPlayer()?.controls()?.skipTime(deltaMs) } }
    fun stop() { runCatching { component?.mediaPlayer()?.controls()?.stop() } }

    /**
     * Repeat-one: when on, the current item restarts instead of ending — the desktop half of the
     * phone's repeat button. libVLC owns the looping, so it survives whatever the UI is doing.
     * Held here as well because vlcj exposes no getter for it.
     */
    var repeatOne: Boolean = false
        private set

    fun toggleRepeatOne() {
        repeatOne = !repeatOne
        runCatching { component?.mediaPlayer()?.controls()?.setRepeat(repeatOne) }
    }

    /** Restart the current item from the beginning — what the phone's prev button does with no queue. */
    fun restart() { runCatching { component?.mediaPlayer()?.controls()?.setPosition(0f) } }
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
        controller?.currentMrl = mrl
        if (mrl.isNotBlank()) component.mediaPlayer().media().play(mrl)
    }
    SwingPanel(factory = { component }, modifier = modifier)
}
