package com.nourtube.app.player

import androidx.lifecycle.SavedStateHandle
import androidx.media3.common.Player
import app.cash.turbine.test
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.Stream
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val sampleStream = Stream(
        videoId = "big-buck-bunny",
        streamUrl = "https://example.com/BigBuckBunny.mp4",
        mimeType = "video/mp4",
        isAudioOnly = false,
    )

    /** Resolves only once [complete] is called, so tests can observe the Loading state deterministically. */
    private class DeferredStreamResolver : StreamResolver {
        val resultDeferred = CompletableDeferred<AppResult<Stream>>()
        var requestedVideoId: String? = null

        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> {
            requestedVideoId = videoId
            return resultDeferred.await()
        }
    }

    private class ImmediateStreamResolver(private val result: AppResult<Stream>) : StreamResolver {
        var requestedVideoId: String? = null

        override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> {
            requestedVideoId = videoId
            return result
        }
    }

    private class FakePlayerConnection : PlayerConnection {
        override val isPlaying = MutableStateFlow(false)
        override val player: Player? = null
        var connectCalled = false
        var playedUrl: String? = null
        var playedTitle: String? = null

        override suspend fun connect() {
            connectCalled = true
        }

        override fun playStream(streamUrl: String, title: String) {
            playedUrl = streamUrl
            playedTitle = title
        }

        override fun pause() = Unit
    }

    /** Simulates the real [PlayerConnection.connect] throwing, e.g. a MediaController session-connect failure. */
    private class ThrowingConnectPlayerConnection : PlayerConnection {
        override val isPlaying = MutableStateFlow(false)
        override val player: Player? = null

        override suspend fun connect() {
            throw SecurityException("session connect failed")
        }

        override fun playStream(streamUrl: String, title: String) = Unit
        override fun pause() = Unit
    }

    private class FakeFeatureGate(private val unlocked: Boolean) : FeatureGate {
        override fun isUnlocked(feature: Feature): Boolean = unlocked
        override fun observeUnlocked(feature: Feature): Flow<Boolean> = MutableStateFlow(unlocked)
    }

    private fun newViewModel(
        videoId: String = "big-buck-bunny",
        streamResolver: StreamResolver,
        playerConnection: PlayerConnection = FakePlayerConnection(),
        featureGate: FeatureGate = FakeFeatureGate(unlocked = false),
    ) = PlayerViewModel(
        savedStateHandle = SavedStateHandle(mapOf("videoId" to videoId)),
        streamResolver = streamResolver,
        playerConnection = playerConnection,
        featureGate = featureGate,
    )

    @Test
    fun `uiState starts Loading then becomes Ready once the stream resolves`() = runTest {
        val streamResolver = DeferredStreamResolver()
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.uiState.test {
            assertEquals(PlayerUiState.Loading, awaitItem())

            streamResolver.resultDeferred.complete(AppResult.Success(sampleStream))

            assertEquals(PlayerUiState.Ready, awaitItem())
        }

        assertEquals("big-buck-bunny", streamResolver.requestedVideoId)
        assertTrue(playerConnection.connectCalled)
        assertEquals(sampleStream.streamUrl, playerConnection.playedUrl)
        assertEquals("big-buck-bunny", playerConnection.playedTitle)
    }

    @Test
    fun `uiState becomes Error when the stream resolver fails`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Failure(AppError("no sample stream")))
        val playerConnection = FakePlayerConnection()
        val viewModel = newViewModel(
            videoId = "unknown-id",
            streamResolver = streamResolver,
            playerConnection = playerConnection,
        )

        viewModel.uiState.test {
            assertEquals(PlayerUiState.Error("no sample stream"), awaitItem())
        }

        assertNull(playerConnection.playedUrl)
    }

    @Test
    fun `uiState becomes Error instead of crashing when playerConnection connect throws`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleStream))
        val playerConnection = ThrowingConnectPlayerConnection()
        val viewModel = newViewModel(streamResolver = streamResolver, playerConnection = playerConnection)

        viewModel.uiState.test {
            val state = awaitItem()
            assertTrue(state is PlayerUiState.Error)
        }
    }

    @Test
    fun `isBackgroundPlaybackUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleStream))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isBackgroundPlaybackUnlocked.test {
            assertTrue(awaitItem())
        }
    }

    @Test
    fun `isDownloadsUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleStream))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isDownloadsUnlocked.test {
            assertTrue(awaitItem())
        }
    }

    @Test
    fun `isScreenRecordUnlocked reflects the feature gate`() = runTest {
        val streamResolver = ImmediateStreamResolver(AppResult.Success(sampleStream))
        val viewModel = newViewModel(
            streamResolver = streamResolver,
            featureGate = FakeFeatureGate(unlocked = true),
        )

        viewModel.isScreenRecordUnlocked.test {
            assertTrue(awaitItem())
        }
    }
}
