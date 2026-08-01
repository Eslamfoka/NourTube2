package com.nourtube.app.player

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * `Intent` extra carrying the video id whose player screen should be opened -- set on the
 * [MediaSession]'s "session activity" [PendingIntent] (see [buildSessionActivityIntent]) so tapping
 * the Media3 media notification navigates straight to that video's player route.
 *
 * `MainActivity` reads this exactly like it already reads the popup player's
 * `EXTRA_EXPAND_VIDEO_ID`, funnelling both into the same `pendingExpandVideoId ->
 * playerRoute(videoId)` navigation path (Round 6 Task 5).
 */
const val EXTRA_OPEN_VIDEO_ID = "com.nourtube.app.player.extra.OPEN_VIDEO_ID"

/**
 * Fully-qualified name of the app's launcher Activity. Referenced by string rather than class
 * because it lives in `:app`, which depends on `:player` -- a compile-time reference the other way
 * would be a circular module dependency. `MainActivity` is `android:exported="true"` and in the
 * same process/uid, so an explicit `Intent` by class name resolves fine. This string is load-bearing:
 * renaming/moving `MainActivity` requires updating it here.
 */
private const val MAIN_ACTIVITY_CLASS = "com.nourtube.app.MainActivity"

/** Fixed request code for the session-activity [PendingIntent] so `FLAG_UPDATE_CURRENT` replaces (not stacks) it per video. */
private const val SESSION_ACTIVITY_REQUEST_CODE = 4501

/** How often playback position is written while anything is playing — bounds loss on a hard kill. */
/** Custom session command backing the notification's "Close" button. */
private const val ACTION_CLOSE = "com.nourtube.app.player.CLOSE"

/**
 * v1.9.2: the media notification carries NourTube's control row — repeat · ⏮ · ⏯ · ⏭ · 🔀 — the
 * same five controls as the in-app player. Repeat and shuffle drive the session player directly, so
 * the notification's buttons and the on-screen ones are the same switches. ⏭ is a custom command
 * rather than Media3's own next button because this player holds ONE media item at a time (the play
 * queue is app-level, not an ExoPlayer playlist), so `COMMAND_SEEK_TO_NEXT` is never available and
 * Media3 would simply leave the button out — see [PlaybackCommands].
 */
private const val ACTION_REPEAT = "com.nourtube.app.player.REPEAT"
private const val ACTION_SHUFFLE = "com.nourtube.app.player.SHUFFLE"
private const val ACTION_NEXT = "com.nourtube.app.player.NEXT"

private const val POSITION_SAVE_INTERVAL_MS = 5_000L

/** Ceiling on the blocking save during teardown, so a slow disk can't become an ANR. */
private const val FINAL_SAVE_TIMEOUT_MS = 700L

