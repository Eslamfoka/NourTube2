package com.nourtube.app

import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide "play next" queue, GreenTuber-style: videos the user explicitly enqueues from the
 * per-video options sheet ([VideoActionsViewModel]'s `enqueue` option), played in FIFO order as
 * each currently-playing video finishes (see the player route's `onPlaybackEnded` wiring in
 * [NourTubeApp]).
 *
 * Deliberately in-memory only (not persisted like [com.nourtube.app.library.api.WatchLaterRepository]
 * -- a play queue is a session-scoped ordering concern, not a saved list), and deliberately a plain
 * `@Singleton` rather than an interface behind a repository module: it has no persistence/IO to
 * abstract, the same reasoning [com.nourtube.app.record.ScreenRecordController] uses for its own
 * process-wide `MutableStateFlow`.
 */
@Singleton
class PlayQueue @Inject constructor() {

    private val _items = MutableStateFlow<List<Video>>(emptyList())

    /** Queued videos in play order (next-up first). */
    val items: StateFlow<List<Video>> = _items.asStateFlow()

    /** Appends [video] to the end of the queue; a no-op if [video]'s id is already queued. */
    fun add(video: Video) {
        if (_items.value.any { it.id == video.id }) return
        _items.value = _items.value + video
    }

    /** Removes the queued video with [videoId], if present. */
    fun remove(videoId: String) {
        _items.value = _items.value.filterNot { it.id == videoId }
    }

    /** Removes and returns the first queued video, or `null` if the queue is empty. */
    fun popNext(): Video? {
        val next = _items.value.firstOrNull() ?: return null
        _items.value = _items.value.drop(1)
        return next
    }

    /** Empties the queue. */
    fun clear() {
        _items.value = emptyList()
    }
}
