package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** [musicResult] backs [fetchMusic] -- the only call [MusicViewModel] makes on [ContentSource]. */
    private class FakeContentSource(
        private val musicResult: AppResult<List<Video>> = AppResult.Success(emptyList()),
    ) : ContentSource {
        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = musicResult
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
    }

    private class FakeHiddenContentRepository(
        hiddenVideoIds: Set<String> = emptySet(),
        hiddenChannelIds: Set<String> = emptySet(),
    ) : HiddenContentRepository {
        private val videoIdsState = MutableStateFlow(hiddenVideoIds)
        private val channelIdsState = MutableStateFlow(hiddenChannelIds)
        override val hiddenVideoIds: Flow<Set<String>> = videoIdsState.asStateFlow()
        override val hiddenChannelIds: Flow<Set<String>> = channelIdsState.asStateFlow()
        override suspend fun hideVideo(videoId: String) {
            videoIdsState.value = videoIdsState.value + videoId
        }
        override suspend fun hideChannel(channelId: String) {
            channelIdsState.value = channelIdsState.value + channelId
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun video(id: String, channelId: String? = null) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
    )

    private fun buildViewModel(
        musicResult: AppResult<List<Video>> = AppResult.Success(emptyList()),
        hiddenVideoIds: Set<String> = emptySet(),
        hiddenChannelIds: Set<String> = emptySet(),
    ): MusicViewModel = MusicViewModel(
        contentSource = FakeContentSource(musicResult),
        hiddenContentRepository = FakeHiddenContentRepository(hiddenVideoIds, hiddenChannelIds),
    )

    @Test
    fun `music videos are populated from fetchMusic on init`() = runTest {
        val sample = listOf(video("1"), video("2"))
        val viewModel = buildViewModel(musicResult = AppResult.Success(sample))

        assertEquals(sample, viewModel.musicVideos.value)
        assertNull(viewModel.errorMessage.value)
    }

    @Test
    fun `a fetchMusic failure clears music videos and surfaces the error message`() = runTest {
        val viewModel = buildViewModel(musicResult = AppResult.Failure(AppError("network is down")))

        assertEquals(emptyList<Video>(), viewModel.musicVideos.value)
        assertEquals("network is down", viewModel.errorMessage.value)
    }

    @Test
    fun `hidden video ids are filtered out of the music section`() = runTest {
        val videos = listOf(video("keep"), video("hide-me"))
        val viewModel = buildViewModel(
            musicResult = AppResult.Success(videos),
            hiddenVideoIds = setOf("hide-me"),
        )

        assertEquals(listOf(video("keep")), viewModel.musicVideos.value)
    }

    @Test
    fun `hidden channel ids are filtered out of the music section`() = runTest {
        val videos = listOf(video("keep", channelId = "safe"), video("blocked", channelId = "blocked-channel"))
        val viewModel = buildViewModel(
            musicResult = AppResult.Success(videos),
            hiddenChannelIds = setOf("blocked-channel"),
        )

        assertEquals(listOf(video("keep", channelId = "safe")), viewModel.musicVideos.value)
    }
}
