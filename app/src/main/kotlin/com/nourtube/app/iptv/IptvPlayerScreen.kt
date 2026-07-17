package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** UI-side playback status for the overlays (buffering spinner / error + retry). */
private enum class VlcStatus { Buffering, Playing, Error }

/** How long to wait for a channel to start before showing the error/retry overlay (stall watchdog). */
private const val STALL_TIMEOUT_MS = 15_000L

/**
 * Dedicated libVLC player for an IPTV channel. A [LibVLC] + [MediaPlayer] are created for the lifetime
 * of this composition (released on dispose); the stream URL is supplied by [IptvPlayerViewModel]. This
 * screen is intentionally separate from the Media3 `:player` — it uses VLC's own view + track APIs.
 */
@Composable
fun IptvPlayerScreen(onBack: () -> Unit) {
    val vm: IptvPlayerViewModel = hiltViewModel()
    val streamUrl by vm.streamUrl.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val libVLC = remember {
        LibVLC(context, arrayListOf("--network-caching=1500", "--no-drop-late-frames", "--no-skip-frames"))
    }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }

    var status by remember { mutableStateOf(VlcStatus.Buffering) }
    // True once the stream has actually started playing at least once. Live streams emit repeated
    // Buffering events mid-playback; without this flag every transient rebuffer would slam the
    // full-screen spinner back over already-playing video (the "loading circle on top of the match").
    var hasStarted by remember { mutableStateOf(false) }
    // Bumped by Retry to force the play LaunchedEffect to re-run for the same URL.
    var playToken by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, false)
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    hasStarted = true
                    status = VlcStatus.Playing
                }
                MediaPlayer.Event.Buffering ->
                    // Only cover the screen with the loading spinner during the INITIAL buffer.
                    // Once playback has started, a mid-stream rebuffer must not hide the video.
                    if (!hasStarted && event.buffering < 100f) status = VlcStatus.Buffering
                MediaPlayer.Event.EncounteredError -> status = VlcStatus.Error
                MediaPlayer.Event.EndReached -> status = VlcStatus.Error // a live stream ending = failed
            }
        }
        onDispose {
            mediaPlayer.setEventListener(null)
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            libVLC.release()
        }
    }

    LaunchedEffect(streamUrl, playToken) {
        val url = streamUrl ?: return@LaunchedEffect
        hasStarted = false
        status = VlcStatus.Buffering
        val media = Media(libVLC, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            // Some portals gate playback on a media-player UA, mirroring XtreamApi's API header.
            addOption(":http-user-agent=IPTVSmartersPro")
        }
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
        // Stall watchdog: a dead/offline channel can buffer forever without ever emitting an error,
        // leaving an endless spinner on a black screen. If playback hasn't started within the timeout,
        // surface the error + Retry overlay instead.
        delay(STALL_TIMEOUT_MS)
        if (!hasStarted) status = VlcStatus.Error
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())

        when (status) {
            VlcStatus.Buffering -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            VlcStatus.Error -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Couldn't play \"${vm.title}\". The channel may be offline.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextButton(onClick = { playToken++ }) { Text("Retry") }
            }
            VlcStatus.Playing -> Unit
        }

        IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
    }
}
