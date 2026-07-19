package com.nourtube.app.iptv

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.core.app.NotificationCompat
import com.nourtube.app.R
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.roundToInt

/** Start playing the given stream as background AUDIO (screen-off / minimized listening). */
const val ACTION_IPTV_PLAY_AUDIO = "com.nourtube.app.iptv.action.PLAY_AUDIO"

/** Start playing the given stream in a small draggable FLOATING window over other apps. */
const val ACTION_IPTV_PLAY_POPUP = "com.nourtube.app.iptv.action.PLAY_POPUP"

/** Stop whatever this service is playing and dismiss it. */
const val ACTION_IPTV_PLAYBACK_STOP = "com.nourtube.app.iptv.action.STOP"

const val EXTRA_IPTV_STREAM_URL = "streamUrl"
const val EXTRA_IPTV_TITLE = "title"

/** The in-app player route to reopen when the notification is tapped (Round 9). */
const val EXTRA_IPTV_REOPEN_ROUTE = "reopenRoute"

/** MainActivity intent extra carrying the IPTV player route to navigate to (background-audio tap). */
const val EXTRA_OPEN_IPTV_ROUTE = "openIptvRoute"

private const val CHANNEL_ID = "iptv_playback"
private const val NOTIFICATION_ID = 4310

/**
 * Round 8: IPTV background/audio + floating-window playback. One foreground service, two modes:
 *
 * - AUDIO ([ACTION_IPTV_PLAY_AUDIO]): plays the stream with video decoding disabled (`:no-video`)
 *   — MP3-style listening that survives leaving the app or turning the screen off.
 * - POPUP ([ACTION_IPTV_PLAY_POPUP]): plays in a small draggable overlay window (requires the
 *   "draw over other apps" permission, which the caller checks before starting).
 *
 * Owns its own LibVLC instance, independent of the in-app player composable (whose player dies
 * with its composition — that's why background playback needs a service at all). The in-app IPTV
 * player sends [ACTION_IPTV_PLAYBACK_STOP] when it starts, so the two never play on top of each
 * other. Deliberately minimal: a notification with Stop, and a popup with drag + close.
 */
class IptvPlaybackService : Service() {

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var overlayView: FrameLayout? = null
    private var videoLayout: VLCVideoLayout? = null

    /** The in-app player route to reopen from the floating window's expand button (Round 9). */
    private var currentReopenRoute: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_IPTV_PLAY_AUDIO -> start(intent, withVideo = false)
            ACTION_IPTV_PLAY_POPUP -> start(intent, withVideo = true)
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

    private fun start(intent: Intent, withVideo: Boolean) {
        val url = intent.getStringExtra(EXTRA_IPTV_STREAM_URL)
        val title = intent.getStringExtra(EXTRA_IPTV_TITLE) ?: "IPTV"
        val reopenRoute = intent.getStringExtra(EXTRA_IPTV_REOPEN_ROUTE)
        currentReopenRoute = reopenRoute
        startForegroundNotification(title, reopenRoute)
        if (url.isNullOrBlank()) {
            teardown()
            stopSelf()
            return
        }
        if (withVideo && !Settings.canDrawOverlays(this)) {
            // Permission got revoked between the caller's check and here — degrade to audio.
            playStream(url, withVideo = false)
            return
        }
        playStream(url, withVideo)
    }

    private fun playStream(url: String, withVideo: Boolean) {
        teardown()

        // Round 12: shared app-wide engine (SharedLibVlc) — not owned or released by this service.
        val vlc = SharedLibVlc.get(this)
        libVLC = vlc
        val player = MediaPlayer(vlc)
        mediaPlayer = player

        if (withVideo) {
            addOverlayWindow(player)
        }

        val media = Media(vlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            addOption(":http-user-agent=IPTVSmartersPro")
            // Audio mode skips video decoding entirely — a fraction of the battery/CPU.
            if (!withVideo) addOption(":no-video")
        }
        player.media = media
        media.release()
        player.play()
    }

    @SuppressLint("ClickableViewAccessibility") // drag/resize handles; overlay also has explicit buttons
    private fun addOverlayWindow(player: MediaPlayer) {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        val screenWidthPx = resources.displayMetrics.widthPixels
        val screenHeightPx = resources.displayMetrics.heightPixels

        val minWidthPx = (140 * density).roundToInt()
        val maxWidthPx = (screenWidthPx * 0.98f).roundToInt()

        val params = WindowManager.LayoutParams(
            (320 * density).roundToInt(),
            (180 * density).roundToInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).roundToInt()
            y = (96 * density).roundToInt()
        }

