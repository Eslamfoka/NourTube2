package com.nourtube.app

import androidx.media3.common.Player
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.player.NowPlaying
import com.nourtube.app.player.NoOpResumePositionSource
import com.nourtube.app.player.PlayerConnection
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
        val conn = FakeConn()
        val advancer = QueueAutoAdvancer(queue, history, FakeStreamResolver(), conn, NoOpResumePositionSource)
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("a"), navigated)
        assertEquals(listOf("a"), history.recorded)
        assertEquals(listOf("b"), queue.items.value.map { it.id })
        // Round 24: playback also starts directly on the session (so it works backgrounded).
        assertEquals("a", conn.lastPlayedVideoId)
    }

    @Test
    fun `is a no-op when the queue is empty and auto-queue is off`() {
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory(), FakeStreamResolver(), FakeConn(), NoOpResumePositionSource)
        advancer.updateContext(currentVideoId = "x", relatedVideos = listOf(video("r")), autoQueueEnabled = false)
        var navigated = false

        advancer.onPlaybackEnded { navigated = true }

        assertTrue(!navigated)
    }

    @Test
    fun `uses a related video when the queue is empty, auto-queue is on, skipping the current one`() {
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory(), FakeStreamResolver(), FakeConn(), NoOpResumePositionSource)
        advancer.updateContext(
            currentVideoId = "cur",
            relatedVideos = listOf(video("cur"), video("next")),
            autoQueueEnabled = true,
        )
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("next"), navigated)
    }

    @Test
    fun `skips an unresolvable queued head and advances to the next playable item`() {
        // "bad" is a deleted/private/region-locked video that fails to resolve; the queue must not
        // jam on it or navigate to a dead-end -- it skips to the next playable item.
        val queue = PlayQueue().apply { add(video("bad")); add(video("good")) }
        val history = FakeHistory()
        val conn = FakeConn()
        val advancer = QueueAutoAdvancer(queue, history, FakeStreamResolver(failIds = setOf("bad")), conn, NoOpResumePositionSource)
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("good"), navigated)
        assertEquals("good", conn.lastPlayedVideoId)
        // Only the one that actually played is recorded to history; the skipped bad one is not.
        assertEquals(listOf("good"), history.recorded)
        // Both leave the queue: "bad" skipped-and-dropped, "good" consumed.
        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `does not navigate to a dead-end when no queued item resolves`() {
        val queue = PlayQueue().apply { add(video("bad1")); add(video("bad2")) }
        val conn = FakeConn()
        val advancer = QueueAutoAdvancer(queue, FakeHistory(), FakeStreamResolver(failIds = setOf("bad1", "bad2")), conn, NoOpResumePositionSource)
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertTrue(navigated.isEmpty())
        assertEquals(null, conn.lastPlayedVideoId)
        // Every unresolvable item is skipped out of the queue rather than left to jam it.
        assertTrue(queue.items.value.isEmpty())
    }

    @Test
    fun `skips an unresolvable related video and advances to the next playable related`() {
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory(), FakeStreamResolver(failIds = setOf("badrel")), FakeConn(), NoOpResumePositionSource)
        advancer.updateContext(
            currentVideoId = "cur",
            relatedVideos = listOf(video("cur"), video("badrel"), video("goodrel")),
            autoQueueEnabled = true,
        )
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("goodrel"), navigated)
    }

    private class FakeStreamResolver(private val failIds: Set<String> = emptySet()) : StreamResolver {
        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            if (videoId in failIds) {
                AppResult.Failure(AppError("unresolvable videoId=$videoId"))
            } else {
                AppResult.Success(Stream(videoId, "https://stream/$videoId.mp4", "video/mp4", audioOnly))
            }
        override suspend fun resolveOptions(videoId: String): AppResult<StreamOptions> =
            AppResult.Failure(AppError("not needed in tests"))
    }

    /** Minimal PlayerConnection fake that only records the last playStream call. */
    private class FakeConn : PlayerConnection {
        var lastPlayedVideoId: String? = null
        var lastStartPositionMs: Long = -1L
        override val isPlaying = kotlinx.coroutines.flow.MutableStateFlow(false)
        override val isConnected = kotlinx.coroutines.flow.MutableStateFlow(true)
        override val nowPlaying = kotlinx.coroutines.flow.MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null
        override suspend fun connect() = Unit
        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>, startPositionMs: Long) {
            lastPlayedVideoId = videoId
            lastStartPositionMs = startPositionMs
        }
        override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun selectSubtitle(languageCode: String?) = Unit
        override fun pause() = Unit
        override fun play() = Unit
        override fun stop() = Unit
        override fun setRepeatMode(enabled: Boolean) = Unit
        override fun setVolume(volume: Float) = Unit
        override fun setVideoTrackDisabled(disabled: Boolean) = Unit
        override fun currentMediaId(): String? = null
        override fun isIdleOrEnded(): Boolean = true
        override fun getVolume(): Float = 1f
        override fun isVideoTrackDisabled(): Boolean = false
        override fun getPlaybackSpeed(): Float = 1f
    }
}
