package com.nourtube.app.iptv

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Singleton

/** What the floating window needs to keep playing the IPTV content that was on the in-app player. */
data class IptvPipContent(
    val streamUrl: String,
    val title: String,
    val reopenRoute: String,
)

/**
 * Process-wide holder for "the IPTV content currently on the in-app player" (Round 11
 * Picture-in-Picture). The IPTV player route sets this while it's on screen and clears it when it
 * leaves normally; [com.nourtube.app.MainActivity.onUserLeaveHint] reads it to auto-start the
 * floating window when the user presses Home / switches apps, so playback follows the user out of
 * the app like a PiP. A `@Singleton` plain holder (no persistence/IO), the same pattern
 * [com.nourtube.app.record.ScreenRecordController] / [com.nourtube.app.PlayQueue] use.
 */
@Singleton
class IptvPipController @Inject constructor() {
    @Volatile
    var current: IptvPipContent? = null
        private set

    /** True while the IPTV in-app player is on screen with resolvable content. */
    val isActive: Boolean get() = current != null

    fun set(content: IptvPipContent) { current = content }

    fun clear() { current = null }
}

/** Exposes [IptvPipController] to the IPTV player route composable (Hilt can't inject a @Singleton straight into a Composable). */
@HiltViewModel
class IptvPipViewModel @Inject constructor(val pipController: IptvPipController) : ViewModel()

/**
 * Starts the floating IPTV window for [content] if the "draw over other apps" permission is granted
 * (Round 11 PiP). Returns true if it launched. Safe no-op without permission — the caller then just
 * leaves the player normally.
 */
fun startIptvPipIfPossible(context: Context, content: IptvPipContent): Boolean {
    if (!Settings.canDrawOverlays(context)) return false
    ContextCompat.startForegroundService(
        context,
        Intent(context, IptvPlaybackService::class.java).apply {
            action = ACTION_IPTV_PLAY_POPUP
            putExtra(EXTRA_IPTV_STREAM_URL, content.streamUrl)
            putExtra(EXTRA_IPTV_TITLE, content.title)
            putExtra(EXTRA_IPTV_REOPEN_ROUTE, content.reopenRoute)
        },
    )
    return true
}
