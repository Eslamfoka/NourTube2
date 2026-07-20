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
        val advancer = QueueAutoAdvancer(queue, history, FakeStreamResolver(), conn)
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
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory(), FakeStreamResolver(), FakeConn())
        advancer.updateContext(currentVideoId = "x", relatedVideos = listOf(video("r")), autoQueueEnabled = false)
        var navigated = false

        advancer.onPlaybackEnded { navigated = true }

        assertTrue(!navigated)
    }

    @Test
    fun `uses a related video when the queue is empty, auto-queue is on, skipping the current one`() {
        val advancer = QueueAutoAdvancer(PlayQueue(), FakeHistory(), FakeStreamResolver(), FakeConn())
        advancer.updateContext(
            currentVideoId = "cur",
            relatedVideos = listOf(video("cur"), video("next")),
            autoQueueEnabled = true,
        )
        val navigated = mutableListOf<String>()

        advancer.onPlaybackEnded { navigated += it.id }

        assertEquals(listOf("next"), navigated)
    }

    private class FakeStreamResolver : StreamResolver {
        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> =
            AppResult.Success(Stream(videoId, "https://stream/$videoId.mp4", "video/mp4", audioOnly))
        override suspend fun resolveOptions(videoId: String): AppResult<StreamOptions> =
            AppResult.Failure(AppError("not needed in tests"))
    }

    /** Minimal PlayerConnection fake that only records the last playStream call. */
    private class FakeConn : PlayerConnection {
        var lastPlayedVideoId: String? = null
        override val isPlaying = kotlinx.coroutines.flow.MutableStateFlow(false)
        override val isConnected = kotlinx.coroutines.flow.MutableStateFlow(true)
        override val nowPlaying = kotlinx.coroutines.flow.MutableStateFlow<NowPlaying?>(null)
        override val player: Player? = null
        override suspend fun connect() = Unit
        override fun playStream(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>) {
            lastPlayedVideoId = videoId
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
