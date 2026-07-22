package com.nourtube.app.iptv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.nourtube.app.R
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

/** Start playing the given stream as background AUDIO (screen-off / minimized listening). */
const val ACTION_IPTV_PLAY_AUDIO = "com.nourtube.app.iptv.action.PLAY_AUDIO"

/** Stop whatever this service is playing and dismiss it. */
const val ACTION_IPTV_PLAYBACK_STOP = "com.nourtube.app.iptv.action.STOP"

const val EXTRA_IPTV_STREAM_URL = "streamUrl"
const val EXTRA_IPTV_TITLE = "title"

/** Round 26: resume position (ms) for VOD (movies/series) background audio; 0 = start/live (no seek). */
const val EXTRA_IPTV_POSITION_MS = "positionMs"

/** The in-app player route to reopen when the notification is tapped (Round 9). */
const val EXTRA_IPTV_REOPEN_ROUTE = "reopenRoute"

/** MainActivity intent extra carrying the IPTV player route to navigate to (background-audio tap). */
const val EXTRA_OPEN_IPTV_ROUTE = "openIptvRoute"

private const val CHANNEL_ID = "iptv_playback"
private const val NOTIFICATION_ID = 4310

/**
 * Round 15: IPTV background-AUDIO playback. The floating/popup window is GONE — the owner asked
 * for its removal after two rounds of on-device aspect problems; leaving the app (Home, screen
 * lock, app switch) now continues live/movies/series as audio instead, MP3-style, with a
 * notification whose tap reopens the in-app player for the same content.
 *
 * Owns its own MediaPlayer on the shared engine, independent of the in-app player composable
 * (whose player dies with its composition — that's why background playback needs a service at
 * all). The in-app IPTV player sends [ACTION_IPTV_PLAYBACK_STOP] when it starts, so the two never
 * play on top of each other.
 */
class IptvPlaybackService : Service() {

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null

    /** Round 15: background audio also yields to other apps' audio and resumes after (transient). */
    private val audioFocus by lazy { VlcAudioFocus(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_IPTV_PLAY_AUDIO -> start(intent)
            else -> {
                teardown()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    /**
     * Round 25 (owner request): closing NourTube from the Android recent-apps/overview screen must
     * fully stop background playback and remove the notification — so stop the libVLC player and
     * [stopSelf] (which drops the foreground state + dismisses this service's notification).
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        teardown()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun start(intent: Intent) {
        val url = intent.getStringExtra(EXTRA_IPTV_STREAM_URL)
        val title = intent.getStringExtra(EXTRA_IPTV_TITLE) ?: "IPTV"
        val reopenRoute = intent.getStringExtra(EXTRA_IPTV_REOPEN_ROUTE)
        val positionMs = intent.getLongExtra(EXTRA_IPTV_POSITION_MS, 0L)
        startForegroundNotification(title, reopenRoute)
        if (url.isNullOrBlank()) {
            teardown()
            stopSelf()
            return
        }
        playStream(url, positionMs)
    }

    private fun playStream(url: String, resumeMs: Long) {
        teardown()

        // Round 12: shared app-wide engine (SharedLibVlc) — not owned or released by this service.
        val vlc = SharedLibVlc.get(this)
        libVLC = vlc
        val player = MediaPlayer(vlc)
        mediaPlayer = player

        val media = Media(vlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            addOption(":http-user-agent=IPTVSmartersPro")
            // Audio-only: skipping video decoding entirely is a fraction of the battery/CPU.
            addOption(":no-video")
        }
        player.media = media
        media.release()
        // Round 26: VOD (movies/series) resume — seek to the position handed off from the in-app
        // player, exactly once on the first Playing event (libVLC can only seek a started stream).
        // resumeMs is 0 for live channels, so this no-ops there.
        if (resumeMs > 0) {
            var seeked = false
            player.setEventListener { event ->
                if (!seeked && event.type == MediaPlayer.Event.Playing) {
                    seeked = true
                    runCatching { player.time = resumeMs }
                }
            }
        }
        player.play()
        audioFocus.acquire(
            onLoss = {
                if (player.isPlaying) {
                    runCatching { player.pause() }
                    true
                } else {
                    false
                }
            },
            onResume = { runCatching { player.play() } },
        )
    }

    private fun startForegroundNotification(title: String, reopenRoute: String?) {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "IPTV playback", NotificationManager.IMPORTANCE_LOW),
        )
        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, IptvPlaybackService::class.java).apply { action = ACTION_IPTV_PLAYBACK_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText("Playing in background")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .addAction(0, "Stop", stopIntent)
        // Round 9: tapping the notification reopens the in-app IPTV player for this content. Target
        // MainActivity by class name to avoid a circular dependency on :app's Activity type.
        if (reopenRoute != null) {
            val openIntent = Intent().apply {
                setClassName(this@IptvPlaybackService, "com.nourtube.app.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_OPEN_IPTV_ROUTE, reopenRoute)
            }
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this,
                    1,
                    openIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        val notification: Notification = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun teardown() {
        mediaPlayer?.let { player ->
            runCatching { player.setEventListener(null) }
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        mediaPlayer = null
        // Shared engine (SharedLibVlc): deliberately NOT released — other players may be using it.
        libVLC = null
        audioFocus.release()
    }
}
