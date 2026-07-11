package com.nourtube.app.player

import android.view.SurfaceView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.vip.ui.LockedFeatureGate
import kotlinx.coroutines.launch

/** Thumbnail width for each [QueueRow] in [QueueSection] -- deliberately compact next to the 2-line title. */
private val QUEUE_THUMBNAIL_WIDTH = 100.dp

/** Background behind [PlayerControlsTopBar] so its white icons/text stay legible over any video frame. */
private val TOP_BAR_SCRIM = Color.Black.copy(alpha = 0.35f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    isDownloadingFullVideo: Boolean = false,
    onDownloadFullVideo: () -> Unit = {},
    onUpgradeClick: () -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {},
    isInWatchLater: Boolean = false,
    onToggleWatchLater: () -> Unit = {},
    isRecording: Boolean = false,
    isStartingScreenRecord: Boolean = false,
    onToggleScreenRecord: () -> Unit = {},
    queuedVideos: List<Video> = emptyList(),
    onRemoveQueued: (String) -> Unit = {},
    onPlaybackEnded: () -> Unit = {},
    // GreenTuber-style rich info panel (title/views/actions/channel/comments/related) -- see
    // VideoInfoPanel.kt's class doc for why these cross the :player/:app boundary as flat
    // values/callbacks rather than a shared sealed UI-state type.
    videoDetails: VideoDetails? = null,
    isDetailsLoading: Boolean = false,
    detailsErrorMessage: String? = null,
    isSubscribed: Boolean = false,
    onToggleSubscribe: () -> Unit = {},
    onShare: () -> Unit = {},
    isCommentsExpanded: Boolean = false,
    onToggleComments: () -> Unit = {},
    isCommentsLoading: Boolean = false,
    comments: List<CommentItem>? = null,
    commentsErrorMessage: String? = null,
    onRelatedVideoClick: (Video) -> Unit = {},
    onRelatedVideoOptions: (Video) -> Unit = {},
    // GreenTuber-style top overlay row (quality/speed/caption chips + queue/settings icons) --
    // quality/speed/caption selection is owned entirely by PlayerViewModel's controlsUiState
    // (:player has no dependency on :app, same as every other piece of playback state), but the
    // settings icon's actual sheet is Round 5 Task 8's job. Added now, defaulted to a no-op, so
    // that task only has to fill this callback in rather than thread a new param through
    // NourTubeApp.kt/PlayerScreen's whole call chain.
    onOpenSettings: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val controlsUiState by viewModel.controlsUiState.collectAsStateWithLifecycle()
    val isExportingClip by viewModel.isExportingClip.collectAsStateWithLifecycle()
    val isDownloadsUnlocked by viewModel.isDownloadsUnlocked.collectAsStateWithLifecycle()
    val isScreenRecordUnlocked by viewModel.isScreenRecordUnlocked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val frameCapture = remember { FrameCapture() }
    val screenshotSaver = remember { ScreenshotSaver(context.applicationContext) }
    val clipExporter = remember { ClipExporter(context.applicationContext) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PlayerUiEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            when (val state = uiState) {
                is PlayerUiState.Loading -> CircularProgressIndicator()

                is PlayerUiState.Error -> Text(state.message)

                is PlayerUiState.Ready -> {
                    val connectedPlayer = viewModel.playerConnection.player
                    // Duration isn't available from any metadata field in this data path — it's
                    // read directly off the connected Player once playback reaches STATE_READY,
                    // per the player's own clock rather than a value plumbed through Stream/
                    // ContentSource.
                    var durationMs by remember { mutableStateOf(0L) }
                    var clipRange by remember { mutableStateOf(0f..0f) }
                    // Target for the top bar's queue icon: "scrolls/reveals the queue" is
                    // implemented as bringing the (already-rendered, further down this same
                    // scrollable Column) QueueSection into view, rather than a separate expand/
                    // collapse mechanism -- the queue is always visible once populated, the icon
                    // just jumps to it.
                    val queueBringIntoViewRequester = remember { BringIntoViewRequester() }
                    // Read via rememberUpdatedState (not captured directly) so the DisposableEffect
                    // below -- keyed only on connectedPlayer, not on this lambda -- always invokes
                    // the latest onPlaybackEnded passed in, even across recompositions that give it
                    // a new lambda instance without the connected Player itself changing.
                    val latestOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)

                    DisposableEffect(connectedPlayer) {
                        fun refreshDurationIfReady() {
                            val duration = connectedPlayer?.duration ?: C.TIME_UNSET
                            if (duration != C.TIME_UNSET && duration > 0L && duration != durationMs) {
                                durationMs = duration
                                clipRange = 0f..duration.toFloat()
                            }
                        }
                        // One [PlaybackEndedGuard] per connected-player session (recreated whenever
                        // this effect's key changes) -- see its class doc for why the guard, not
                        // the listener itself, is what makes onPlaybackEnded fire exactly once per
                        // transition into STATE_ENDED.
                        val playbackEndedGuard = PlaybackEndedGuard()
                        val listener = object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY) refreshDurationIfReady()
                                if (playbackEndedGuard.onPlaybackStateChanged(playbackState)) {
                                    latestOnPlaybackEnded()
                                }
                            }
                        }
                        connectedPlayer?.addListener(listener)
                        // Covers the case where playback was already STATE_READY by the time this
                        // effect attaches the listener (no onPlaybackStateChanged fires for a state
                        // reached before the listener existed).
                        if (connectedPlayer?.playbackState == Player.STATE_READY) refreshDurationIfReady()
                        onDispose { connectedPlayer?.removeListener(listener) }
                    }

                    // Video pinned at a fixed 16:9 aspect ratio at the top; the play queue (when
                    // non-empty) scrolls below it, GreenTuber-style -- the same "video on top,
                    // content below" shape Round 5's later rich-player-page task extends with
                    // title/description/related videos.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { androidContext ->
                                    PlayerView(androidContext).apply {
                                        player = viewModel.playerConnection.player
                                        playerView = this
                                    }
                                },
                                update = { view ->
                                    view.player = viewModel.playerConnection.player
                                    playerView = view
                                },
                            )

                            // GreenTuber-style top overlay row: quality/speed/caption chips plus
                            // queue/settings icons. Rendered unconditionally alongside the rest of
                            // this Box's overlay controls (the screenshot/download/like/etc. icon
                            // column below), which are themselves always visible rather than tied
                            // to PlayerView's own native controller show/hide -- this row follows
                            // that same established precedent rather than introducing a new
                            // auto-hide mechanism.
                            PlayerControlsTopBar(
                                controlsUiState = controlsUiState,
                                onSelectVariant = viewModel::selectVariant,
                                onSelectSpeed = viewModel::selectSpeed,
                                onSelectSubtitle = viewModel::selectSubtitle,
                                hasQueue = queuedVideos.isNotEmpty(),
                                onQueueClick = {
                                    coroutineScope.launch { queueBringIntoViewRequester.bringIntoView() }
                                },
                                onOpenSettings = onOpenSettings,
                                modifier = Modifier.align(Alignment.TopStart),
                            )

                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    // Top-padded below PlayerControlsTopBar's row so the two
                                    // overlays don't visually collide in the top-right corner.
                                    .padding(top = 56.dp, end = 16.dp),
                                horizontalAlignment = Alignment.End,
                            ) {
                                IconButton(
                                    onClick = {
                                        val surfaceView = playerView?.videoSurfaceView as? SurfaceView
                                        if (surfaceView != null) {
                                            viewModel.captureScreenshot(
                                                frameCapture = frameCapture,
                                                screenshotSaver = screenshotSaver,
                                                surfaceView = surfaceView,
                                                width = surfaceView.width,
                                                height = surfaceView.height,
                                            )
                                        } else {
                                            viewModel.onScreenshotSurfaceNotReady()
                                        }
                                    },
                                ) {
                                    Icon(Icons.Filled.CameraAlt, contentDescription = "Take screenshot")
                                }

                                LockedFeatureGate(unlocked = isDownloadsUnlocked, onLockedClick = onUpgradeClick) {
                                    IconButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar("Downloading full video…")
                                            }
                                            onDownloadFullVideo()
                                        },
                                        // Guards against rapid repeat taps enqueueing more than one
                                        // WorkManager job, the same way the "Download segment" button
                                        // below is guarded by isExportingClip.
                                        enabled = !isDownloadingFullVideo,
                                    ) {
                                        if (isDownloadingFullVideo) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(Icons.Filled.Download, contentDescription = "Download full video")
                                        }
                                    }
                                }

                                IconButton(onClick = onToggleLike) {
                                    Icon(
                                        if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                        contentDescription = if (isLiked) "Unlike" else "Like",
                                    )
                                }

                                IconButton(onClick = onToggleWatchLater) {
                                    Icon(
                                        if (isInWatchLater) Icons.Filled.WatchLater else Icons.Outlined.WatchLater,
                                        contentDescription = if (isInWatchLater) "Remove from Watch Later" else "Add to Watch Later",
                                    )
                                }

                                LockedFeatureGate(unlocked = isScreenRecordUnlocked, onLockedClick = onUpgradeClick) {
                                    IconButton(
                                        onClick = onToggleScreenRecord,
                                        // Guards against a second consent dialog / start firing from a
                                        // rapid repeat tap while the first tap's consent flow is still in
                                        // flight -- the same debounce role isDownloadingFullVideo /
                                        // isExportingClip play for their own buttons.
                                        enabled = !isStartingScreenRecord,
                                    ) {
                                        if (isStartingScreenRecord) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                Icons.Filled.FiberManualRecord,
                                                contentDescription = if (isRecording) "Stop screen recording" else "Record screen",
                                                tint = if (isRecording) Color.Red else LocalContentColor.current,
                                            )
                                        }
                                    }
                                }
                            }

                            if (durationMs > 0L) {
                                val startMs = clipRange.start.toLong()
                                val endMs = clipRange.endInclusive.toLong()

                                LockedFeatureGate(unlocked = isDownloadsUnlocked, onLockedClick = onUpgradeClick) {
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .padding(16.dp),
                                    ) {
                                        Text(
                                            text = "${formatClipTimeLabel(startMs)} – ${formatClipTimeLabel(endMs)}",
                                            color = Color.White,
                                        )
                                        RangeSlider(
                                            value = clipRange,
                                            onValueChange = { clipRange = it },
                                            valueRange = 0f..durationMs.toFloat(),
                                        )
                                        Button(
                                            onClick = {
                                                viewModel.downloadSegment(
                                                    clipExporter = clipExporter,
                                                    startMs = startMs,
                                                    endMs = endMs,
                                                )
                                            },
                                            enabled = !isExportingClip && isValidClipRange(startMs, endMs, durationMs),
                                            modifier = Modifier.align(Alignment.CenterHorizontally),
                                        ) {
                                            if (isExportingClip) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(20.dp),
                                                    color = Color.White,
                                                    strokeWidth = 2.dp,
                                                )
                                            } else {
                                                Text("Download segment")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        VideoInfoPanel(
                            videoDetails = videoDetails,
                            isDetailsLoading = isDetailsLoading,
                            detailsErrorMessage = detailsErrorMessage,
                            isLiked = isLiked,
                            onToggleLike = onToggleLike,
                            isDownloadsUnlocked = isDownloadsUnlocked,
                            isDownloadingFullVideo = isDownloadingFullVideo,
                            onDownloadFullVideo = onDownloadFullVideo,
                            onUpgradeClick = onUpgradeClick,
                            onShare = onShare,
                            isSubscribed = isSubscribed,
                            onToggleSubscribe = onToggleSubscribe,
                            isCommentsExpanded = isCommentsExpanded,
                            onToggleComments = onToggleComments,
                            isCommentsLoading = isCommentsLoading,
                            comments = comments,
                            commentsErrorMessage = commentsErrorMessage,
                        )

                        if (queuedVideos.isNotEmpty()) {
                            QueueSection(
                                queuedVideos = queuedVideos,
                                onRemoveQueued = onRemoveQueued,
                                // Lets the top bar's queue icon scroll this section into view --
                                // see queueBringIntoViewRequester's doc above.
                                modifier = Modifier.bringIntoViewRequester(queueBringIntoViewRequester),
                            )
                        }

                        val relatedVideos = videoDetails?.relatedVideos.orEmpty()
                        if (relatedVideos.isNotEmpty()) {
                            RelatedVideosSection(
                                relatedVideos = relatedVideos,
                                onVideoClick = onRelatedVideoClick,
                                onVideoOptions = onRelatedVideoOptions,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * GreenTuber-style top overlay row shown over the video: a scrollable row of quality/speed/caption
 * chips on the left, and a queue icon (only when [hasQueue]) plus a settings icon on the right.
 *
 * The caption chip is only shown when [PlayerControlsUiState.subtitles] is non-empty (most videos
 * have no captions at all) and the quality chip only when [PlayerControlsUiState.variants] is
 * non-empty (a still-loading or failed-to-resolve video) -- the speed chip has no such
 * precondition, since every video is speed-adjustable.
 *
 * [onOpenSettings] is a placeholder callback: Round 5 Task 8 wires it to a real settings sheet.
 * The icon is always shown here (rather than hidden until Task 8 lands) so this row's layout
 * doesn't shift once that sheet exists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerControlsTopBar(
    controlsUiState: PlayerControlsUiState,
    onSelectVariant: (Int) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectSubtitle: (SubtitleTrack?) -> Unit,
    hasQueue: Boolean,
    onQueueClick: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(TOP_BAR_SCRIM)
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (controlsUiState.subtitles.isNotEmpty()) {
                CaptionChip(
                    subtitles = controlsUiState.subtitles,
                    selected = controlsUiState.selectedSubtitleTrack,
                    onSelect = onSelectSubtitle,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            if (controlsUiState.variants.isNotEmpty()) {
                QualityChip(
                    variants = controlsUiState.variants,
                    selectedIndex = controlsUiState.selectedVariantIndex,
                    onSelect = onSelectVariant,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            SpeedChip(speed = controlsUiState.speed, onSelect = onSelectSpeed)
        }

        if (hasQueue) {
            IconButton(onClick = onQueueClick) {
                Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = "Jump to queue", tint = Color.White)
            }
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "Player settings", tint = Color.White)
        }
    }
}

/** Caption-language chip: shows the selected language name (or "CC" when off) and opens a language/"Off" menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptionChip(
    subtitles: List<SubtitleTrack>,
    selected: SubtitleTrack?,
    onSelect: (SubtitleTrack?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(selected?.languageName ?: "CC") },
            leadingIcon = {
                Icon(Icons.Filled.ClosedCaption, contentDescription = null, modifier = Modifier.size(18.dp))
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Off") },
                leadingIcon = if (selected == null) {
                    { Icon(Icons.Filled.CheckCircle, contentDescription = null) }
                } else {
                    null
                },
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            subtitles.forEach { track ->
                DropdownMenuItem(
                    text = { Text(track.languageName) },
                    leadingIcon = if (track == selected) {
                        { Icon(Icons.Filled.CheckCircle, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(track)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Quality chip: shows the selected quality's label (e.g. "720p") and opens a menu of every available quality. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QualityChip(
    variants: List<StreamVariant>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(variants.getOrNull(selectedIndex)?.qualityLabel ?: "") },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            variants.forEachIndexed { index, variant ->
                DropdownMenuItem(
                    text = { Text(variant.qualityLabel) },
                    leadingIcon = if (index == selectedIndex) {
                        { Icon(Icons.Filled.CheckCircle, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Speed chip: shows the current speed (e.g. "1x") and opens a menu of [PLAYBACK_SPEED_OPTIONS]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedChip(speed: Float, onSelect: (Float) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(formatSpeedLabel(speed)) },
            leadingIcon = { Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PLAYBACK_SPEED_OPTIONS.forEach { option ->
                DropdownMenuItem(
                    text = { Text(formatSpeedLabel(option)) },
                    leadingIcon = if (option == speed) {
                        { Icon(Icons.Filled.CheckCircle, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * The play-queue section shown below the video once [queuedVideos] is non-empty: a "Queue" header
 * followed by one [QueueRow] per queued video, in play order (the video that auto-plays next when
 * the current one ends is first). Queued videos come from the per-video options sheet's "Enqueue"
 * action (see `com.nourtube.app.VideoActionsViewModel`/`PlayQueue`, both in `:app`) -- `:player`
 * itself never depends on either; this section only receives the already-resolved [Video] list and
 * a plain [onRemoveQueued] callback, same as every other app-wired callback on [PlayerScreen].
 */
@Composable
private fun QueueSection(
    queuedVideos: List<Video>,
    onRemoveQueued: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Text(text = "Queue", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        queuedVideos.forEach { video ->
            QueueRow(video = video, onRemove = { onRemoveQueued(video.id) })
        }
    }
}

/** A single queued-video row: a small [QUEUE_THUMBNAIL_WIDTH]-wide thumbnail, a 2-line title, and a remove button. */
@Composable
private fun QueueRow(video: Video, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = video.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(QUEUE_THUMBNAIL_WIDTH)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(4.dp)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = video.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = "Remove from queue")
        }
    }
}
