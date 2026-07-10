package com.nourtube.app.record

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.nourtube.app.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Intent action requesting that a new screen recording start, given the extras below. */
const val ACTION_START_SCREEN_RECORD = "com.nourtube.app.record.action.START"

/** Intent action requesting that the in-progress screen recording stop. */
const val ACTION_STOP_SCREEN_RECORD = "com.nourtube.app.record.action.STOP"

/** `Int` extra carrying [Activity.RESULT_OK]/the result code from the system's capture-consent dialog. */
const val EXTRA_SCREEN_RECORD_RESULT_CODE = "resultCode"

/** `Intent` extra carrying the consent [Intent] returned by `MediaProjectionManager.createScreenCaptureIntent()`. */
const val EXTRA_SCREEN_RECORD_DATA = "data"

private const val NOTIFICATION_CHANNEL_ID = "screen_record"
private const val NOTIFICATION_ID = 4201
private const val VIRTUAL_DISPLAY_NAME = "NourTubeScreenRecord"
private const val RECORDINGS_SUBDIRECTORY = "NourTube"
private const val VIDEO_FRAME_RATE = 30
private const val VIDEO_BITRATE_BPS = 8_000_000

/**
 * Builds the display filename for a screen recording, mirroring
 * `ScreenshotSaver.screenshotFileName`'s style but with no video title to fold in (a screen
 * recording isn't tied to a single video) -- just a fixed prefix plus the capture timestamp so
 * repeated recordings don't collide.
 *
 * Extracted as a pure function so it's unit-testable without touching MediaStore or any Android
 * runtime API, the same discipline `screenshotFileName`/`downloadFileName`/`clipFileName` follow
 * elsewhere in this codebase.
 */
fun screenRecordingFileName(timestampMillis: Long): String = "NourTube_$timestampMillis.mp4"

/**
 * Records the device screen to an H.264/MP4 file via [MediaProjection] + [MediaRecorder], saving
 * the result into the shared Movies/NourTube directory through [MediaStore] -- the video-sibling
 * of `ScreenshotSaver`'s Pictures/NourTube and `ClipExporter`'s Movies/NourTubeClips.
 *
 * Video-only by design: [MediaRecorder.VideoSource.SURFACE] with no audio source, so no
 * `RECORD_AUDIO` permission is required this round (see the feature report).
 *
 * Started via [ACTION_START_SCREEN_RECORD] with the consent [Intent] + result code from
 * `MediaProjectionManager.createScreenCaptureIntent()`'s `ActivityResult`, obtained app-side in
 * `NourTubeApp.kt` (this service intentionally has no UI/navigation concerns of its own). Stopped
 * via [ACTION_STOP_SCREEN_RECORD], sent from the same "Record screen" button once recording is
 * already in progress, or internally when the system revokes capture consent
 * ([MediaProjection.Callback.onStop]).
 *
 * [MediaStore] writes require scoped storage (API 29+) -- the same floor `ScreenshotSaver` /
 * `ClipExporter` / `DownloadWorker` already enforce elsewhere in this codebase. Devices below that
 * floor are treated as unsupported for this feature.
 */
@AndroidEntryPoint
class ScreenRecordService : Service() {

    @Inject
    lateinit var controller: ScreenRecordController

