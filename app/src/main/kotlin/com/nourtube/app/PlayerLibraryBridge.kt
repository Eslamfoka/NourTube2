package com.nourtube.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.record.ScreenRecordController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Bridges the Player screen's library actions (watch-history recording, like, watch later, screen
 * recording) to `:library-api`'s repositories and [ScreenRecordController], without giving
 * `:player` a dependency on `:library-api` -- the same isolation [PlayerDownloadBridge] maintains
 * for `:feature-downloads`. This ViewModel lives in `:app` -- the composition root -- so
 * [com.nourtube.app.player.PlayerScreen]'s new `onToggleLike`/`onToggleWatchLater`/
 * `onToggleScreenRecord` callbacks and `isLiked`/`isInWatchLater`/`isRecording` params can be wired
 * to real repository calls in `NourTubeApp.kt`'s player route while the player module itself stays
 * ignorant of how any of it actually happens.
 *
 * Closes a gap left by `VideoActionsViewModel.recordAndPlay`: that path only records watch history
 * when a video is opened via the per-video options sheet's "Play" action (the one call site that
 * already holds a full [Video]). Direct `VideoCard` taps navigate straight to the player with only
 * a `videoId`, and never recorded a history entry at all -- [onVideoOpened], called once per player
 * screen open regardless of how the user got there, closes that gap.
 */
@HiltViewModel
class PlayerLibraryBridge @Inject constructor(
    private val watchHistoryRepository: WatchHistoryRepository,
    private val likedVideosRepository: LikedVideosRepository,
    private val watchLaterRepository: WatchLaterRepository,
    screenRecordController: ScreenRecordController,
) : ViewModel() {

    private val _currentVideo = MutableStateFlow<Video?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val isLiked: StateFlow<Boolean> = _currentVideo
        .flatMapLatest { video -> video?.let { likedVideosRepository.contains(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val isInWatchLater: StateFlow<Boolean> = _currentVideo
        .flatMapLatest { video -> video?.let { watchLaterRepository.contains(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Mirrors [ScreenRecordController.isRecording] -- drives [com.nourtube.app.player.PlayerScreen]'s "Record screen" button state. */
    val isRecording: StateFlow<Boolean> = screenRecordController.isRecording

    /**
     * Records watch history for [videoId], called once from `NourTubeApp.kt`'s player route on
     * every player open -- direct `VideoCard` taps and the options-sheet "Play" action alike, since
     * both land here regardless of which path navigated to the player.
     *
     * [title] is `null` in every real call site today: the player's own data path
     * ([com.nourtube.app.player.PlayerViewModel]/`StreamResolver`/`Stream`) never resolves a video
     * title -- `PlayerConnection.playStream` is itself called with `videoId` standing in for the
     * title, the same honest placeholder [com.nourtube.app.player.ScreenshotSaver]'s filename and
     * `PlayerDownloadBridge`'s enqueue call already use. When [title] is `null` the history entry
     * is recorded with `title = videoId`, exactly like those other call sites.
     *
     * The parameter still exists, rather than being dropped, so this stays correct for a future
     * data path that *does* resolve a real title after the initial open: calling this again with
     * the same [videoId] and the resolved [title] safely *upgrades* the entry in place --
     * [WatchHistoryRepository.record] moves the matching entry to the front and replaces it rather
     * than duplicating it -- instead of leaving `title = videoId` stuck in history forever.
     *
     * Other [Video] fields use defaults ("" / `null`): the player state has nothing else to offer
     * either, for the same reason.
     */
    fun onVideoOpened(videoId: String, title: String? = null) {
        val video = Video(
            id = videoId,
            title = title ?: videoId,
            channelName = "",
            thumbnailUrl = "",
            durationSeconds = 0,
        )
        _currentVideo.value = video
        viewModelScope.launch {
            watchHistoryRepository.record(video, System.currentTimeMillis())
        }
    }

    /** Toggles like status for the currently open video ([onVideoOpened]'s most recent call); a no-op if none is open. */
    fun toggleLike() {
        val video = _currentVideo.value ?: return
        val shouldRemove = isLiked.value
        viewModelScope.launch {
            if (shouldRemove) likedVideosRepository.remove(video.id) else likedVideosRepository.add(video)
        }
    }

    /** Toggles Watch Later status for the currently open video; a no-op if none is open. */
    fun toggleWatchLater() {
        val video = _currentVideo.value ?: return
        val shouldRemove = isInWatchLater.value
        viewModelScope.launch {
            if (shouldRemove) watchLaterRepository.remove(video.id) else watchLaterRepository.add(video)
        }
    }
}
