package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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

/** UI-side playback status for the overlays (buffering spinner / error + retry / finished). */
private enum class VlcStatus { Buffering, Playing, Error, Finished }

/** How long to wait for a channel to start before showing the error/retry overlay (stall watchdog). */
private const val STALL_TIMEOUT_MS = 15_000L

/** How long the controls overlay stays up after the last tap/interaction. */
private const val CONTROLS_AUTO_HIDE_MS = 4_000L

/** Aspect-ratio/zoom cycle for the video surface. Each mode maps directly to a libVLC call pair. */
private enum class AspectMode(val label: String) {
    Fit("Fit"),
    Ratio16x9("16:9"),
    Ratio4x3("4:3"),
}

private fun AspectMode.next(): AspectMode {
    val values = AspectMode.entries
    return values[(ordinal + 1) % values.size]
}

private fun MediaPlayer.applyAspectMode(mode: AspectMode) {
    when (mode) {
        AspectMode.Fit -> {
            setAspectRatio(null)
            setScale(0f)
        }
        AspectMode.Ratio16x9 -> {
            setAspectRatio("16:9")
            setScale(0f)
        }
        AspectMode.Ratio4x3 -> {
            setAspectRatio("4:3")
            setScale(0f)
        }
    }
}

/**
 * Dedicated libVLC player for an IPTV channel. A [LibVLC] + [MediaPlayer] are created for the lifetime
 * of this composition (released on dispose); the stream URL is supplied by [IptvPlayerViewModel]. This
 * screen is intentionally separate from the Media3 `:player` — it uses VLC's own view + track APIs.
 */
