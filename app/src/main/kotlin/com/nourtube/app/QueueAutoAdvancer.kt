package com.nourtube.app

import androidx.lifecycle.ViewModel
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.player.PlayerConnection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Round 20: drives queue auto-advance from an APP-scoped component instead of the player composable.
 *
 * The old path fired from a [com.nourtube.app.player.PlaybackEndedGuard] listener living inside
 * `PlayerScreen`, and ran the record+navigate in [PlayerLibraryBridge]'s `viewModelScope` — both
 * scoped to the player back-stack entry. So when a video ended while the user had browsed away (the
 * mini-player is showing, the player screen disposed), nothing advanced; and an advance racing the
 * screen tear-down could be cancelled mid-way. That's the "sometimes the next video plays, sometimes
 * not" the owner reported.
 *
 * This @Singleton lives for the whole process. The player screen feeds it the current video's id +
 * related videos + auto-queue flag; the scaffold's mini-player collects
 * [com.nourtube.app.player.PlayerConnection.playbackEndedSignal] and calls [onPlaybackEnded], which
 * runs in [scope] (never cancelled by leaving the player) so the advance always completes.
 */
@Singleton
class QueueAutoAdvancer @Inject constructor(
    private val playQueue: PlayQueue,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val streamResolver: StreamResolver,
    private val playerConnection: PlayerConnection,
    private val resumePositions: com.nourtube.app.player.ResumePositionSource,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var autoQueueEnabled: Boolean = false

    @Volatile
    var currentVideoId: String? = null

    @Volatile
    var relatedVideos: List<Video> = emptyList()

    /** Updated from the player screen so an off-screen advance still knows the auto-queue context. */
    fun updateContext(currentVideoId: String?, relatedVideos: List<Video>, autoQueueEnabled: Boolean) {
        this.currentVideoId = currentVideoId
        this.relatedVideos = relatedVideos
        this.autoQueueEnabled = autoQueueEnabled
    }

    /**
     * Advances to the next PLAYABLE video, skipping any that won't resolve. Candidate order mirrors
     * [PlayerLibraryBridge.advanceToNext]'s precedence: queued items first (in order), then — only
     * when auto-queue is on — related videos (excluding the one that just finished). The first
     * candidate whose stream resolves is recorded into watch history, removed from the queue if it
     * came from there, started directly on the session, and navigated to.
     *
     * Round 25: a candidate that fails to resolve (deleted / private / age- or region-restricted —
     * e.g. YouTube's "unavailable" videos) is SKIPPED rather than navigated to. The old path always
     * navigated to whatever it picked, so an unresolvable next video dropped the raw
     * "Failed to resolve stream options for videoId=…" Error screen (the reported dead-end) and, worse,
     * left that bad item at the head of the queue so every future advance jammed on it. Now each
     * unresolvable queued item is dropped from the queue as it's skipped, and when nothing resolves we
     * simply don't navigate (no dead-end). Runs in an app-scoped coroutine with a [NonCancellable]
     * history write so the advance can't be torn apart by the player screen going away.
     */
    fun onPlaybackEnded(navigate: (Video) -> Unit) {
        // Snapshots taken up front; iterating these immutable lists stays safe while we mutate the
        // underlying queue via playQueue.remove(...) inside the loop.
        val queued = playQueue.items.value
        val related = if (autoQueueEnabled) relatedVideos.filter { it.id != currentVideoId } else emptyList()
        if (queued.isEmpty() && related.isEmpty()) return
        scope.launch {
            for (candidate in queued) {
                if (tryPlay(candidate, fromQueue = true, navigate)) return@launch
                // Resolve failed: drop the bad item so the queue doesn't stick on it, then keep going.
                playQueue.remove(candidate.id)
            }
            for (candidate in related) {
                if (tryPlay(candidate, fromQueue = false, navigate)) return@launch
            }
            // Nothing playable — leave the session stopped instead of opening a dead-end Error screen.
        }
    }

    /**
     * Resolves [candidate]'s stream and, on success, records it, removes it from the queue (when
     * [fromQueue]), starts it directly on the session (so it plays even backgrounded — Compose pauses
     * recomposition in the background, so a navigation-driven playStream wouldn't fire until reopen),
     * and navigates. Returns whether it started playing; `false` means the caller should skip it.
     */
    private suspend fun tryPlay(candidate: Video, fromQueue: Boolean, navigate: (Video) -> Unit): Boolean {
        val resolved = runCatching { streamResolver.resolveStream(candidate.id) }.getOrNull()
        if (resolved !is AppResult.Success) return false
        withContext(NonCancellable) {
            watchHistoryRepository.record(candidate, System.currentTimeMillis())
        }
        if (fromQueue) playQueue.remove(candidate.id)
        // Start where the user left this video, not at zero — an auto-advanced video can perfectly
        // well be one they part-watched before. Passing it to playStream (rather than seeking
        // after) is also what keeps the player screen's reattach path from stranding it at the
        // beginning; see PlayerConnection.playStream's doc.
        playerConnection.playStream(
            resolved.value.streamUrl,
            candidate.id,
            candidate.title,
            candidate.channelName,
            startPositionMs = resumePositions.positionFor(candidate.id),
        )
        navigate(candidate)
        return true
    }
}

/** Exposes the @Singleton [QueueAutoAdvancer] to the player-route composable (Hilt can't inject a @Singleton straight into a Composable). */
@HiltViewModel
class AutoAdvanceHolderViewModel @Inject constructor(
    val autoAdvancer: QueueAutoAdvancer,
) : ViewModel()
