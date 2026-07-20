package com.nourtube.app

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.WatchHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueAutoAdvancerTest {

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun video(id: String) = Video(id = id, title = "V$id", channelName = "C", thumbnailUrl = "", durationSeconds = 1)

    private class FakeHistory : WatchHistoryRepository {
        val recorded = mutableListOf<String>()
        private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        override suspend fun record(video: Video, watchedAtMillis: Long) { recorded += video.id }
        override suspend fun clear() {}
    }

    @Test
    fun `advances to the queued head, records it, removes it, and navigates`() {
        val queue = PlayQueue().apply { add(video("a")); add(video("b")) }
        val history = FakeHistory()
        val advancer = QueueAutoAdvancer(queue, history)
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("a"), navigated)
        assertEquals(listOf("a"), history.recorded)
        assertEquals(listOf("b"), queue.items.value.map { it.id })
    }

    @Test
    fun `is a no-op when the queue is empty and auto-queue is off`() {
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory())
        advancer.updateContext(currentVideoId = "x", relatedVideos = listOf(video("r")), autoQueueEnabled = false)
        var navigated = false

        advancer.onPlaybackEnded { navigated = true }

        assertTrue(!navigated)
    }

    @Test
    fun `uses a related video when the queue is empty, auto-queue is on, skipping the current one`() {
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory())
        advancer.updateContext(
            currentVideoId = "cur",
            relatedVideos = listOf(video("cur"), video("next")),
            autoQueueEnabled = true,
        )
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("next"), navigated)
    }
}
