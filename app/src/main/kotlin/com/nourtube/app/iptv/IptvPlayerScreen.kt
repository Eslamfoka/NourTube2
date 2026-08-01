package com.nourtube.app.iptv

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** UI-side playback status for the overlays (buffering spinner / error + retry / finished). */
private enum class VlcStatus { Buffering, Playing, Error, Finished }

/** How long to wait for a channel to start before showing the error/retry overlay (stall watchdog). */
private const val STALL_TIMEOUT_MS = 15_000L

/** How long the controls overlay stays up after the last tap/interaction. */
private const val CONTROLS_AUTO_HIDE_MS = 4_000L

/** The ±10s skip buttons' step (redesign T11). */
private const val SEEK_STEP_MS = 10_000L

/** Round 26: full-width horizontal seek-swipe maps to this much time (edge-to-edge = ±this/2). */
private const val SWIPE_SEEK_SPAN_MS = 120_000L

/**
 * Round 25: seconds to wait on the "finished" card before auto-playing the next episode of a series.
 * Short enough to feel like continuous binge-watching, long enough to cancel (Back) or skip ahead
 * (Play now). Netflix/YouTube use a similar few-second countdown.
 */
private const val AUTO_NEXT_SECONDS = 5

/** The playback-speed menu's options (redesign T11). */
private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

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
 * Dedicated libVLC player for IPTV content (Nova controls rebuild, redesign T11). A [LibVLC] +
 * [MediaPlayer] live for the composition (released on dispose); the stream URL comes from
 * [IptvPlayerViewModel]. Controls layout follows the Nova reference: top scrim (back / title /
 * record / lock), center ±10s + play/pause (seekable kinds), seek bar, bottom row (Episodes /
 * Aspect Ratio / Speed / Subtitles / Next Episode).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvPlayerScreen(
    onBack: () -> Unit,
    isRecording: Boolean = false,
    onToggleScreenRecord: () -> Unit = {},
    isFullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    /** Round 26: left-half vertical swipe adjusts the hosting Activity's screen brightness (0..1). */
    onSetBrightness: (Float) -> Unit = {},
    /**
     * Round 15: called when the app is backgrounded (Home / screen lock / app-switch) while a
     * video is playing. Returns true if background AUDIO playback was started (the floating window
     * is gone), in which case the in-app player stops so audio doesn't double.
     */
    onBackgroundedWhilePlaying: (positionMs: Long) -> Boolean = { false },
    onPlayInBackground: (url: String, kind: String, id: String, ext: String, title: String, positionMs: Long) -> Unit =
        { _, _, _, _, _, _ -> },
    onOpenEpisode: (episodeId: String, ext: String, title: String, seriesId: String, season: String) -> Unit =
        { _, _, _, _, _ -> },
    /** Round 11: open a sibling live channel (prev/next within the same category). */
    onOpenChannel: (streamId: String, title: String) -> Unit = { _, _ -> },
    /** Play a queue item (auto-advance / next / previous through the IPTV play queue). */
    onPlayQueueItem: (IptvQueueItem) -> Unit = {},
) {
    val vm: IptvPlayerViewModel = hiltViewModel()
    // Keep the screen awake while watching Live TV / movies / series (user complaint: screen slept).
    com.nourtube.app.KeepScreenOn()
    // The user's chosen player design — tints the controls (seek bar, play button).
    val settingsVm: com.nourtube.app.AppSettingsViewModel = hiltViewModel()
    val playerSkin by settingsVm.store.playerSkin.collectAsStateWithLifecycle()
    val skinAccent = com.nourtube.app.accent(playerSkin)
    // If this player was opened directly (not through the queue), end any leftover queue session so
    // its next/repeat/shuffle controls and auto-advance don't apply to a one-off play.
    LaunchedEffect(vm.kind, vm.id) {
        val cur = QueuePlaybackController.current()
        if (QueuePlaybackController.active && (cur == null || cur.kind != vm.kind || cur.id != vm.id)) {
            QueuePlaybackController.stop()
        }
    }
    val streamUrl by vm.streamUrl.collectAsStateWithLifecycle()
    val episodeContext by vm.episodeContext.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Round 12: one shared engine for the whole app (see SharedLibVlc — the Round 8 drop/skip-frames
    // desync fix lives in its args now). Never released here; only the MediaPlayer is.
    val libVLC = remember { SharedLibVlc.get(context) }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }
    // Round 15: libVLC doesn't participate in Android audio focus by itself — this does.
    val audioFocus = remember { VlcAudioFocus(context) }
    // Round 20: Back asks "keep playing in background or close" instead of silently closing.
    var showBackChoice by remember { mutableStateOf(false) }

    var status by remember { mutableStateOf(VlcStatus.Buffering) }
    // True while the user is dragging the seek bar: the 500ms position poll must not overwrite
    // the thumb mid-drag (review finding: scrubbing snapped back every half second).
    var isScrubbing by remember { mutableStateOf(false) }
    // True once the stream has actually started playing at least once. Live streams emit repeated
    // Buffering events mid-playback; without this flag every transient rebuffer would slam the
    // full-screen spinner back over already-playing video (the "loading circle on top of the match").
    var hasStarted by remember { mutableStateOf(false) }
    // Bumped by Retry to force the play LaunchedEffect to re-run for the same URL.
    var playToken by remember { mutableStateOf(0) }
    // Continue Watching: the saved position is applied exactly once, on the first Playing event.
    var resumeApplied by remember { mutableStateOf(false) }

    // --- Controls overlay state ---
    var isPlaying by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }
    // Locked mode (redesign T11): every control hides; tapping shows only the unlock button.
    var isLocked by remember { mutableStateOf(false) }
    var unlockVisible by remember { mutableStateOf(false) }
    // Bumped on every tap/interaction so the auto-hide LaunchedEffect restarts its countdown.
    var interactionTick by remember { mutableStateOf(0) }
    var aspectMode by remember { mutableStateOf(AspectMode.Fit) }
    var playbackRate by remember { mutableStateOf(1f) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    // Round 26: swipe gestures (brightness left / volume right / horizontal seek), matching the
    // YouTube player. brightnessLevel/volumeLevel are 0..1; gestureOverlay is the on-screen feedback
    // chip shown while a swipe is in progress (null = hidden). Volume rides libVLC's own 0..100.
    var brightnessLevel by remember { mutableStateOf(0.6f) }
    var volumeLevel by remember { mutableStateOf(1f) }
    var gestureOverlay by remember { mutableStateOf<String?>(null) }
    // Round 26 (frozen-frame fix): when the app is backgrounded, the in-app libVLC player is STOPPED
    // and audio continues via IptvPlaybackService. Returning to the app must re-play the (frozen)
    // in-app video and hand audio back. These track the handoff so the re-played video can seek to
    // where the background audio actually reached (VOD), instead of leaving a frozen last frame.
    var wasBackgrounded by remember { mutableStateOf(false) }
    var bgHandoffMs by remember { mutableStateOf(0L) }
    var bgHandoffWallClock by remember { mutableStateOf(0L) }
    var pendingResumeSeekMs by remember { mutableStateOf<Long?>(null) }
    var audioTracks by remember { mutableStateOf(emptyList<MediaPlayer.TrackDescription>()) }
    var currentAudioTrackId by remember { mutableStateOf(-1) }
    var audioMenuExpanded by remember { mutableStateOf(false) }
    var spuTracks by remember { mutableStateOf(emptyList<MediaPlayer.TrackDescription>()) }
    var currentSpuTrackId by remember { mutableStateOf(-1) }
    var spuMenuExpanded by remember { mutableStateOf(false) }
    var speedMenuExpanded by remember { mutableStateOf(false) }
    var showEpisodesSheet by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }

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
        // THE screen-record fix (redesign T11): render into a TextureView (last attachViews param),
        // not a SurfaceView. SurfaceView content is composited by SurfaceFlinger outside the app's
        // window and MediaProjection misses it on many devices -- the confirmed on-device symptom
        // was every live channel recording BLACK video with correct audio while the ExoPlayer
        // (YouTube) player recorded fine. TextureView draws in-window, so capture sees it.
        mediaPlayer.attachViews(videoLayout, null, false, true)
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
                MediaPlayer.Event.EndReached -> {
                    // A LIVE channel ending unexpectedly is a failure; a movie/episode/catch-up
                    // window finishing is normal completion (see IptvPlayerViewModel.isLiveChannel).
                    if (vm.isLiveChannel) {
                        status = VlcStatus.Error
                    } else {
                        status = VlcStatus.Finished
                        vm.onPlaybackEnded()
                    }
                }
            }
        }
        onDispose {
            // Persist the leave-off point before tearing the player down (Continue Watching).
            vm.onStopped(mediaPlayer.time, mediaPlayer.length)
            mediaPlayer.setEventListener(null)
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            audioFocus.release()
        }
    }

    // Round 15 audio focus: pause when another app takes the audio output (a Facebook video, a
    // call), auto-resume when it lets go (transient) — and see ON_RESUME below for the permanent
    // case. Acquired once playback actually starts.
    LaunchedEffect(status) {
        if (status == VlcStatus.Playing) {
            audioFocus.acquire(
                onLoss = {
                    if (mediaPlayer.isPlaying) {
                        runCatching { mediaPlayer.pause() }
                        true
                    } else {
                        false
                    }
                },
                onResume = { runCatching { mediaPlayer.play() } },
            )
        }
    }

    // The controls overlay only makes sense while actually playing: hide it the moment playback
    // isn't (a fresh load, a mid-stream stall, or a hard error), so it never sits on top of the
    // spinner or the error+Retry overlay.
    LaunchedEffect(status) {
        if (status != VlcStatus.Playing) controlsVisible = false
    }

    // Auto-hide: whenever the overlay (or the locked-mode unlock button) is showing, hide it again
    // after a few seconds of no interaction. Keyed on interactionTick so any tap restarts the countdown.
    LaunchedEffect(controlsVisible, unlockVisible, interactionTick) {
        if (controlsVisible || unlockVisible) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
            unlockVisible = false
        }
    }

    // Refresh the track lists whenever the overlay is (re)shown, since they're only meaningful once
    // playback (and status == Playing, which is a precondition for controlsVisible) has begun.
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) refreshTracks()
    }

    // Position/duration poll (seekable kinds): feeds the seek bar and the Continue Watching store
    // (the ViewModel throttles actual persistence to every 10s). Paused while the user scrubs.
    LaunchedEffect(status) {
        if (status == VlcStatus.Playing && vm.isSeekable) {
            while (true) {
                if (!isScrubbing) {
                    positionMs = mediaPlayer.time
                    durationMs = mediaPlayer.length
                    vm.onProgress(positionMs, durationMs)
                }
                delay(500)
            }
        }
    }

    // Round 25: auto-advance to the next episode when a series episode finishes (the owner's
    // request: "after episode finish auto go to next episode"). onOpenEpisode replaces this player
    // entry (popUpTo inclusive in NourTubeApp), so binging a season never stacks the back stack.
    // The countdown gives a moment to cancel (Back) or jump ahead (Play now); it's driven off the
    // Finished status and only fires when there IS a next episode (never for movies or a season's
    // last episode). Keyed on episodeContext too, so it still fires if the episode list finishes
    // loading after playback already reached the end.
    var autoNextSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(status, episodeContext) {
        val next = episodeContext?.next
        when {
            // Queue playback takes precedence: on finish, advance to the next queue item (repeat/shuffle).
            status == VlcStatus.Finished && QueuePlaybackController.active -> {
                val nextItem = QueuePlaybackController.next()
                if (nextItem != null) {
                    autoNextSeconds = AUTO_NEXT_SECONDS
                    while (autoNextSeconds > 0) { delay(1_000); autoNextSeconds-- }
                    onPlayQueueItem(nextItem)
                } else {
                    autoNextSeconds = 0
                }
            }
            // Repeat-one (e.g. the Music skin's repeat button) loops the current video.
            status == VlcStatus.Finished && QueuePlaybackController.repeatMode == RepeatMode.ONE -> {
                runCatching { mediaPlayer.time = 0; mediaPlayer.play() }
                autoNextSeconds = 0
            }
            status == VlcStatus.Finished && next != null -> {
                autoNextSeconds = AUTO_NEXT_SECONDS
                while (autoNextSeconds > 0) { delay(1_000); autoNextSeconds-- }
                onOpenEpisode(next.id, next.containerExtension, next.title, vm.seriesId, vm.seasonNumber)
            }
            else -> autoNextSeconds = 0
        }
    }

    // Continue Watching resume (review fix: don't race the DataStore read against a fast stream
    // start — once playback begins, wait up to 2s for a saved position to load, then seek once).
    LaunchedEffect(hasStarted) {
        if (hasStarted && vm.isSeekable && !resumeApplied) {
            val resumeAt = kotlinx.coroutines.withTimeoutOrNull(2_000) {
                vm.resumeFromMs.first { it > 0 }
            } ?: 0L
            if (resumeAt > 0 && !resumeApplied) {
                resumeApplied = true
                mediaPlayer.time = resumeAt
            }
        }
    }

    // Round 26 (frozen-frame fix): after the app returns from background audio and re-plays the
    // stream, seek the fresh playback to where the background audio had reached, so the video
    // catches up instead of restarting. Applied once, on the first Playing of the re-play.
    LaunchedEffect(hasStarted) {
        if (hasStarted) {
            val target = pendingResumeSeekMs
            if (target != null) {
                pendingResumeSeekMs = null
                if (target > 0) runCatching { mediaPlayer.time = target }
            }
        }
    }

    // Round 15: leaving the app (Home / screen lock / app-switch = ON_STOP) while playing hands
    // off to background AUDIO and stops the in-app player so audio doesn't double. Returning to
    // the app (ON_RESUME) resumes playback that was paused by an audio-focus loss (the permanent
    // loss case never gets a GAIN callback, so it must be handled on return).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (status == VlcStatus.Playing) {
                        val pos = if (vm.isSeekable) mediaPlayer.time else 0L
                        if (onBackgroundedWhilePlaying(pos)) {
                            // Handed off to background AUDIO — remember where/when so returning can
                            // re-play the video (which we now stop, freezing its last frame) from
                            // where the background audio has reached.
                            wasBackgrounded = true
                            bgHandoffMs = pos
                            bgHandoffWallClock = System.currentTimeMillis()
                            runCatching { mediaPlayer.stop() }
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    if (wasBackgrounded) {
                        // FROZEN-FRAME FIX: hand playback back to the in-app player. Stop the
                        // background-audio service (so audio doesn't double), then re-play the stopped
                        // in-app stream — which unfreezes the video — seeking VOD to roughly where the
                        // background audio reached (handoff position + time spent away). Live restarts
                        // fresh (no meaningful position).
                        wasBackgrounded = false
                        runCatching {
                            context.startService(
                                Intent(context, IptvPlaybackService::class.java).apply {
                                    action = ACTION_IPTV_PLAYBACK_STOP
                                },
                            )
                        }
                        pendingResumeSeekMs = if (vm.isSeekable) {
                            (bgHandoffMs + (System.currentTimeMillis() - bgHandoffWallClock)).coerceAtLeast(0L)
                        } else {
                            null
                        }
                        resumeApplied = true // don't let Continue-Watching resume fight this seek
                        playToken++ // re-runs the play LaunchedEffect → the video starts again
                    } else {
                        audioFocus.resumeIfPausedByLoss { runCatching { mediaPlayer.play() } }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Round 20: intercept Back while playing to offer "keep playing in background" vs "close".
    // Disabled in fullscreen so the scaffold's fullscreen-exit Back still wins there; if nothing is
    // playing yet there's nothing to background, so it just leaves.
    BackHandler(enabled = !isFullscreen) {
        if (status == VlcStatus.Playing && streamUrl != null) showBackChoice = true else onBack()
    }
    if (showBackChoice) {
        AlertDialog(
            onDismissRequest = { showBackChoice = false },
            title = { Text("Leave the player?") },
            text = { Text("Keep playing in the background as audio, or close it?") },
            confirmButton = {
                TextButton(onClick = {
                    showBackChoice = false
                    streamUrl?.let { onPlayInBackground(it, vm.kind, vm.id, vm.ext, vm.title, if (vm.isSeekable) mediaPlayer.time else 0L) }
                }) { Text("Keep playing") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackChoice = false
                    onBack()
                }) { Text("Close") }
            },
        )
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
        // Re-apply the user's chosen speed after any media rebuild (Retry/URL change) — libVLC
        // resets the rate to 1x per media (review finding: label said 1.5x, playback ran 1x).
        if (playbackRate != 1f) mediaPlayer.rate = playbackRate
        // Stall watchdog: a dead/offline channel can buffer forever without ever emitting an error,
        // leaving an endless spinner on a black screen. If playback hasn't started within the timeout,
        // surface the error + Retry overlay instead.
        delay(STALL_TIMEOUT_MS)
        if (!hasStarted) status = VlcStatus.Error
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { videoLayout },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (status == VlcStatus.Playing) {
                                if (isLocked) {
                                    unlockVisible = !unlockVisible
                                } else {
                                    controlsVisible = !controlsVisible
                                }
                                interactionTick++
                            }
                        },
                    )
                }
                // Round 26: swipe gestures. Left-half vertical = brightness, right-half vertical =
                // volume, horizontal = seek (seekable content only). Disabled while locked — the lock
                // is an input lock, so accidental swipes are blocked but the stream keeps playing.
                .pointerInput(isLocked) {
                    if (isLocked) return@pointerInput
                    var mode = 0 // 0 none · 1 brightness · 2 volume · 3 seek
                    var startLeft = false
                    var accDx = 0f
                    var accDy = 0f
                    var startTime = 0L
                    detectDragGestures(
                        onDragStart = { off ->
                            mode = 0; accDx = 0f; accDy = 0f
                            startLeft = off.x < size.width / 2f
                            startTime = mediaPlayer.time
                        },
                        onDragEnd = { gestureOverlay = null },
                        onDragCancel = { gestureOverlay = null },
                        onDrag = { change, drag ->
                            change.consume()
                            accDx += drag.x; accDy += drag.y
                            if (mode == 0 && (kotlin.math.abs(accDx) > 24f || kotlin.math.abs(accDy) > 24f)) {
                                mode = when {
                                    kotlin.math.abs(accDx) > kotlin.math.abs(accDy) -> if (vm.isSeekable) 3 else 0
                                    startLeft -> 1
                                    else -> 2
                                }
                            }
                            when (mode) {
                                1 -> {
                                    brightnessLevel = (brightnessLevel - drag.y / size.height).coerceIn(0f, 1f)
                                    onSetBrightness(brightnessLevel)
                                    gestureOverlay = "☀  ${(brightnessLevel * 100).toInt()}%"
                                }
                                2 -> {
                                    volumeLevel = (volumeLevel - drag.y / size.height).coerceIn(0f, 1f)
                                    runCatching { mediaPlayer.volume = (volumeLevel * 100).toInt() }
                                    gestureOverlay = "♪  ${(volumeLevel * 100).toInt()}%"
                                }
                                3 -> {
                                    val deltaMs = (accDx / size.width * SWIPE_SEEK_SPAN_MS).toLong()
                                    val target = (startTime + deltaMs).coerceAtLeast(0L)
                                        .let { if (durationMs > 0) it.coerceAtMost(durationMs) else it }
                                    mediaPlayer.time = target
                                    val sign = if (deltaMs >= 0) "+" else "-"
                                    gestureOverlay = "$sign${formatMs(kotlin.math.abs(deltaMs))}"
                                }
                            }
                        },
                    )
                },
        )

        // Round 26: swipe-gesture feedback chip (brightness / volume / seek).
        gestureOverlay?.let { label ->
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        when (status) {
            VlcStatus.Buffering -> CircularProgressIndicator(
                Modifier.align(Alignment.Center),
                color = IptvPalette.AccentRed,
            )
            VlcStatus.Error -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Couldn't play \"${vm.title}\". The channel may be offline.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextButton(onClick = { playToken++ }) { Text("Retry", color = IptvPalette.AccentRed) }
            }
            VlcStatus.Finished -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val next = episodeContext?.next
                Text(
                    text = if (next != null) {
                        "Next episode in ${autoNextSeconds}s\n\"${next.title}\""
                    } else {
                        "Finished playing \"${vm.title}\"."
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (next != null) {
                    // "Play now" skips the countdown; "Back" leaves the player, cancelling the
                    // auto-advance (leaving the screen disposes the countdown LaunchedEffect).
                    TextButton(
                        onClick = { onOpenEpisode(next.id, next.containerExtension, next.title, vm.seriesId, vm.seasonNumber) },
                    ) { Text("Play now", color = IptvPalette.AccentRed) }
                }
                TextButton(onClick = onBack) {
                    Text(if (next != null) "Cancel" else "Back", color = Color.White)
                }
            }
            VlcStatus.Playing -> Unit
        }

        // Always-reachable Back while the control scrim isn't on screen (review finding: the old
        // screen's unconditional back button was lost — Error/Buffering states had no exit).
        // Deliberately hidden in locked mode: lock means no accidental touches, incl. Back.
        if (!isLocked && !(status == VlcStatus.Playing && controlsVisible)) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
        }

        // Locked mode: the only thing a tap reveals is the unlock button.
        if (isLocked && unlockVisible) {
            IconButton(
                onClick = {
                    isLocked = false
                    unlockVisible = false
                    controlsVisible = true
                    interactionTick++
                },
                modifier = Modifier.align(Alignment.Center),
            ) {
                Icon(Icons.Filled.LockOpen, "Unlock controls", tint = Color.White)
            }
        }

        // Music skin: NourTube's unified player controls, PERSISTENT along the bottom (waveform +
        // progress + repeat/skip/play/skip/shuffle) — the app-wide design language. Replaces the
        // default center row + seek bar (hidden below when this skin is on).
        if (playerSkin == com.nourtube.app.PlayerSkin.MUSIC && status == VlcStatus.Playing && !isLocked) {
            val prevCh by vm.prevChannel.collectAsStateWithLifecycle()
            val nextCh by vm.nextChannel.collectAsStateWithLifecycle()
            val nourRepeat = when (QueuePlaybackController.repeatMode) {
                RepeatMode.ALL -> com.nourtube.app.core.ui.components.NourRepeat.ALL
                RepeatMode.ONE -> com.nourtube.app.core.ui.components.NourRepeat.ONE
                else -> com.nourtube.app.core.ui.components.NourRepeat.OFF
            }
            com.nourtube.app.core.ui.components.NourPlayerControls(
                accent = skinAccent,
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = if (vm.isSeekable) durationMs else 0L,
                onPlayPause = { if (isPlaying) mediaPlayer.pause() else mediaPlayer.play(); interactionTick++ },
                onSeekTo = { pos -> runCatching { mediaPlayer.time = pos }; interactionTick++ },
                onSkipBack = {
                    if (vm.isSeekable) mediaPlayer.time = (mediaPlayer.time - SEEK_STEP_MS).coerceAtLeast(0)
                    else prevCh?.let { onOpenChannel(it.streamId, it.name) }
                    interactionTick++
                },
                onSkipForward = {
                    if (vm.isSeekable) {
                        val t = mediaPlayer.time + SEEK_STEP_MS
                        mediaPlayer.time = if (durationMs > 0) t.coerceAtMost(durationMs) else t
                    } else nextCh?.let { onOpenChannel(it.streamId, it.name) }
                    interactionTick++
                },
                repeat = nourRepeat,
                onCycleRepeat = { QueuePlaybackController.cycleRepeat(); interactionTick++ },
                shuffleOn = QueuePlaybackController.shuffle,
                onToggleShuffle = { QueuePlaybackController.toggleShuffle(); interactionTick++ },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .padding(bottom = 12.dp, top = 8.dp),
            )
        }

        if (status == VlcStatus.Playing && controlsVisible && !isLocked) {
            // --- Top scrim: back / title / record / lock / audio ---
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Text(
                    text = vm.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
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
                if (vm.canDownload) {
                    IconButton(
                        onClick = {
                            showDownloadSheet = true
                            interactionTick++
                        },
                    ) {
                        Icon(Icons.Filled.Download, "Download", tint = Color.White)
                    }
                }
                IconButton(
                    onClick = {
                        onToggleFullscreen()
                        interactionTick++
                    },
                ) {
                    Icon(
                        if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        contentDescription = if (isFullscreen) "Exit fullscreen" else "Fullscreen",
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = {
                        streamUrl?.let { onPlayInBackground(it, vm.kind, vm.id, vm.ext, vm.title, if (vm.isSeekable) mediaPlayer.time else 0L) }
                    },
                ) {
                    Icon(Icons.Filled.Headphones, "Play in background (audio only)", tint = Color.White)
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
                IconButton(
                    onClick = {
                        isLocked = true
                        controlsVisible = false
                        interactionTick++
                    },
                ) {
                    Icon(Icons.Filled.Lock, "Lock controls", tint = Color.White)
                }
            }

            // --- Center transport: prev/next channel (live) or ±10s (seekable) + play/pause ---
            // Hidden for the Music skin, which shows the unified NourPlayerControls persistently instead.
            val prevChannel by vm.prevChannel.collectAsStateWithLifecycle()
            val nextChannel by vm.nextChannel.collectAsStateWithLifecycle()
            if (playerSkin != com.nourtube.app.PlayerSkin.MUSIC) Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                if (vm.isSeekable) {
                    IconButton(
                        onClick = {
                            mediaPlayer.time = (mediaPlayer.time - SEEK_STEP_MS).coerceAtLeast(0)
                            interactionTick++
                        },
                    ) {
                        Icon(Icons.Filled.Replay10, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
                // Round 11: previous channel in the same category (live only).
                if (vm.isLiveChannel) {
                    IconButton(
                        onClick = { prevChannel?.let { onOpenChannel(it.streamId, it.name) }; interactionTick++ },
                        enabled = prevChannel != null,
                    ) {
                        Icon(
                            Icons.Filled.SkipPrevious,
                            "Previous channel",
                            tint = if (prevChannel != null) Color.White else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                // Queue: previous item (when playing through the play queue).
                if (QueuePlaybackController.active) {
                    IconButton(onClick = {
                        QueuePlaybackController.previous()?.let { onPlayQueueItem(it) }; interactionTick++
                    }) {
                        Icon(Icons.Filled.SkipPrevious, "Previous in queue", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
                IconButton(
                    onClick = {
                        if (isPlaying) mediaPlayer.pause() else mediaPlayer.play()
                        interactionTick++
                    },
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = skinAccent,
                        modifier = Modifier.size(48.dp),
                    )
                }
                if (vm.isSeekable) {
                    IconButton(
                        onClick = {
                            val target = mediaPlayer.time + SEEK_STEP_MS
                            mediaPlayer.time = if (durationMs > 0) target.coerceAtMost(durationMs) else target
                            interactionTick++
                        },
                    ) {
                        Icon(Icons.Filled.Forward10, "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
                // Round 11: next channel in the same category (live only).
                if (vm.isLiveChannel) {
                    IconButton(
                        onClick = { nextChannel?.let { onOpenChannel(it.streamId, it.name) }; interactionTick++ },
                        enabled = nextChannel != null,
                    ) {
                        Icon(
                            Icons.Filled.SkipNext,
                            "Next channel",
                            tint = if (nextChannel != null) Color.White else Color.White.copy(alpha = 0.3f),
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                // Queue: next in queue (only when actually playing through the queue).
                if (QueuePlaybackController.active) {
                    IconButton(onClick = {
                        QueuePlaybackController.next()?.let { onPlayQueueItem(it) }; interactionTick++
                    }) {
                        Icon(Icons.Filled.SkipNext, "Next in queue", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                }
                // Repeat / shuffle: shown when playing a queue OR when the Music player skin is on
                // (the reference layout has them). Repeat-one also loops a single video (below).
                if (QueuePlaybackController.active || playerSkin == com.nourtube.app.PlayerSkin.MUSIC) {
                    IconButton(onClick = { QueuePlaybackController.cycleRepeat(); interactionTick++ }) {
                        Icon(
                            if (QueuePlaybackController.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                            "Repeat",
                            tint = if (QueuePlaybackController.repeatMode == RepeatMode.OFF) Color.White.copy(alpha = 0.4f) else skinAccent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    IconButton(onClick = { QueuePlaybackController.toggleShuffle(); interactionTick++ }) {
                        Icon(
                            Icons.Filled.Shuffle,
                            "Shuffle",
                            tint = if (QueuePlaybackController.shuffle) skinAccent else Color.White.copy(alpha = 0.4f),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }

            // --- Bottom scrim: seek bar + action row ---
            // Hidden for the Music skin (its unified controls already carry the seek bar + times).
            if (playerSkin != com.nourtube.app.PlayerSkin.MUSIC) Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                if (vm.isSeekable && durationMs > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatMs(positionMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { fraction ->
                                isScrubbing = true
                                positionMs = (fraction * durationMs).toLong()
                                interactionTick++
                            },
                            onValueChangeFinished = {
                                mediaPlayer.time = positionMs
                                isScrubbing = false
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = skinAccent,
                                activeTrackColor = skinAccent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                            ),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(formatMs(durationMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (episodeContext != null) {
                        PlayerBottomAction(Icons.Filled.VideoLibrary, "Episodes") {
                            showEpisodesSheet = true
                            interactionTick++
                        }
                    }
                    PlayerBottomAction(Icons.Filled.AspectRatio, aspectMode.label) {
                        aspectMode = aspectMode.next()
                        mediaPlayer.applyAspectMode(aspectMode)
                        interactionTick++
                    }
                    if (vm.isSeekable) {
                        Box {
                            PlayerBottomAction(Icons.Filled.Speed, "Speed (${formatSpeed(playbackRate)})") {
                                speedMenuExpanded = true
                                interactionTick++
                            }
                            DropdownMenu(
                                expanded = speedMenuExpanded,
                                onDismissRequest = { speedMenuExpanded = false },
                            ) {
                                SPEED_OPTIONS.forEach { speed ->
                                    DropdownMenuItem(
                                        text = { Text(formatSpeed(speed)) },
                                        leadingIcon = {
                                            if (speed == playbackRate) Icon(Icons.Filled.Check, null)
                                        },
                                        onClick = {
                                            mediaPlayer.rate = speed
                                            playbackRate = speed
                                            speedMenuExpanded = false
                                            interactionTick++
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (spuTracks.isNotEmpty()) {
                        Box {
                            PlayerBottomAction(Icons.Filled.Subtitles, "Subtitles") {
                                refreshTracks()
                                spuMenuExpanded = true
                                interactionTick++
                            }
                            DropdownMenu(
                                expanded = spuMenuExpanded,
                                onDismissRequest = { spuMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Off") },
                                    leadingIcon = {
                                        if (currentSpuTrackId == -1) Icon(Icons.Filled.Check, null)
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
                                            if (track.id == currentSpuTrackId) Icon(Icons.Filled.Check, null)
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
                    val next = episodeContext?.next
                    if (next != null) {
                        PlayerBottomAction(Icons.Filled.SkipNext, "Next Episode") {
                            onOpenEpisode(next.id, next.containerExtension, next.title, vm.seriesId, vm.seasonNumber)
                        }
                    }
                }
            }
        }

        if (showDownloadSheet) {
            IptvDownloadSheet(
                title = vm.title,
                durationMs = durationMs,
                onDismiss = { showDownloadSheet = false },
                onDownload = { startMs, endMs -> vm.download(startMs, endMs) },
            )
        }

        if (showEpisodesSheet) {
            val ctx = episodeContext
            ModalBottomSheet(onDismissRequest = { showEpisodesSheet = false }) {
                LazyColumn {
                    items(ctx?.episodes.orEmpty(), key = { it.id }) { episode ->
                        val isCurrent = ctx != null && ctx.currentIndex >= 0 &&
                            ctx.episodes.getOrNull(ctx.currentIndex)?.id == episode.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showEpisodesSheet = false
                                    if (!isCurrent) {
                                        onOpenEpisode(
                                            episode.id, episode.containerExtension, episode.title,
                                            vm.seriesId, vm.seasonNumber,
                                        )
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "E${episode.episodeNum}",
                                color = if (isCurrent) IptvPalette.AccentRed else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = episode.title,
                                color = if (isCurrent) IptvPalette.AccentRed else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

@Composable
private fun PlayerBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}
