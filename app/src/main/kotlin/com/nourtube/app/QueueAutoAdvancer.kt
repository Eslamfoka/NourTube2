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
     * Picks the next video — the play-queue head, else (auto-queue on) the first related video that
     * isn't the one that just finished — records it into watch history, removes it from the queue if
     * it came from there, and navigates. Mirrors [PlayerLibraryBridge.advanceToNext]'s precedence,
     * but in an app-scoped coroutine with a [NonCancellable] history write so it can't be torn apart.
     * A no-op (no navigate) when there's nothing to advance to.
     */
    fun onPlaybackEnded(navigate: (Video) -> Unit) {
        val queuedNext = playQueue.items.value.firstOrNull()
        val next = queuedNext
            ?: relatedVideos.takeIf { autoQueueEnabled }?.firstOrNull { it.id != currentVideoId }
            ?: return
        scope.launch {
            withContext(NonCancellable) {
                watchHistoryRepository.record(next, System.currentTimeMillis())
            }
            if (queuedNext != null) playQueue.remove(next.id)
            // Round 24: start the next video DIRECTLY on the session (resolve its stream + playStream)
            // so it plays even when the app is backgrounded. The old path only navigated, and Compose
            // pauses recomposition in the background, so the navigation-driven playStream didn't fire
            // until the user reopened the app (the reported bug). Foreground still navigates; the
            // player screen then reattaches to this already-playing session (no double-play — see
            // PlayerViewModel.init's currentMediaId/isIdleOrEnded reattach check).
            val resolved = runCatching { streamResolver.resolveStream(next.id) }.getOrNull()
            if (resolved is AppResult.Success) {
                playerConnection.playStream(resolved.value.streamUrl, next.id, next.title, next.channelName)
            }
            navigate(next)
        }
    }
}

/** Exposes the @Singleton [QueueAutoAdvancer] to the player-route composable (Hilt can't inject a @Singleton straight into a Composable). */
@HiltViewModel
class AutoAdvanceHolderViewModel @Inject constructor(
    val autoAdvancer: QueueAutoAdvancer,
) : ViewModel()
