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

    /**
     * Moves the queued video with [videoId] one position earlier (i.e. swaps it with its
     * predecessor), letting the user promote a video so it plays sooner. A no-op if [videoId]
     * isn't queued or is already at the front -- see [move]'s doc for the shared swap mechanics.
     */
    fun moveUp(videoId: String) {
        val index = _items.value.indexOfFirst { it.id == videoId }
        if (index <= 0) return
        move(index, index - 1)
    }

    /**
     * Moves the queued video with [videoId] one position later (i.e. swaps it with its successor),
     * letting the user demote a video so it plays later. A no-op if [videoId] isn't queued or is
     * already at the back -- see [move]'s doc for the shared swap mechanics.
     */
    fun moveDown(videoId: String) {
        val items = _items.value
        val index = items.indexOfFirst { it.id == videoId }
        if (index < 0 || index >= items.lastIndex) return
        move(index, index + 1)
    }

    /**
     * Swaps the queued videos at [fromIndex] and [toIndex] (both must be valid indices into
     * [items]; out-of-range indices are a no-op). Backs [moveUp]/[moveDown], which only ever pass
     * adjacent indices, but implemented as a general swap rather than an adjacent-only one since
     * that's no more code and keeps the door open for a future non-adjacent reorder (e.g.
     * drag-and-drop) without another StateFlow-mutation method.
     */
    fun move(fromIndex: Int, toIndex: Int) {
        val items = _items.value
        if (fromIndex == toIndex) return
        if (fromIndex !in items.indices || toIndex !in items.indices) return
        _items.value = items.toMutableList().apply {
            val moved = removeAt(fromIndex)
            add(toIndex, moved)
        }
    }

    /** Empties the queue. */
    fun clear() {
        _items.value = emptyList()
    }

    /**
     * Seeds the queue with [videos] saved from a previous app run (Round 15 — the queue used to be
     * memory-only, so an app restart silently dropped everything the user had lined up). Only fills
     * an EMPTY queue: if the user already queued something this session, their fresh choices win
     * over the restored ones.
     */
    fun restore(videos: List<Video>) {
        if (_items.value.isNotEmpty() || videos.isEmpty()) return
        _items.value = videos.distinctBy { it.id }
    }
}
