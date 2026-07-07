package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Delegates `search` to a caller-supplied suspend lambda so tests can control when it resolves. */
    private class FakeContentSource(
        private val onSearch: suspend (String) -> AppResult<List<Video>> = { AppResult.Success(emptyList()) },
    ) : ContentSource {
        var searchCallCount = 0
            private set

        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> {
            searchCallCount++
            return onSearch(query)
        }
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            AppResult.Failure(AppError("not supported in this fake"))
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
    fun `initial state is Idle with an empty query`() = runTest {
        val viewModel = SearchViewModel(FakeContentSource())

        assertEquals("", viewModel.query.value)
        assertEquals(SearchUiState.Idle, viewModel.results.value)
    }

    @Test
    fun `onQueryChange updates the query without triggering a search`() = runTest {
        val source = FakeContentSource()
        val viewModel = SearchViewModel(source)

        viewModel.onQueryChange("cats")

        assertEquals("cats", viewModel.query.value)
        assertEquals(SearchUiState.Idle, viewModel.results.value)
        assertEquals(0, source.searchCallCount)
    }

    @Test
    fun `search with a blank query resets to Idle and never calls the source`() = runTest {
        val source = FakeContentSource()
        val viewModel = SearchViewModel(source)
        viewModel.onQueryChange("   ")

        viewModel.search()

        assertEquals(SearchUiState.Idle, viewModel.results.value)
        assertEquals(0, source.searchCallCount)
    }

    @Test
    fun `search shows Loading while the fetch is in flight, then Success on completion`() = runTest {
        val deferred = CompletableDeferred<AppResult<List<Video>>>()
        val viewModel = SearchViewModel(FakeContentSource(onSearch = { deferred.await() }))
        viewModel.onQueryChange("cats")

        viewModel.search()
        assertEquals(SearchUiState.Loading, viewModel.results.value)

        val sample = listOf(Video("1", "Cats compilation", "Channel", "", 100))
        deferred.complete(AppResult.Success(sample))

        assertEquals(SearchUiState.Success(sample), viewModel.results.value)
    }

    @Test
    fun `a search failure surfaces the error message`() = runTest {
        val viewModel = SearchViewModel(FakeContentSource(onSearch = { AppResult.Failure(AppError("network is down")) }))
        viewModel.onQueryChange("cats")

        viewModel.search()

        assertEquals(SearchUiState.Error("network is down"), viewModel.results.value)
    }

    @Test
    fun `a second search cancels a slower in-flight first search so its result cannot overwrite the newer one`() = runTest {
        val firstCallStarted = CompletableDeferred<Unit>()
        var callCount = 0
        val resultA = listOf(Video("a", "Result A", "Channel", "", 100))
        val resultB = listOf(Video("b", "Result B", "Channel", "", 200))
        val source = FakeContentSource(onSearch = {
            callCount++
            if (callCount == 1) {
                // First call: hangs until the test releases it, simulating a slow request.
                firstCallStarted.await()
                AppResult.Success(resultA)
            } else {
                // Second call: resolves immediately, simulating a faster, more recent request.
                AppResult.Success(resultB)
            }
        })
        val viewModel = SearchViewModel(source)

        viewModel.onQueryChange("slow query")
        viewModel.search()

        viewModel.onQueryChange("fast query")
        viewModel.search()

        assertEquals(SearchUiState.Success(resultB), viewModel.results.value)

        // Letting the slow first request finish must NOT clobber the newer result.
        firstCallStarted.complete(Unit)

        assertEquals(SearchUiState.Success(resultB), viewModel.results.value)
    }

    @Test
    fun `search trims surrounding whitespace before calling the source`() = runTest {
        var receivedQuery: String? = null
        val viewModel = SearchViewModel(
            FakeContentSource(onSearch = { query ->
                receivedQuery = query
                AppResult.Success(emptyList())
            }),
        )
        viewModel.onQueryChange("  cats  ")

        viewModel.search()

        assertEquals("cats", receivedQuery)
        assertFalse(viewModel.results.value is SearchUiState.Error)
    }
}
