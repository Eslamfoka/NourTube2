package com.nourtube.app

import app.cash.turbine.test
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.record.ScreenRecordController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerLibraryBridgeTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeWatchHistoryRepository : WatchHistoryRepository {
        private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        val recordCalls = mutableListOf<Pair<Video, Long>>()

        override suspend fun record(video: Video, watchedAtMillis: Long) {
            recordCalls += video to watchedAtMillis
            state.value = listOf(HistoryEntry(video, watchedAtMillis)) + state.value.filterNot { it.video.id == video.id }
        }

        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    private class FakeVideoListRepository : WatchLaterRepository, LikedVideosRepository {
        private val state = MutableStateFlow<List<Video>>(emptyList())
        override val videos: Flow<List<Video>> = state.asStateFlow()
        val addCalls = mutableListOf<Video>()
        val removeCalls = mutableListOf<String>()

        override suspend fun add(video: Video) {
            addCalls += video
            if (state.value.none { it.id == video.id }) state.value = listOf(video) + state.value
        }

        override suspend fun remove(videoId: String) {
            removeCalls += videoId
            state.value = state.value.filterNot { it.id == videoId }
        }

        override fun contains(videoId: String): Flow<Boolean> = state.map { list -> list.any { it.id == videoId } }
    }

    private lateinit var watchHistoryRepository: FakeWatchHistoryRepository
    private lateinit var likedVideosRepository: FakeVideoListRepository
    private lateinit var watchLaterRepository: FakeVideoListRepository
    private lateinit var screenRecordController: ScreenRecordController

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        watchHistoryRepository = FakeWatchHistoryRepository()
        likedVideosRepository = FakeVideoListRepository()
        watchLaterRepository = FakeVideoListRepository()
        screenRecordController = ScreenRecordController()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun newBridge() = PlayerLibraryBridge(
        watchHistoryRepository = watchHistoryRepository,
        likedVideosRepository = likedVideosRepository,
        watchLaterRepository = watchLaterRepository,
        screenRecordController = screenRecordController,
    )

    // ---- onVideoOpened / watch history ----

    @Test
    fun `onVideoOpened records history using videoId as the title when none is given`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1")

        val recorded = watchHistoryRepository.recordCalls.single().first
        assertEquals("v1", recorded.id)
        assertEquals("v1", recorded.title)
    }

    @Test
    fun `onVideoOpened records history using the given title when one is provided`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1", "Real Title")

        val recorded = watchHistoryRepository.recordCalls.single().first
        assertEquals("v1", recorded.id)
        assertEquals("Real Title", recorded.title)
    }

    @Test
    fun `calling onVideoOpened again with a resolved title re-records without duplicating`() = runTest {
        val bridge = newBridge()

        bridge.onVideoOpened("v1")
        bridge.onVideoOpened("v1", "Real Title")

        assertEquals(2, watchHistoryRepository.recordCalls.size)
        assertEquals("v1", watchHistoryRepository.recordCalls[0].first.title)
        assertEquals("Real Title", watchHistoryRepository.recordCalls[1].first.title)
        // The fake mirrors WatchHistoryRepositoryImpl's real de-dupe-by-id behavior: a single
        // entry survives, carrying the upgraded title.
        val entries = watchHistoryRepository.history.first()
        assertEquals(1, entries.size)
        assertEquals("Real Title", entries.single().video.title)
    }

    // ---- isLiked / toggleLike ----

    @Test
    fun `isLiked is false before any video is opened`() = runTest {
        val bridge = newBridge()

        bridge.isLiked.test {
            assertFalse(awaitItem())
        }
    }

    @Test
    fun `isLiked reflects the liked-videos repository for the current video`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")

        bridge.isLiked.test {
            assertFalse(awaitItem())

            bridge.toggleLike()

            assertTrue(awaitItem())
        }
        assertEquals(listOf("v1"), likedVideosRepository.addCalls.map { it.id })
    }

    @Test
    fun `toggleLike removes when already liked`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")
        bridge.toggleLike()

        bridge.toggleLike()

        assertEquals(listOf("v1"), likedVideosRepository.removeCalls)
    }

    @Test
    fun `toggleLike is a no-op when no video has been opened`() = runTest {
        val bridge = newBridge()

        bridge.toggleLike()

        assertTrue(likedVideosRepository.addCalls.isEmpty())
        assertTrue(likedVideosRepository.removeCalls.isEmpty())
    }

    // ---- isInWatchLater / toggleWatchLater ----

    @Test
    fun `isInWatchLater reflects the watch-later repository for the current video`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v2")

        bridge.isInWatchLater.test {
            assertFalse(awaitItem())

            bridge.toggleWatchLater()

            assertTrue(awaitItem())
        }
        assertEquals(listOf("v2"), watchLaterRepository.addCalls.map { it.id })
    }

    @Test
    fun `toggleWatchLater removes when already saved`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v2")
        bridge.toggleWatchLater()

        bridge.toggleWatchLater()

        assertEquals(listOf("v2"), watchLaterRepository.removeCalls)
    }

    @Test
    fun `switching to a different video resets isLiked and isInWatchLater to the new video's state`() = runTest {
        val bridge = newBridge()
        bridge.onVideoOpened("v1")
        bridge.toggleLike()
        bridge.toggleWatchLater()
        assertTrue(bridge.isLiked.value)
        assertTrue(bridge.isInWatchLater.value)

        bridge.onVideoOpened("v2")

        assertFalse(bridge.isLiked.value)
        assertFalse(bridge.isInWatchLater.value)
    }

    // ---- isRecording ----

    @Test
    fun `isRecording mirrors the screen record controller`() = runTest {
        val bridge = newBridge()

        bridge.isRecording.test {
            assertFalse(awaitItem())

            screenRecordController.isRecording.value = true

            assertTrue(awaitItem())
        }
    }
}
