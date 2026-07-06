package com.nourtube.app

import androidx.lifecycle.ViewModel
import com.nourtube.app.feature.downloads.DownloadManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Bridges the Player screen's "download full video" action to `:feature-downloads`'
 * [DownloadManager], without giving `:player` a dependency on `:feature-downloads` (the two
 * modules are deliberately isolated from each other). This ViewModel lives in `:app` — the
 * composition root, which already depends on both modules — so [PlayerScreen]'s
 * `onDownloadFullVideo` callback can be wired to a real download enqueue call in `NourTubeApp.kt`
 * while [com.nourtube.app.player.PlayerViewModel] itself stays ignorant of how the download
 * actually happens.
 *
 * Fire-and-forget by design: the enqueued job runs for real via WorkManager and completes
 * independent of this ViewModel's lifecycle, but its progress is intentionally not surfaced back
 * here or into the Downloads tab. The Downloads tab's own `DownloadsViewModel` only tracks jobs it
 * personally enqueued (keyed by its in-memory `downloadStatusKey` map), so a job started from the
 * Player screen won't show a live progress row there this session — see the feature report for why
 * that's an accepted, deliberate limitation rather than an oversight.
 */
@HiltViewModel
class PlayerDownloadBridge @Inject constructor(
    private val downloadManager: DownloadManager,
) : ViewModel() {

    fun downloadFullVideo(videoId: String, videoTitle: String) {
        downloadManager.enqueueDownload(videoId, videoTitle, audioOnly = false)
    }
}
