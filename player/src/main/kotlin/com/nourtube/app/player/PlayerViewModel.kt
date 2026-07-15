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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

/** Converts the sleep timer's minute-granularity selection ([SleepTimerOption.minutes]) to the milliseconds [selectSleepTimer]'s `delay` needs. */
private const val MILLIS_PER_MINUTE = 60_000L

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
     * [PlaybackService] keeps the [androidx.media3.session.MediaSession] (and its media
     * notification) alive independent of any open [PlayerScreen]/[PlayerViewModel] for every user
     * (VIP or not) -- this flag was originally exposed with nothing reading it, as documented "dead
     * plumbing" awaiting "a future UI affordance/enforcement pass". Round 5 Task 9 is that pass:
     * [PlayerScreen] now gates its "Background" panel button behind this flag (wrapped in a
     * `LockedFeatureGate`, the same pattern [isDownloadsUnlocked]/[isScreenRecordUnlocked] use for
     * their own buttons), and `com.nourtube.app.VideoActionsViewModel.playInBackground` gates the
     * options sheet's "Start playing in the background" entry behind the same
     * [Feature.BACKGROUND_PLAYBACK] via its own `FeatureGate` (that ViewModel lives in `:app`, so it
     * can't share this exact [StateFlow], only the same underlying [Feature] check). Note this only
     * gates the *explicit* "run with nothing on screen" affordances -- it still doesn't pause
     * playback for a locked user who backgrounds the app by other means (home button, etc.); that
     * broader restriction remains out of scope, same as before.
     */
    val isBackgroundPlaybackUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.BACKGROUND_PLAYBACK)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.BACKGROUND_PLAYBACK))

    /**
     * Whether the user has unlocked the popup/floating player -- gates [PlayerScreen]'s "Popup"
     * panel button the exact same way [isBackgroundPlaybackUnlocked] gates "Background" (wrapped in
     * a `LockedFeatureGate`), and `com.nourtube.app.VideoActionsViewModel.requestPopupPlayer` gates
     * the options sheet's "Start playing in a popup" entry behind the same [Feature.POPUP_PLAYER]
     * via its own `FeatureGate` -- same `:app`/`:player` split [isBackgroundPlaybackUnlocked]'s doc
     * explains (that ViewModel lives in `:app`, so it can't share this exact [StateFlow], only the
     * same underlying [Feature] check).
     */
    val isPopupPlayerUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.POPUP_PLAYER)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.POPUP_PLAYER))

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

    private val _sleepTimerMinutes = MutableStateFlow<Int?>(null)

    /**
     * The currently selected sleep-timer duration in minutes (`null` = off) -- backs the settings
     * sheet's "Timer" row trailing label via [SleepTimerOption]/[sleepTimerOptionForMinutes].
     * Session-only, unlike every other settings-sheet row: a timer set for one video should never
     * silently reappear and pause a *different* video the user opens next, or survive a process
     * death/relaunch -- so it lives here, in this per-video-open [PlayerViewModel], rather than in
     * `:library-api`'s persisted `PlayerPrefs` (which `:player` couldn't depend on anyway).
     */
    val sleepTimerMinutes: StateFlow<Int?> = _sleepTimerMinutes.asStateFlow()

    /** The in-flight delay-then-pause coroutine for [selectSleepTimer], cancelled by any later call (including selecting "Off"). */
    private var sleepTimerJob: Job? = null

    private val _isMuted = MutableStateFlow(false)

    /** Whether the "Sound" toggle is muted -- session-only, forwarded to [playerConnection] as `0f`/`1f` volume. See [toggleMute]. */
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isMusicPlayerMode = MutableStateFlow(false)

    /**
     * Whether "Music player" (audio-only) mode is active -- see [setMusicPlayerMode]. Session-only,
     * like [isMuted]/[sleepTimerMinutes]: never persisted, never shared across a fresh video open.
     * [PlayerScreen] reads this directly (no `:app`/`:library-api` round trip needed, unlike
     * `resizeMode`/`repeatEnabled`/etc.) to decide whether to render the video surface or the
     * artwork/title card in its place.
     */
    val isMusicPlayerMode: StateFlow<Boolean> = _isMusicPlayerMode.asStateFlow()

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
                    // Round 5 Task 9 review, Critical finding: this init block runs on *every*
                    // PlayerViewModel construction, including re-navigating to a video that's
                    // already playing on the connected (possibly reattached, per connect()'s
                    // idempotent early-return) session -- backgrounding and returning, or opening
                    // the Player screen for a video started via "Start playing in the background".
                    // Unconditionally calling playStream below used to blow that away every time:
                    // Player.setMediaItem's single-arg overload (which playStream uses) resets
                    // position to 0, so "reattach" actually meant "restart from zero". Checking
                    // "is this the same video, and is the session actually still alive (not
                    // idle/ended)?" first lets a true reattach skip setMediaItem/prepare/play
                    // entirely and just adopt the session's existing position/play-state as-is --
                    // the same "don't restart, preserve position" idea switchVariant already uses
                    // for a quality switch, applied to "re-entering the same video" instead.
                    val isReattach = playerConnection.currentMediaId() == videoId && !playerConnection.isIdleOrEnded()
                    if (isReattach) {
                        // Sync isMuted from the connection's *actual* current volume rather than
                        // assuming unmuted: this is a reattach, so the Round 5 Task 8 volume reset
                        // below (setVolume(1f)) intentionally does NOT run -- it must stay reserved
                        // for a genuinely fresh video, or it would silently discard a mute the user
                        // set before backgrounding (Round 5 Task 9 review, Important finding).
                        _isMuted.value = playerConnection.getVolume() == 0f
                        // Same idea, same bug family, for Music player mode (Round 5 Task 9
                        // fix-pass re-review, remaining Important finding): setVideoTrackDisabled
                        // is another player-level setting on the singleton session player that
                        // outlives this ViewModel. _isMusicPlayerMode's declaration-site default of
                        // false is correct for a fresh video, but wrong here -- without this sync,
                        // reattaching to a session left in Music player mode would render the video
                        // AndroidView (isMusicPlayerMode == false) over a session whose video track
                        // is actually still disabled: a black surface with audio playing, while the
                        // UI claims video mode.
                        _isMusicPlayerMode.value = playerConnection.isVideoTrackDisabled()
                        // Same idea, same bug family, for playback speed (final-review Critical
                        // finding): PlaybackParameters.speed is another player-level setting on
                        // the singleton session player that outlives this ViewModel -- T9's
                        // reset/sync pass covered volume and video-track-disabled but never
                        // revisited speed, so a speed set via the T7 chip or a T8 hold-speed
                        // gesture before backgrounding used to keep playing at that speed on
                        // reattach while the top-bar chip and settings sheet both silently
                        // reverted to claiming "1x" (the _controlsUiState default set above).
                        // Syncing from the connection's actual speed here closes that gap the
                        // same way _isMuted/_isMusicPlayerMode already do for their settings.
                        _controlsUiState.value = _controlsUiState.value.copy(speed = playerConnection.getPlaybackSpeed())
                    } else {
                        // Round 6 Task 5: pass the real resolved title + channel (from the same
                        // resolveOptions call above) as media metadata, so the Media3 notification
                        // shows the video's title/channel instead of the raw videoId. Fall back to
                        // the videoId only if the extractor returned a blank title, so the
                        // notification is never empty.
                        playerConnection.playStream(
                            defaultVariant.url,
                            videoId,
                            options.title.ifBlank { videoId },
                            options.channelName,
                            options.subtitles,
                        )
                        // Review finding 3 (Round 5 Task 8): MediaControllerPlayerConnection's real
                        // `controller` is a `@Singleton` `MediaController` that outlives any single
                        // PlayerViewModel/video -- toggleMute's setVolume(0f) from a *previous* video
                        // would otherwise still be in effect on the shared controller here, playing
                        // this fresh video silently even though _isMuted (declared above) correctly
                        // defaults to false/"unmuted" for this new instance. PlayerPrefs' mute-is-
                        // session-only design (see isMuted's class doc) depends on this reset actually
                        // happening on every new video open, not just on an explicit un-mute tap -- this
                        // branch is the one place every *fresh* video open passes through exactly once
                        // (see the reattach branch above for why it must NOT also run there), so it's
                        // the single authoritative point for it (as opposed to
                        // MediaControllerPlayerConnection.playStream itself, which isn't unit-testable
                        // and duplicates knowledge of "1f = unmuted" that already lives in toggleMute).
                        playerConnection.setVolume(1f)
                        // Same fix, same reason, for the video track (Round 5 Task 9 fix-pass
                        // re-review, remaining Important finding): if the *previous* video left
                        // Music player mode on, setTrackTypeDisabled(TRACK_TYPE_VIDEO, true) is
                        // still in effect on this singleton controller even though
                        // _isMusicPlayerMode (declared above) correctly defaults to false/"video
                        // mode" for this new instance -- without this reset, a fresh video would
                        // play audio-only on a black surface despite the UI showing the video
                        // AndroidView. Only runs on the fresh path, mirroring setVolume(1f) above:
                        // the reattach branch must leave the session's actual track state alone
                        // (it just synced isMusicPlayerMode from it instead).
                        playerConnection.setVideoTrackDisabled(false)
                        // Same fix, same reason, for playback speed (final-review Critical
                        // finding, the actual bug this review promoted from T9's deferred
                        // "reattach chip desync" note): if the *previous* video left speed at,
                        // say, 2x (via the T7 speed chip or a T8 hold-speed gesture), that setting
                        // is still in effect on this singleton controller even though
                        // _controlsUiState above already defaults speed to 1f for this new
                        // instance -- without this reset, a fresh video would silently *start
                        // playing at 2x* while both the top-bar speed chip and the settings sheet
                        // show "1x". Unlike the reattach branch above (which only syncs the UI
                        // from the session's actual speed), a fresh open must also change the
                        // session's actual speed, exactly mirroring setVolume(1f)/
                        // setVideoTrackDisabled(false) immediately above.
                        playerConnection.setPlaybackSpeed(1f)
                    }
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

    /**
     * The speed in effect immediately before the currently active hold-speed gesture, paired with
     * the multiplier [beginHoldSpeedGesture] switched playback to -- both needed by
     * [endHoldSpeedGesture] to tell whether the user changed speed via the T7 speed menu mid-hold
     * (in which case that explicit choice wins) or not (in which case the pre-hold speed is
     * restored). `null` when no hold-speed gesture is currently in progress -- also doubles as the
     * no-op guard for a stray/duplicate [endHoldSpeedGesture] call.
     */
    private data class HoldSpeedGesture(val speedBeforeHold: Float, val appliedSpeed: Float)

    private var activeHoldSpeedGesture: HoldSpeedGesture? = null

    /**
     * Starts a long-press-hold-speed gesture (see `videoSurfaceGestures` in [PlayerScreen]):
     * remembers the speed in effect right now (to restore on [endHoldSpeedGesture]) together with
     * [multiplier] itself, then jumps playback to it via [selectSpeed].
     *
     * Owning this bookkeeping here (rather than in a local `var speedBeforeHold` inside
     * [PlayerScreen]'s Composable, as it originally lived) is what makes [endHoldSpeedGesture]'s
     * "only restore if unchanged" guard unit-testable without a Compose UI test harness -- see
     * review finding 2 (Round 5 Task 8).
     */
    fun beginHoldSpeedGesture(multiplier: Float) {
        activeHoldSpeedGesture = HoldSpeedGesture(
            speedBeforeHold = _controlsUiState.value.speed,
            appliedSpeed = multiplier,
        )
        selectSpeed(multiplier)
    }

    /**
     * Ends a long-press-hold-speed gesture started by [beginHoldSpeedGesture]. Restores the
     * pre-hold speed *only* if the current speed still equals the hold multiplier that was applied
     * -- i.e. the user didn't explicitly pick a different speed via the T7 speed menu while still
     * holding (reachable with a second finger, since the hold and the menu tap are independent
     * touches). If they did, [selectSpeed] was already called with that explicit choice and this
     * method leaves it alone rather than stomping it back to the stale pre-hold value.
     *
     * This is review finding 2 (Round 5 Task 8) fixed: unconditionally restoring
     * [HoldSpeedGesture.speedBeforeHold] here, like the original implementation did, would silently
     * discard a speed change made mid-hold the instant the holding finger lifts.
     *
     * A no-op if no [beginHoldSpeedGesture] is currently in progress (including a stray second call
     * after the first already cleared [activeHoldSpeedGesture]).
     */
    fun endHoldSpeedGesture() {
        val gesture = activeHoldSpeedGesture ?: return
        activeHoldSpeedGesture = null
        if (_controlsUiState.value.speed == gesture.appliedSpeed) {
            selectSpeed(gesture.speedBeforeHold)
        }
    }

    /** Selects [track] as the active caption, or turns captions off when [track] is `null`. */
    fun selectSubtitle(track: SubtitleTrack?) {
        _controlsUiState.value = _controlsUiState.value.copy(selectedSubtitleTrack = track)
        playerConnection.selectSubtitle(track?.languageCode)
    }

    /**
     * Applies the settings sheet's "Repeat" toggle to the actual player. The persisted on/off state
     * itself lives in `:library-api`'s `PlayerPrefs` (via `:app`'s `PlayerLibraryBridge` -- `:player`
     * has no dependency on `:library-api`), so [PlayerScreen] calls this from a
     * `LaunchedEffect(repeatEnabled)` keyed on that bridged value, both on every toggle and once
     * eagerly when a persisted "on" value first arrives for a freshly opened video.
     *
     * **Documented decision (Round 5 Task 8 review):** `enabled = true` forwards to
     * [PlayerConnection.setRepeatMode], which sets `Player.REPEAT_MODE_ONE` -- a Media3/ExoPlayer
     * mode that loops the current item indefinitely and *never* transitions the player into
     * `Player.STATE_ENDED`. Since `PlayerScreen`'s `onPlaybackEnded` (T3's queue auto-advance, wired
     * in `NourTubeApp.kt` to `libraryBridge.advanceToNext`) only fires off a transition into
     * `STATE_ENDED` (see [PlaybackEndedGuard]), turning Repeat on inherently and silently blocks
     * queue auto-advance for as long as it stays on. This is intentional, not an oversight: an
     * explicit user request to loop this video wins over an implicit queue auto-advance. See
     * `PlaybackEndedGuardTest`'s repeat-one pinning test for the guard-level half of this contract.
     */
    fun setRepeatEnabled(enabled: Boolean) {
        playerConnection.setRepeatMode(enabled)
    }

    /** Toggles the "Sound" row's mute state and forwards it to [playerConnection] as `0f`/`1f` volume. */
    fun toggleMute() {
        val muted = !_isMuted.value
        _isMuted.value = muted
        playerConnection.setVolume(if (muted) 0f else 1f)
    }

    /**
     * Toggles "Music player" (audio-only) mode: [enabled] disables the video track via
     * [PlayerConnection.setVideoTrackDisabled] (real decode/render savings -- see that method's
     * doc for the one caveat on this app's progressive-muxed streams) and [isMusicPlayerMode]
     * flips so [PlayerScreen] swaps the video surface for an artwork/title card in the same 16:9
     * area; `false` re-enables the track and lets [PlayerScreen] re-attach a fresh surface. Real
     * audio keeps playing through the same [PlaybackService] session throughout -- this never
     * calls [PlayerConnection.pause]/[PlayerConnection.playStream].
     */
    fun setMusicPlayerMode(enabled: Boolean) {
        _isMusicPlayerMode.value = enabled
        playerConnection.setVideoTrackDisabled(enabled)
    }

    /**
     * Selects the sleep-timer duration ([SleepTimerOption.minutes], `null` for
     * [SleepTimerOption.OFF]) -- cancels any previously running timer first (covers both "Off" and
     * picking a new duration before the old one fired), then, for a non-null [minutes], starts a
     * fresh coroutine that delays and pauses playback via [playerConnection] once it elapses.
     * [sleepTimerMinutes] resets to `null` once the timer actually fires, so the row's label reverts
     * to "Off" instead of claiming a timer that already went off is still running.
     */
    fun selectSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        _sleepTimerMinutes.value = minutes
        if (minutes == null) return
        sleepTimerJob = viewModelScope.launch {
            delay(minutes * MILLIS_PER_MINUTE)
            playerConnection.pause()
            _sleepTimerMinutes.value = null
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