@Composable
fun IptvPlayerScreen(
    onBack: () -> Unit,
    isRecording: Boolean = false,
    onToggleScreenRecord: () -> Unit = {},
) {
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

    // --- Controls overlay state ---
    var isPlaying by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }
    // Bumped on every tap/interaction so the auto-hide LaunchedEffect restarts its countdown.
    var interactionTick by remember { mutableStateOf(0) }
    var aspectMode by remember { mutableStateOf(AspectMode.Fit) }
    var audioTracks by remember { mutableStateOf(emptyList<MediaPlayer.TrackDescription>()) }
    var currentAudioTrackId by remember { mutableStateOf(-1) }
    var audioMenuExpanded by remember { mutableStateOf(false) }
    var spuTracks by remember { mutableStateOf(emptyList<MediaPlayer.TrackDescription>()) }
    var currentSpuTrackId by remember { mutableStateOf(-1) }
    var spuMenuExpanded by remember { mutableStateOf(false) }

    // Tracks aren't populated by libVLC until the stream is parsed, so they're queried lazily here
    // (whenever the overlay is (re)shown) rather than once at composition, and refreshed again right
    // before a menu opens in case they changed since (e.g. after a Retry).
    fun refreshTracks() {
        audioTracks = mediaPlayer.audioTracks?.toList().orEmpty()
        currentAudioTrackId = mediaPlayer.audioTrack
        spuTracks = mediaPlayer.spuTracks?.toList().orEmpty()
        currentSpuTrackId = mediaPlayer.spuTrack
    }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, false)
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    hasStarted = true
                    status = VlcStatus.Playing
                    isPlaying = true
                }
                MediaPlayer.Event.Paused -> isPlaying = false
                MediaPlayer.Event.Buffering ->
                    // Only cover the screen with the loading spinner during the INITIAL buffer.
                    // Once playback has started, a mid-stream rebuffer must not hide the video.
                    if (!hasStarted && event.buffering < 100f) status = VlcStatus.Buffering
                MediaPlayer.Event.EncounteredError -> status = VlcStatus.Error
                MediaPlayer.Event.EndReached ->
                    // A LIVE channel ending unexpectedly is a failure (matches the pre-Phase-2
                    // behavior this screen shipped with). Since Phase 2 generalized this same screen
                    // to also play movies/series/catch-up, EndReached there is normal completion, not
                    // an error -- a finished movie must not show "the channel may be offline".
                    status = if (vm.isLiveChannel) VlcStatus.Error else VlcStatus.Finished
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

    // The controls overlay only makes sense while actually playing: hide it the moment playback
    // isn't (a fresh load, a mid-stream stall, or a hard error), so it never sits on top of the
    // spinner or the error+Retry overlay.
    LaunchedEffect(status) {
        if (status != VlcStatus.Playing) controlsVisible = false
    }

    // Auto-hide: whenever the overlay is showing, hide it again after a few seconds of no
    // interaction. Keyed on interactionTick too, so any tap/menu action restarts the countdown.
    LaunchedEffect(controlsVisible, interactionTick) {
        if (controlsVisible) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    // Refresh the track lists whenever the overlay is (re)shown, since they're only meaningful once
    // playback (and status == Playing, which is a precondition for controlsVisible) has begun.
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) refreshTracks()
    }

    LaunchedEffect(streamUrl, playToken) {
        val url = streamUrl ?: return@LaunchedEffect
        hasStarted = false
        isPlaying = false
        controlsVisible = false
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
        AndroidView(
            factory = { videoLayout },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            // Tapping the video only makes sense while it's actually playing; during
                            // buffering/error the spinner/retry overlay is already the whole screen.
                            if (status == VlcStatus.Playing) {
                                controlsVisible = !controlsVisible
                                interactionTick++
                            }
                        },
                    )
                },
        )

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
            VlcStatus.Finished -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Finished playing \"${vm.title}\".",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextButton(onClick = onBack) { Text("Back") }
            }
            VlcStatus.Playing -> Unit
        }

        if (status == VlcStatus.Playing && controlsVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(72.dp)
                    // A gradient scrim (transparent -> black) reads as controls floating over the
                    // video, the standard OTT player treatment -- a flat semi-transparent bar looks
                    // like a hard-edged overlay by comparison.
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(
                    onClick = {
                        if (isPlaying) mediaPlayer.pause() else mediaPlayer.play()
                        interactionTick++
                    },
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            onToggleScreenRecord()
                            interactionTick++
                        },
                    ) {
                        Icon(
                            Icons.Filled.FiberManualRecord,
                            contentDescription = if (isRecording) "Stop recording" else "Record screen",
                            tint = if (isRecording) Color.Red else Color.White,
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = {
                                aspectMode = aspectMode.next()
                                mediaPlayer.applyAspectMode(aspectMode)
                                interactionTick++
                            },
                        ) {
                            Icon(
                                Icons.Filled.AspectRatio,
                                contentDescription = "Aspect ratio: ${aspectMode.label}",
                                tint = Color.White,
                            )
                        }
                        Text(aspectMode.label, color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }

                    if (audioTracks.size >= 2) {
                        Box {
                            IconButton(
                                onClick = {
                                    refreshTracks()
                                    audioMenuExpanded = true
                                    interactionTick++
                                },
                            ) {
                                Icon(Icons.Filled.Audiotrack, contentDescription = "Audio track", tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = audioMenuExpanded,
                                onDismissRequest = { audioMenuExpanded = false },
                            ) {
                                audioTracks.forEach { track ->
                                    DropdownMenuItem(
                                        text = { Text(track.name) },
                                        leadingIcon = {
                                            if (track.id == currentAudioTrackId) {
                                                Icon(Icons.Filled.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            mediaPlayer.setAudioTrack(track.id)
                                            currentAudioTrackId = track.id
                                            audioMenuExpanded = false
                                            interactionTick++
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (spuTracks.isNotEmpty()) {
                        Box {
                            IconButton(
                                onClick = {
                                    refreshTracks()
                                    spuMenuExpanded = true
                                    interactionTick++
                                },
                            ) {
                                Icon(Icons.Filled.Subtitles, contentDescription = "Subtitles", tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = spuMenuExpanded,
                                onDismissRequest = { spuMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Off") },
                                    leadingIcon = {
                                        if (currentSpuTrackId == -1) {
                                            Icon(Icons.Filled.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        mediaPlayer.setSpuTrack(-1)
                                        currentSpuTrackId = -1
                                        spuMenuExpanded = false
                                        interactionTick++
                                    },
                                )
                                spuTracks.forEach { track ->
                                    DropdownMenuItem(
                                        text = { Text(track.name) },
                                        leadingIcon = {
                                            if (track.id == currentSpuTrackId) {
                                                Icon(Icons.Filled.Check, contentDescription = null)
                                            }
                                        },
                                        onClick = {
                                            mediaPlayer.setSpuTrack(track.id)
                                            currentSpuTrackId = track.id
                                            spuMenuExpanded = false
                                            interactionTick++
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
    }
}
