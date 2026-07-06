package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BrowseViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeContentSource(private val videos: List<Video>) : ContentSource {
        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(videos)
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `videos are populated from fetchHome on init`() = runTest {
        val sample = listOf(Video("1", "Sample", "Channel", "", 100))
        val viewModel = BrowseViewModel(FakeContentSource(sample))

        assertEquals(sample, viewModel.videos.value)
    }
}
