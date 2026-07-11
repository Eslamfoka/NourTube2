package com.nourtube.app.player

import android.os.Build
import android.view.SurfaceView
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val NAV_ARG_VIDEO_ID = "videoId"

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val streamResolver: StreamResolver,
    val playerConnection: PlayerConnection,
    featureGate: FeatureGate,
) : ViewModel() {

    private val videoId: String = checkNotNull(savedStateHandle[NAV_ARG_VIDEO_ID]) {
        "PlayerViewModel requires a '$NAV_ARG_VIDEO_ID' navigation argument"
    }

    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<PlayerUiEvent>()

    /** One-off UI events (e.g. screenshot result messages) — collect from the Composable to show Snackbars. */
    val events: SharedFlow<PlayerUiEvent> = _events

    /**
     * Whether the user has unlocked background playback.
     *
     * Not yet enforced anywhere: background playback already works for every user (VIP or not)
     * once [PlaybackService] keeps the [androidx.media3.session.MediaSession] alive after the UI
     * backgrounds — nothing currently reads this flag to pause or restrict playback for users who
     * haven't unlocked [Feature.BACKGROUND_PLAYBACK]. This is exposed for a future UI affordance/
     * enforcement pass; until that lands it is dead plumbing on purpose, the same as
     * [Feature.NO_ADS], [Feature.POPUP_PLAYER] and [Feature.HD_DOWNLOADS] — all defined in
     * [Feature] and granted to VIPs by `VipRules.featuresFor`, but none of them are actually
     * consumed by any feature code yet (unlike [Feature.DOWNLOADS], which [isDownloadsUnlocked]
     * gates on, and [Feature.SCREEN_RECORD], which [isScreenRecordUnlocked] gates on below).
     */
    val isBackgroundPlaybackUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.BACKGROUND_PLAYBACK)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.BACKGROUND_PLAYBACK))

    /**
     * Whether the user has unlocked the "downloads" capability — gates both clip export
     * ("Download segment") and the full-video download action in [PlayerScreen]. Both are the
     * same conceptual capability ("get video content onto the device") as the Downloads tab,
     * which gates on this same [Feature.DOWNLOADS].
     */
    val isDownloadsUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.DOWNLOADS)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.DOWNLOADS))

    /**
     * Whether the user has unlocked screen recording — gates [PlayerScreen]'s "Record screen"
     * action the exact same way [isDownloadsUnlocked] gates "Download full video"/"Download
     * segment": wrapped in a `LockedFeatureGate(unlocked = ..., onLockedClick = onUpgradeClick)`.
     */
    val isScreenRecordUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.SCREEN_RECORD)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.SCREEN_RECORD))

    /**
     * The resolved stream URL currently playing, cached from [streamResolver] so [downloadSegment]
     * can reuse it for clip export instead of re-resolving the stream. Kept in sync with whatever
     * quality is currently selected -- [selectVariant] updates it on every quality switch -- so a
     * clip export always matches what's actually on screen, not just the video's initial default
     * quality.
     */
    private var currentStreamUrl: String? = null

    private val _isExportingClip = MutableStateFlow(false)

    /** Whether a clip export is currently in progress — drives an indeterminate progress indicator. */
    val isExportingClip: StateFlow<Boolean> = _isExportingClip.asStateFlow()

    private val _controlsUiState = MutableStateFlow(PlayerControlsUiState())

    /**
     * Backs the GreenTuber-style top overlay row's quality/speed/caption chips (see
     * [PlayerControlsUiState]'s class doc). Populated once [streamResolver]'s
     * [StreamResolver.resolveOptions] call succeeds, alongside [uiState] becoming
     * [PlayerUiState.Ready] -- both come from the exact same resolved [com.nourtube.app.core.model.StreamOptions],
     * not a separate network call.
     */
    val controlsUiState: StateFlow<PlayerControlsUiState> = _controlsUiState.asStateFlow()

    init {
        viewModelScope.launch {
            // playerConnection.connect() (MediaController.Builder(...).buildAsync().await() in the
            // real implementation) can fail — session-connect failure, OEM restriction, security
            // exception — and viewModelScope has no installed CoroutineExceptionHandler, so an
            // uncaught throw here would crash the process. Caught the same way ClipExporter.
            // exportClip guards its own suspending work: rethrow CancellationException so structured
            // concurrency still sees cancellation, but turn any real failure into the same Error
            // state the stream-resolution failure path below already uses.
            try {
                playerConnection.connect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.value = PlayerUiState.Error("Couldn't connect to the player")
                return@launch
            }
            // resolveOptions (not resolveStream) so the quality/caption selectors have every
            // available option from the very same resolution call that picks what actually starts
            // playing -- see NewPipeStreamResolver's class doc for why this doesn't add a further
            // "double fetch" on top of the one already documented between this and
            // PlayerDetailsViewModel's (`:app`) independent details fetch.
            when (val result = streamResolver.resolveOptions(videoId)) {
                is AppResult.Success -> {
                    val options = result.value
                    val defaultVariant = options.variants[options.defaultVariantIndex]
                    currentStreamUrl = defaultVariant.url
                    _controlsUiState.value = PlayerControlsUiState(
                        variants = options.variants,
                        selectedVariantIndex = options.defaultVariantIndex,
                        subtitles = options.subtitles,
                        selectedSubtitleTrack = null,
                        speed = 1f,
                    )
                    playerConnection.playStream(defaultVariant.url, videoId, options.subtitles)
                    _uiState.value = PlayerUiState.Ready
                }
                is AppResult.Failure -> {
                    _uiState.value = PlayerUiState.Error(result.error.message)
                }
            }
        }
    }

    /**
     * Switches playback to the quality at [index] in [controlsUiState]'s `variants` -- a no-op for
     * an out-of-range index or the already-selected one. Routed through
     * [PlayerConnection.switchVariant] so Media3 preserves playback position/play-state (see that
     * method's doc) instead of restarting the video.
     */
    fun selectVariant(index: Int) {
        val state = _controlsUiState.value
        if (index == state.selectedVariantIndex) return
        val variant = state.variants.getOrNull(index) ?: return
        currentStreamUrl = variant.url
        _controlsUiState.value = state.copy(selectedVariantIndex = index)
        playerConnection.switchVariant(variant.url, state.subtitles)
    }

    /** Sets the playback speed to [speed] (one of [PLAYBACK_SPEED_OPTIONS]) via [playerConnection]. */
    fun selectSpeed(speed: Float) {
        _controlsUiState.value = _controlsUiState.value.copy(speed = speed)
        playerConnection.setPlaybackSpeed(speed)
    }

    /** Selects [track] as the active caption, or turns captions off when [track] is `null`. */
    fun selectSubtitle(track: SubtitleTrack?) {
        _controlsUiState.value = _controlsUiState.value.copy(selectedSubtitleTrack = track)
        playerConnection.selectSubtitle(track?.languageCode)
    }

    /** Guards against overlapping captures if the screenshot button is double-tapped. */
    private var isCapturingScreenshot = false

    /**
     * Reports that the screenshot button was tapped before the player surface was laid out.
     * Routed through the same [PlayerUiEvent]/Snackbar channel as every other screenshot outcome
     * so the Composable has a single place ([events]) to react to, rather than showing its own
     * Snackbar directly.
     */
    fun onScreenshotSurfaceNotReady() {
        viewModelScope.launch {
            _events.emit(PlayerUiEvent.Message("Screenshot not available yet"))
        }
    }

    /**
     * Captures the frame currently rendered on [surfaceView] and saves it as a JPEG via
     * [screenshotSaver], emitting a [PlayerUiEvent.Message] describing the outcome.
     *
     * [frameCapture] and [screenshotSaver] are passed in by the caller rather than
     * constructor-injected: [ScreenshotSaver] needs a real Android [android.content.Context] to
     * construct, which would force every [PlayerViewModel] unit test to provide one even though
     * they never exercise this path. Passing them as parameters keeps this ViewModel's plain-JVM
     * unit tests free of that dependency while still routing the async work and Snackbar event
     * through the ViewModel, matching the pattern used in `vip-ui`'s `VipViewModel`.
     */
    fun captureScreenshot(
        frameCapture: FrameCapture,
        screenshotSaver: ScreenshotSaver,
        surfaceView: SurfaceView,
        width: Int,
        height: Int,
    ) {
        if (isCapturingScreenshot) return
        isCapturingScreenshot = true

        viewModelScope.launch {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    // Below API 29, ScreenshotSaver.save() always returns null (no legacy
                    // WRITE_EXTERNAL_STORAGE fallback was built — an accepted scope decision, see
                    // the feature report). Surface a distinct, honest message here rather than
                    // letting it fall through to the generic "Failed to save screenshot" text,
                    // which would be indistinguishable from a real I/O bug on this project's own
                    // minSdk 26 floor.
                    _events.emit(PlayerUiEvent.Message("Screenshots require Android 10 or newer"))
                    return@launch
                }

                val bitmap = frameCapture.captureFrame(surfaceView, width, height)
                if (bitmap == null) {
                    _events.emit(PlayerUiEvent.Message("Couldn't capture screenshot"))
                    return@launch
                }
                // `videoId` (e.g. "big-buck-bunny") is passed as the filename "title" here as a
                // stand-in for a real human-readable video title: the current Stream/ContentSource
                // data path (extractor-api) doesn't expose video titles to the player yet. Plumbing
                // a real title through is out of scope for this fix — revisit once Stream/
                // ContentSource carry title metadata.
                val uri = screenshotSaver.save(bitmap, videoId)
                _events.emit(
                    if (uri != null) {
                        PlayerUiEvent.Message("Screenshot saved to Pictures/NourTube")
                    } else {
                        PlayerUiEvent.Message("Failed to save screenshot")
                    },
                )
            } finally {
                isCapturingScreenshot = false
            }
        }
    }

    /**
     * Trims `[startMs, endMs)` out of the currently playing stream and saves it as its own video
     * via [clipExporter], emitting a [PlayerUiEvent.Message] describing the outcome through the
     * same [events] channel [captureScreenshot] uses.
     *
     * [clipExporter] is passed in by the caller rather than constructor-injected, for the same
     * reason [captureScreenshot] takes [ScreenshotSaver] as a parameter: it needs a real Android
     * [android.content.Context] to construct, which would force every [PlayerViewModel] unit test
     * to provide one even though they never exercise this path.
     *
     * `startMs`/`endMs` are re-validated here (cheaply, without knowing the video's duration) as a
     * defensive backstop — the "Download segment" button in [PlayerScreen] is only enabled when
     * [isValidClipRange] holds against the actual duration, but a stale/double-tap could still race
     * that gate.
     */
    fun downloadSegment(clipExporter: ClipExporter, startMs: Long, endMs: Long) {
        val streamUrl = currentStreamUrl
        if (streamUrl == null || startMs < 0 || endMs <= startMs) {
            viewModelScope.launch { _events.emit(PlayerUiEvent.Message("Select a valid clip range first")) }
            return
        }
        if (_isExportingClip.value) return

        _isExportingClip.value = true
        viewModelScope.launch {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    // Below API 29, ClipExporter.exportClip() always returns null (same accepted
                    // scope decision as ScreenshotSaver — no legacy WRITE_EXTERNAL_STORAGE
                    // fallback was built). Surface a distinct, honest message here rather than
                    // letting it fall through to the generic "Failed to save clip" text, which
                    // would be indistinguishable from a real export failure on this project's own
                    // minSdk 26 floor.
                    _events.emit(PlayerUiEvent.Message("Clips require Android 10 or newer"))
                    return@launch
                }

                val uri = clipExporter.exportClip(streamUrl, videoId, startMs, endMs)
                _events.emit(
                    if (uri != null) {
                        PlayerUiEvent.Message("Clip saved to Movies/NourTubeClips")
                    } else {
                        PlayerUiEvent.Message("Failed to save clip")
                    },
                )
            } finally {
                _isExportingClip.value = false
            }
        }
    }
}