    private var mediaRecorder: MediaRecorder? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var outputParcelFileDescriptor: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SCREEN_RECORD -> {
                releaseRecording()
                stopSelf()
            }
            else -> beginRecording(intent)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseRecording()
        super.onDestroy()
    }

    /**
     * [startForeground] must be called within Android's foreground-service start window
     * regardless of whether the extras below turn out to be usable, so it happens first and
     * unconditionally -- matching the requirement that a `mediaProjection`-typed foreground
     * service be running *before* [MediaProjectionManager.getMediaProjection] is called at all.
     *
     * Guarded against a second [ACTION_START_SCREEN_RECORD] arriving while [mediaRecorder] is
     * already set -- without this, a double-start would overwrite [mediaRecorder]/
     * [mediaProjection]/[virtualDisplay]/[outputParcelFileDescriptor] without releasing the first
     * set, leaking all four and abandoning the first [MediaStore] row stuck at `IS_PENDING = 1`
     * forever. Same double-start bug class this codebase already fixed app-side for the "Download
     * full video" button (commit `1eeb9a2`); here it's guarded service-side instead, since this is
     * the authoritative point where the leak would actually happen.
     */
    private fun beginRecording(intent: Intent?) {
        startForegroundNotification()

        if (mediaRecorder != null) {
            // A recording is already active -- ignore this second START intent and leave it
            // running untouched, rather than tearing it down or overwriting its resources.
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            stopUnstarted()
            return
        }

        val resultCode = intent?.getIntExtra(EXTRA_SCREEN_RECORD_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_SCREEN_RECORD_DATA, Intent::class.java) }
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopUnstarted()
            return
        }

        val started = runCatching { startCapture(resultCode, data) }.isSuccess
        if (!started) {
            releaseRecording()
            stopSelf()
        }
    }

    private fun stopUnstarted() {
        controller.isRecording.value = false
        stopSelf()
    }

    private fun startForegroundNotification() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(NOTIFICATION_CHANNEL_ID, "Screen recording", NotificationManager.IMPORTANCE_LOW),
        )
        val notification: Notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Recording screen")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * Sets up [MediaRecorder] + [MediaProjection] + [VirtualDisplay] and starts writing frames to
     * a newly inserted, `IS_PENDING` [MediaStore] entry. Any failure partway through propagates up
     * to [beginRecording]'s `runCatching`, which then runs [releaseRecording] to unwind whatever
     * was already set up (matching [ScreenshotSaver]'s "wrap the whole risky sequence, clean up on
     * any failure" discipline).
     */
    private fun startCapture(resultCode: Int, data: Intent) {
        val resolver = contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, screenRecordingFileName(System.currentTimeMillis()))
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$RECORDINGS_SUBDIRECTORY")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: error("MediaStore insert failed")
        outputUri = uri

        val pfd = resolver.openFileDescriptor(uri, "rw") ?: run {
            resolver.delete(uri, null, null)
            outputUri = null
            error("Unable to open an output file descriptor for $uri")
        }
        outputParcelFileDescriptor = pfd

        // getRealMetrics is deprecated in favor of WindowMetrics (API 30+), but this app's minSdk
        // is 26 and getRealMetrics remains fully functional through the current compileSdk (34) --
        // simpler than branching on SDK_INT for a value only used to size the virtual display.
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)

        val recorder = MediaRecorder().apply {
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setVideoSize(metrics.widthPixels, metrics.heightPixels)
            setVideoFrameRate(VIDEO_FRAME_RATE)
            setVideoEncodingBitRate(VIDEO_BITRATE_BPS)
            setOutputFile(pfd.fileDescriptor)
            prepare()
        }
        mediaRecorder = recorder

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val projection = projectionManager.getMediaProjection(resultCode, data)
        // Must be registered before createVirtualDisplay below -- required on API 34+.
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    releaseRecording()
                    stopSelf()
                }
            },
            Handler(Looper.getMainLooper()),
        )
        mediaProjection = projection

        virtualDisplay = projection.createVirtualDisplay(
            VIRTUAL_DISPLAY_NAME,
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            recorder.surface,
            null,
            null,
        )

        recorder.start()
        controller.isRecording.value = true
    }

    /**
     * Tears down whatever subset of [mediaRecorder]/[mediaProjection]/[virtualDisplay]/
     * [outputParcelFileDescriptor] is currently set, and resolves the pending [MediaStore] entry:
     * marks it complete (`IS_PENDING = 0`) if [MediaRecorder.stop] succeeded, or deletes it if the
     * recording was too short to produce a valid file ([MediaRecorder.stop] throws
     * [RuntimeException] in that case) or never started. Idempotent -- safe to call from
     * [onDestroy] even when no recording is active.
     */
    private fun releaseRecording() {
        val recorder = mediaRecorder
        val stoppedCleanly = if (recorder != null) {
            val stopped = try {
                recorder.stop()
                true
            } catch (e: RuntimeException) {
                // Thrown when stop() is called before any frames were written -- too short a
                // recording to produce a valid file.
                false
            }
            runCatching { recorder.release() }
            stopped
        } else {
            false
        }
        mediaRecorder = null

        virtualDisplay?.release()
        virtualDisplay = null

        mediaProjection?.stop()
        mediaProjection = null

        runCatching { outputParcelFileDescriptor?.close() }
        outputParcelFileDescriptor = null

        outputUri?.let { uri ->
            if (stoppedCleanly) {
                val doneValues = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                runCatching { contentResolver.update(uri, doneValues, null, null) }
            } else {
                runCatching { contentResolver.delete(uri, null, null) }
            }
        }
        outputUri = null

        controller.isRecording.value = false
    }
}