/**
 * Owns the actual [ExoPlayer] instance and [MediaSession] so playback survives navigating away
 * from the player screen and can continue while the app is backgrounded.
 *
 * The [MediaSession] is given a "session activity" [PendingIntent] targeting the app's launcher
 * Activity, refreshed on every [Player.Listener.onMediaItemTransition] to carry the currently
 * playing video's id ([EXTRA_OPEN_VIDEO_ID]). That's what makes tapping the media notification open
 * the app straight to the running video's player screen (Round 6 Task 5), rather than doing nothing
 * or just cold-launching the app. The metadata the notification renders (real title + channel,
 * instead of the raw videoId) comes from the [MediaItem]'s [androidx.media3.common.MediaMetadata],
 * stamped by `MediaControllerPlayerConnection.buildMediaItem`.
 */
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    /**
     * Where playback positions are persisted, so a part-watched video resumes instead of restarting.
     *
     * **Why this moved here (0.20.2).** The position used to be saved only by `PlayerScreen`, on a
     * 5-second loop that ran while that screen was composed. Anything that outlived the screen
     * therefore stopped recording: watching on in the mini-player after Back, background/screen-off
     * audio, or simply swiping the app away from Recents. The owner reported closing the app and
     * finding the video back at the beginning — the position saved was wherever they'd last had the
     * full player open, or nothing at all if they never did.
     *
     * The service owns the player and outlives every screen, so it is the only place that can see
     * the whole session. Saving from here means the resume point is correct however the video was
     * being watched and however the app was closed.
     */
    @Inject lateinit var resumePositions: ResumePositionSource

    /**
     * Service-lifetime scope for the position writes, on [Dispatchers.IO].
     *
     * Deliberately NOT the main dispatcher: `resumePositions.save` goes through DataStore, whose
     * writes serialise behind an internal mutex. If those ran on Main and `onTaskRemoved`/`onDestroy`
     * then did `runBlocking { save }` on Main, the blocking call would wait for a lock held by a
     * Main-dispatched coroutine that can't resume while Main is blocked — a deadlock (bounded to a
     * frozen main thread by the save timeout, and the final save lost). On IO, the periodic write can
     * make progress and release the lock while Main blocks. The player itself is read on Main (Media3
     * requires it) via [snapshotPositionOnMain].
     */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        // Round 15: real audio-focus participation — when another app starts playing (a Facebook
        // video, a call, another player), Media3 pauses this player instead of talking over it;
        // transient losses (notification sounds) duck/resume automatically.
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus= */ true)
            .build()
        player.addListener(object : Player.Listener {
            // Keep the notification tap pointed at whatever is actually playing now: setMediaItem
            // (a fresh video open or a quality-switch rebuild) fires this transition, so we rebuild
            // the session activity with the new media id. mediaId is the videoId
            // MediaControllerPlayerConnection.buildMediaItem stamps via setMediaId.
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaSession?.setSessionActivity(buildSessionActivityPendingIntent(mediaItem?.mediaId))
            }
        })
        mediaSession = MediaSession.Builder(this, player)
            // Seed with a videoId-less intent so tapping the notification opens the app even before
            // the first media item lands (the listener above refreshes it with the real id after).
            .setSessionActivity(buildSessionActivityPendingIntent(videoId = null))
            .setCustomLayout(buildCustomLayout(player))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                ): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                                .add(SessionCommand(ACTION_CLOSE, Bundle.EMPTY))
                                .add(SessionCommand(ACTION_REPEAT, Bundle.EMPTY))
                                .add(SessionCommand(ACTION_SHUFFLE, Bundle.EMPTY))
                                .add(SessionCommand(ACTION_NEXT, Bundle.EMPTY))
                                .build(),
                        )
                        .build()

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle,
                ): ListenableFuture<SessionResult> = when (customCommand.customAction) {
                    ACTION_CLOSE -> {
                        runCatching {
                            savePositionNow()
                            player.stop()
                            player.clearMediaItems()
                        }
                        stopSelf()
                        Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    // Two-state, matching the in-app repeat button and the persisted "Repeat"
                    // setting: off, or loop this video. (Repeat-ALL would need a real player
                    // playlist, which this single-item session doesn't have.)
                    ACTION_REPEAT -> {
                        player.repeatMode = if (player.repeatMode == Player.REPEAT_MODE_OFF) {
                            Player.REPEAT_MODE_ONE
                        } else {
                            Player.REPEAT_MODE_OFF
                        }
                        session.setCustomLayout(buildCustomLayout(player))
                        Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    ACTION_SHUFFLE -> {
                        player.shuffleModeEnabled = !player.shuffleModeEnabled
                        session.setCustomLayout(buildCustomLayout(player))
                        Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    ACTION_NEXT -> {
                        PlaybackCommands.requestSkipNext()
                        Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                    }
                    else -> Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
                }
            })
            .build()

        // Take over the notification's button row so it reads repeat · ⏮ · ⏯ · ⏭ · 🔀 in that
        // order — Media3's default provider appends custom buttons AFTER its own transport ones.
        setMediaNotificationProvider(NourMediaNotificationProvider(this))

        // Repeat/shuffle can also change from the player screen (or from another controller), so
        // keep the notification's icons in step with whatever the player actually is.
        player.addListener(object : Player.Listener {
            override fun onRepeatModeChanged(repeatMode: Int) {
                mediaSession?.setCustomLayout(buildCustomLayout(player))
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                mediaSession?.setCustomLayout(buildCustomLayout(player))
            }
        })

        // Record where the user is, for as long as anything is playing — mini-player, background
        // audio, screen off, all of it. Five seconds bounds how much a hard kill can lose.
        mainScope.launch {
            while (true) {
                delay(POSITION_SAVE_INTERVAL_MS)
                val snapshot = snapshotPosition() // main thread — Media3 requirement
                if (snapshot != null) {
                    val (videoId, position, duration) = snapshot
                    serviceScope.launch { resumePositions.save(videoId, position, duration) } // IO
                }
            }
        }
    }

    /**
     * Persist the current video's position. Reads the player on the main thread (Media3 requires
     * that) and hands the write to the store off-thread. A no-op unless there's a real video with a
     * meaningful position — the store itself drops entries past ~95% so a finished video never
     * comes back as "resume".
     */
    private fun snapshotPosition(): Triple<String, Long, Long>? {
        val player = mediaSession?.player ?: return null
        val videoId = player.currentMediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return null
        val position = player.currentPosition
        val duration = player.duration
        if (duration <= 0 || position <= 0) return null
        return Triple(videoId, position, duration)
    }

    private fun savePositionNow() {
        val (videoId, position, duration) = snapshotPosition() ?: return // caller is on Main
        serviceScope.launch { resumePositions.save(videoId, position, duration) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    /**
     * Round 25 (owner request): when NourTube is swiped away / cleared from the Android
     * recent-apps/overview screen, fully stop playback and tear the service down so the media
     * notification is removed and no audio keeps running in the background. This deliberately
     * overrides [MediaSessionService]'s default `onTaskRemoved`, which keeps a *currently playing*
     * session alive on task removal (the usual "background playback survives" behaviour) — the owner
     * wants closing from Recents to mean "stop everything", not "keep playing".
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away is the moment the owner most expects to be remembered, and it's the
        // one path with no chance of a later save: the process is about to go. Blocking briefly on
        // the write is the only way to guarantee it lands, and the timeout keeps a wedged disk from
        // holding up teardown.
        saveBlocking()
        mediaSession?.player?.run {
            stop()
            clearMediaItems()
        }
        // stopSelf() -> onDestroy() releases the player/session, which dismisses the notification and
        // drops the foreground state.
        stopSelf()
    }

    override fun onDestroy() {
        saveBlocking()
        serviceScope.cancel()
        mainScope.cancel()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    /**
     * A last save that is actually guaranteed to complete, for the two teardown paths. Bounded by
     * [FINAL_SAVE_TIMEOUT_MS] so a slow write can never turn into an ANR, and wrapped so a failure
     * here can't stop the service from shutting down cleanly.
     */
    private fun saveBlocking() {
        val snapshot = snapshotPosition() ?: return
        val (videoId, position, duration) = snapshot
        runCatching {
            runBlocking {
                withTimeoutOrNull(FINAL_SAVE_TIMEOUT_MS) {
                    resumePositions.save(videoId, position, duration)
                }
            }
        }
    }

    /**
     * The custom half of the notification row: repeat (icon follows the player's repeat mode),
     * shuffle (follows `shuffleModeEnabled`), ⏭, and the long-standing "Close". Rebuilt — rather
     * than mutated — whenever one of those states changes, because a [CommandButton] is immutable.
     * [NourMediaNotificationProvider] is what decides where each of these lands in the row.
     */
    private fun buildCustomLayout(player: Player): ImmutableList<CommandButton> = ImmutableList.of(
        CommandButton.Builder(
            if (player.repeatMode == Player.REPEAT_MODE_ONE) {
                CommandButton.ICON_REPEAT_ONE
            } else {
                CommandButton.ICON_REPEAT_OFF
            },
        )
            .setDisplayName("Repeat")
            .setSessionCommand(SessionCommand(ACTION_REPEAT, Bundle.EMPTY))
            .build(),
        CommandButton.Builder(
            if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
        )
            .setDisplayName("Shuffle")
            .setSessionCommand(SessionCommand(ACTION_SHUFFLE, Bundle.EMPTY))
            .build(),
        CommandButton.Builder(CommandButton.ICON_NEXT)
            .setDisplayName("Next")
            .setSessionCommand(SessionCommand(ACTION_NEXT, Bundle.EMPTY))
            .build(),
        // A "Close" button in the YouTube notification (user request), so background playback can be
        // stopped from the notification bar without opening the app. The media template renders at
        // most five actions, and the five above it are the control row the owner asked for — so this
        // one only survives where the platform has room; swiping the paused notification away, and
        // the player screen's own Back → "Stop", both still stop playback.
        CommandButton.Builder(CommandButton.ICON_STOP)
            .setDisplayName("Close")
            .setSessionCommand(SessionCommand(ACTION_CLOSE, Bundle.EMPTY))
            .build(),
    )

    private fun buildSessionActivityPendingIntent(videoId: String?): PendingIntent =
        PendingIntent.getActivity(
            this,
            SESSION_ACTIVITY_REQUEST_CODE,
            buildSessionActivityIntent(videoId),
            // FLAG_UPDATE_CURRENT so a later call with a different videoId actually replaces the
            // extras on the existing PendingIntent instead of reusing the stale one; FLAG_IMMUTABLE
            // as required from API 23+ (this module's minSdk is well above that).
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun buildSessionActivityIntent(videoId: String?): Intent =
        Intent().apply {
            setClassName(this@PlaybackService, MAIN_ACTIVITY_CLASS)
            // Same flags the popup player's "Expand" button uses (see PopupPlayerService.onExpandClicked):
            // reuse the running MainActivity via onNewIntent when it's already on top, cold-launch it
            // otherwise -- both paths read EXTRA_OPEN_VIDEO_ID.
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (videoId != null) putExtra(EXTRA_OPEN_VIDEO_ID, videoId)
        }
}

/**
 * Orders the media notification's buttons into NourTube's control row — **repeat · ⏮ · ⏯ · ⏭ · 🔀**
 * (v1.9.2, owner request: the notification must carry the same five controls as the players).
 *
 * The default provider emits its own transport buttons first and appends the session's custom layout
 * after them, which would read ⏮ · ⏯ · 🔁 · 🔀 · ⏭ — the right buttons in the wrong order. This
 * interleaves them instead: repeat (custom) · previous (Media3's, so it keeps the player's own
 * seek-to-previous behaviour) · play/pause (Media3's) · next (custom — see [ACTION_NEXT]) · shuffle
 * (custom). "Close" trails the five; Android's media template renders at most five actions, so it
 * shows only where the platform makes room.
 */
private class NourMediaNotificationProvider(
    context: android.content.Context,
) : androidx.media3.session.DefaultMediaNotificationProvider(context) {

    override fun getMediaButtons(
        session: MediaSession,
        playerCommands: Player.Commands,
        customLayout: ImmutableList<CommandButton>,
        showPauseButton: Boolean,
    ): ImmutableList<CommandButton> {
        // Media3's own row, asked for WITHOUT the custom layout so it yields exactly the transport
        // buttons (previous / play-pause / next-if-available) that this reorders around.
        val transport = super.getMediaButtons(session, playerCommands, ImmutableList.of(), showPauseButton)
        fun custom(action: String) =
            customLayout.firstOrNull { it.sessionCommand?.customAction == action }

        val ordered = ImmutableList.Builder<CommandButton>()
        custom(ACTION_REPEAT)?.let { ordered.add(it) }
        // Everything except Media3's own "next": this session holds one media item, so its next
        // button is either absent or dead — ACTION_NEXT below is the working one.
        transport.filterNot { it.playerCommand == Player.COMMAND_SEEK_TO_NEXT }.forEach { ordered.add(it) }
        custom(ACTION_NEXT)?.let { ordered.add(it) }
        custom(ACTION_SHUFFLE)?.let { ordered.add(it) }
        custom(ACTION_CLOSE)?.let { ordered.add(it) }
        return ordered.build()
    }
}
