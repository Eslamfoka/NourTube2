package com.nourtube.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Must be registered unconditionally before the Activity reaches STARTED (the Activity Result
    // API's contract), even though it's only ever launched on API 33+ below.
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // No-op either way: granted just means PlaybackService's media-session notification
            // can show; denied means playback still works, the notification just won't appear.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        setContent {
            NourTubeApp()
        }
    }

    /**
     * `:player`'s manifest declares `POST_NOTIFICATIONS` for [PlaybackService][com.nourtube.app.player.PlaybackService]'s
     * media-session notification, but on API 33+ that declaration alone isn't enough — it also
     * requires a runtime request, or the notification silently never shows. A single ask-once
     * request at app start is sufficient here: no rationale UI or settings-redirect flow.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val alreadyGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!alreadyGranted) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
