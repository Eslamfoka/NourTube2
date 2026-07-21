package com.nourtube.app.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dagger.hilt.android.AndroidEntryPoint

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
            .build()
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
        mediaSession?.player?.run {
            stop()
            clearMediaItems()
        }
        // stopSelf() -> onDestroy() releases the player/session, which dismisses the notification and
        // drops the foreground state.
        stopSelf()
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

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
