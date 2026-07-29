package com.nourtube.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent

/**
 * A video surface backed by libVLC (via VLCJ) — the same engine the Android app's IPTV player uses,
 * so it handles the same Xtream/HLS/TS streams. The native libVLC is discovered from a system VLC
 * install; [main] checks for it and the Live TV screen warns if it's missing.
 *
 * The player is a Swing component bridged into Compose with [SwingPanel]; it's released when the
 * composable leaves so a torn-down screen doesn't leak a running decoder.
 */
@Composable
fun VlcVideo(mrl: String, modifier: Modifier = Modifier) {
    val component = remember { EmbeddedMediaPlayerComponent() }
    DisposableEffect(Unit) {
        onDispose { component.release() }
    }
    LaunchedEffect(mrl) {
        if (mrl.isNotBlank()) component.mediaPlayer().media().play(mrl)
    }
    SwingPanel(factory = { component }, modifier = modifier)
}
