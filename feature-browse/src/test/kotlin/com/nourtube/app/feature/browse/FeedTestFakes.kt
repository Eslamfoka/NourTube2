package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.SubscriptionsFeedStore
import com.nourtube.app.library.api.WatchedEntry
import com.nourtube.app.library.api.WatchedVideosRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * In-memory stand-ins for the two v1.11.8 stores the subscription-backed view models now read,
 * shared by [SubscriptionsViewModelTest], [BrowseViewModelTest] and [NotificationsViewModelTest].
 *
 * They mirror the real implementations' observable behaviour (newest-first, deduped by id,
 * timestamp written together with the feed) rather than stubbing it out, because the view-model
 * tests are asserting things like "a watched video leaves the feed" that only mean something if the
 * fake behaves like the store.
 */
class FakeSubscriptionsFeedStore(
    initialFeed: List<Video> = emptyList(),
    initialRefreshedAt: Long = 0L,
) : SubscriptionsFeedStore {

    private val feedState = MutableStateFlow(initialFeed)
    private val refreshedAtState = MutableStateFlow(initialRefreshedAt)

    /** How many times [save] has been called -- lets tests assert a refresh was, or was not, run. */
    var saveCount = 0
        private set

    override val feed: Flow<List<Video>> = feedState.asStateFlow()
    override val lastRefreshedAtMillis: Flow<Long> = refreshedAtState.asStateFlow()

    override suspend fun save(videos: List<Video>, nowMillis: Long) {
        saveCount++
        feedState.value = videos.distinctBy { it.id }
        refreshedAtState.value = nowMillis
    }

    override suspend fun trimToWindow(nowMillis: Long, windowMs: Long) {
        val cutoff = nowMillis - windowMs
        feedState.value = feedState.value.filter { (it.uploadedAtMillis ?: return@filter false) >= cutoff }
    }
}

class FakeWatchedVideosRepository(initial: List<WatchedEntry> = emptyList()) : WatchedVideosRepository {

    private val state = MutableStateFlow(initial)

    override val watched: Flow<List<WatchedEntry>> = state.asStateFlow()
    override val watchedIds: Flow<Set<String>> = state.map { entries -> entries.map { it.video.id }.toSet() }

    override suspend fun markWatched(video: Video, watchedAtMillis: Long) {
        state.value = listOf(WatchedEntry(video, watchedAtMillis)) + state.value.filterNot { it.video.id == video.id }
    }

    override suspend fun unmarkWatched(videoId: String) {
        state.value = state.value.filterNot { it.video.id == videoId }
    }

    override suspend fun prune(limit: Int): Int {
        val result = state.value
        if (result.size <= limit) return 0
        state.value = result.take(limit)
        return result.size - limit
    }
}
