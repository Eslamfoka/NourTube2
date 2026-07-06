package com.nourtube.app.player

import android.os.Build
import android.view.SurfaceView
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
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

    /** Whether the user has unlocked background playback — exposed for a future UI affordance. */
    val isBackgroundPlaybackUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.BACKGROUND_PLAYBACK)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.BACKGROUND_PLAYBACK))

    init {
        viewModelScope.launch {
            playerConnection.connect()
            when (val result = streamResolver.resolveStream(videoId)) {
                is AppResult.Success -> {
                    playerConnection.playStream(result.value.streamUrl, videoId)
                    _uiState.value = PlayerUiState.Ready
                }
                is AppResult.Failure -> {
                    _uiState.value = PlayerUiState.Error(result.error.message)
                }
            }
        }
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
}