        // clipChildren (default true) is what turns the oversized video layout below into a crop.
        val container = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val video = VLCVideoLayout(this)
        videoLayout = video
        container.addView(
            video,
            FrameLayout.LayoutParams(params.width, params.height, Gravity.CENTER),
        )

        val buttonSize = (40 * density).roundToInt()

        // Round 10 fullscreen: the overlay itself grows to fill the screen (edge-to-edge) WITHOUT
        // leaving to the in-app player; toggling again restores the previous floating size/position.
        var isFullscreen = false

        // Round 14 (on-device: Round 13's SURFACE_FILL still left bars — VLC's changeMediaPlayerLayout
        // no-ops while getCurrentVideoTrack() is null, and SD IPTV streams carry non-16:9 coded sizes
        // whose SAR the fill path mishandles): stop asking VLC to crop at all. Instead, size the
        // VLCVideoLayout itself LARGER than the window so the video covers it — plain view math the
        // container clips (center-crop). Inside its own frame the video keeps BEST_FIT, and because
        // the frame is computed to the video's display aspect, best-fit fills that frame exactly.
        // Display aspect comes from the current video track (width/height corrected by SAR) once
        // known; 16:9 until then, recomputed on Playing/Vout events. Overlay-fullscreen keeps an
        // un-cropped best-fit (frame = window) so a portrait screen doesn't chop the sides off.
        fun applyVideoFill() {
            runCatching {
                player.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                val winW = params.width
                val winH = params.height
                if (winW <= 0 || winH <= 0) return@runCatching
                val lp: FrameLayout.LayoutParams
                if (isFullscreen) {
                    lp = FrameLayout.LayoutParams(winW, winH, Gravity.CENTER)
                } else {
                    val track = runCatching { player.currentVideoTrack }.getOrNull()
                    var videoW = track?.width ?: 0
                    var videoH = track?.height ?: 0
                    if (track != null && track.sarNum > 0 && track.sarDen > 0) {
                        videoW = videoW * track.sarNum / track.sarDen
                    }
                    if (videoW <= 0 || videoH <= 0) {
                        videoW = 16
                        videoH = 9
                    }
                    val cover = kotlin.math.max(winW.toFloat() / videoW, winH.toFloat() / videoH)
                    lp = FrameLayout.LayoutParams(
                        kotlin.math.ceil(videoW * cover).toInt(),
                        kotlin.math.ceil(videoH * cover).toInt(),
                        Gravity.CENTER,
                    )
                }
                video.layoutParams = lp
            }
        }
        // The track (real aspect ratio) only becomes known once decoding starts — recompute then.
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing, MediaPlayer.Event.Vout -> container.post { applyVideoFill() }
            }
        }
        var savedWidth = params.width
        var savedHeight = params.height
        var savedX = params.x
        var savedY = params.y
        lateinit var fullscreenButton: ImageButton

        // Close (top-end): stop and dismiss.
        val closeButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            setBackgroundColor(Color.parseColor("#66000000"))
            setColorFilter(Color.WHITE)
            setOnClickListener {
                teardown()
                stopSelf()
            }
        }
        // Round 11: controls are HIDDEN by default (so the video shows clean, like Nova) and toggled
        // by tapping the window. Collect them so they can be shown/hidden together.
        val controls = mutableListOf<View>()
        controls += closeButton
        container.addView(closeButton, FrameLayout.LayoutParams(buttonSize, buttonSize, Gravity.TOP or Gravity.END))

        // Fullscreen toggle (top-end, left of Close): grow the floating window to the whole screen
        // and back, staying an overlay.
        fullscreenButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_view)
            setBackgroundColor(Color.parseColor("#66000000"))
            setColorFilter(Color.WHITE)
            setOnClickListener {
                if (isFullscreen) {
                    params.width = savedWidth
                    params.height = savedHeight
                    params.x = savedX
                    params.y = savedY
                    isFullscreen = false
                    setImageResource(android.R.drawable.ic_menu_view)
                } else {
                    savedWidth = params.width
                    savedHeight = params.height
                    savedX = params.x
                    savedY = params.y
                    params.width = screenWidthPx
                    params.height = screenHeightPx
                    params.x = 0
                    params.y = 0
                    isFullscreen = true
                    setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                }
                runCatching { windowManager.updateViewLayout(container, params) }
                applyVideoFill()
            }
        }
        controls += fullscreenButton
        container.addView(
            fullscreenButton,
            FrameLayout.LayoutParams(buttonSize, buttonSize, Gravity.TOP or Gravity.END).apply {
                marginEnd = buttonSize + (4 * density).roundToInt()
            },
        )

        // Open-in-app (top-start): close the popup and reopen the full in-app player for this content.
        val openInAppButton = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_revert)
            setBackgroundColor(Color.parseColor("#66000000"))
            setColorFilter(Color.WHITE)
            setOnClickListener {
                val route = currentReopenRoute
                if (route != null) {
                    runCatching {
                        startActivity(
                            Intent().apply {
                                setClassName(this@IptvPlaybackService, "com.nourtube.app.MainActivity")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                putExtra(EXTRA_OPEN_IPTV_ROUTE, route)
                            },
                        )
                    }
                }
                teardown()
                stopSelf()
            }
        }
        controls += openInAppButton
        container.addView(openInAppButton, FrameLayout.LayoutParams(buttonSize, buttonSize, Gravity.TOP or Gravity.START))

        // Resize handle (bottom-end, Round 10): a BIG, visible grip — drag to shrink/grow the window
        // in place, 16:9-locked. Bigger than before (56dp, semi-transparent chip) so it's easy to grab.
        val handleSize = (56 * density).roundToInt()
        val resizeHandle = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_crop)
            setBackgroundColor(Color.parseColor("#66000000"))
            setColorFilter(Color.WHITE)
        }
        var resizeDownX = 0f
        var resizeStartWidth = 0
        resizeHandle.setOnTouchListener { _: View, event: MotionEvent ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeDownX = event.rawX
                    resizeStartWidth = params.width
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val newWidth = (resizeStartWidth + (event.rawX - resizeDownX)).roundToInt()
                        .coerceIn(minWidthPx, maxWidthPx)
                    params.width = newWidth
                    // Keep 16:9 so the video isn't distorted as it resizes.
                    params.height = (newWidth * 9f / 16f).roundToInt()
                    // Resizing takes it out of fullscreen conceptually.
                    if (isFullscreen) {
                        isFullscreen = false
                        fullscreenButton.setImageResource(android.R.drawable.ic_menu_view)
                    }
                    runCatching { windowManager.updateViewLayout(container, params) }
                    applyVideoFill()
                    true
                }
                else -> false
            }
        }
        controls += resizeHandle
        container.addView(resizeHandle, FrameLayout.LayoutParams(handleSize, handleSize, Gravity.BOTTOM or Gravity.END))

        // Controls hidden by default — clean video like Nova; a tap reveals them.
        fun setControlsVisible(visible: Boolean) {
            controls.forEach { it.visibility = if (visible) View.VISIBLE else View.GONE }
        }
        setControlsVisible(false)

        // Container touch: distinguish a TAP (toggle controls) from a DRAG (move the window). A
        // small movement threshold (touch slop) separates the two so a tap never nudges the window.
        val touchSlop = (8 * density)
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var controlsShown = false
        container.setOnTouchListener { _: View, event: MotionEvent ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    false // let taps reach the buttons when they're visible
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) moved = true
                    if (moved && !isFullscreen) {
                        params.x = startX + dx.roundToInt()
                        params.y = startY + dy.roundToInt()
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    moved
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        controlsShown = !controlsShown
                        setControlsVisible(controlsShown)
                    }
                    false
                }
                else -> false
            }
        }

        windowManager.addView(container, params)
        overlayView = container

        // TextureView for the same capture/stacking reasons as the in-app player.
        player.attachViews(video, null, false, true)
        // Initial cover sizing (16:9 assumption until the track event refines it).
        applyVideoFill()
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
            .setContentText("Playing")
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
            runCatching { player.detachViews() }
            runCatching { player.release() }
        }
        mediaPlayer = null
        // Shared engine (SharedLibVlc): deliberately NOT released — other players may be using it.
        libVLC = null
        overlayView?.let { view ->
            runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view) }
        }
        overlayView = null
        videoLayout = null
        currentReopenRoute = null
    }
}
