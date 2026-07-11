package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /**
     * Delegates `search`/`searchSuggestions` to caller-supplied suspend lambdas so tests can
     * control when they resolve.
     */
    private class FakeContentSource(
        private val onSearch: suspend (String) -> AppResult<List<Video>> = { AppResult.Success(emptyList()) },
        private val onSuggestions: suspend (String) -> AppResult<List<String>> = { AppResult.Success(emptyList()) },
    ) : ContentSource {
        var searchCallCount = 0
            private set
        var suggestionsCallCount = 0
            private set

        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> {
            searchCallCount++
            return onSearch(query)
        }
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            AppResult.Failure(AppError("not supported in this fake"))
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> {
            suggestionsCallCount++
            return onSuggestions(query)
        }
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not supported in this fake"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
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
    fun `initial state is Idle with an empty query and no suggestions`() = runTest {
        val viewModel = SearchViewModel(FakeContentSource())

        assertEquals("", viewModel.query.value)
        assertEquals(SearchUiState.Idle, viewModel.results.value)
        assertEquals(emptyList<String>(), viewModel.suggestions.value)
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

    @Test
    fun `onQueryChange does not fetch suggestions until the 300ms debounce elapses`() = runTest {
        val source = FakeContentSource(onSuggestions = { AppResult.Success(listOf("cats near me")) })
        val viewModel = SearchViewModel(source)

        viewModel.onQueryChange("cats")
        advanceTimeBy(299)
        runCurrent()
        assertEquals(0, source.suggestionsCallCount)
        assertEquals(emptyList<String>(), viewModel.suggestions.value)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, source.suggestionsCallCount)
        assertEquals(listOf("cats near me"), viewModel.suggestions.value)
    }

    @Test
    fun `onQueryChange with a blank query clears suggestions immediately without a network call`() = runTest {
        val source = FakeContentSource()
        val viewModel = SearchViewModel(source)
        viewModel.onQueryChange("cats")

        viewModel.onQueryChange("   ")

        assertEquals(emptyList<String>(), viewModel.suggestions.value)
        advanceTimeBy(500)
        runCurrent()
        assertEquals(0, source.suggestionsCallCount)
    }

    @Test
    fun `a suggestions failure degrades to an empty list rather than an error state`() = runTest {
        val source = FakeContentSource(onSuggestions = { AppResult.Failure(AppError("suggestions down")) })
        val viewModel = SearchViewModel(source)

        viewModel.onQueryChange("cats")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(emptyList<String>(), viewModel.suggestions.value)
    }

    @Test
    fun `a newer keystroke cancels a slower in-flight suggestions fetch so its result cannot overwrite the newer one`() = runTest {
        val firstCallStarted = CompletableDeferred<Unit>()
        var callCount = 0
        val source = FakeContentSource(onSuggestions = {
            callCount++
            if (callCount == 1) {
                // First call: hangs until the test releases it, simulating a slow request.
                firstCallStarted.await()
                AppResult.Success(listOf("slow suggestion"))
            } else {
                // Second call: resolves immediately, simulating a faster, more recent request.
                AppResult.Success(listOf("fast suggestion"))
            }
        })
        val viewModel = SearchViewModel(source)

        viewModel.onQueryChange("slow query")
        advanceTimeBy(300)
        runCurrent()

        viewModel.onQueryChange("fast query")
        advanceTimeBy(300)
        runCurrent()

        assertEquals(listOf("fast suggestion"), viewModel.suggestions.value)

        // Letting the slow first request finish must NOT clobber the newer result.
        firstCallStarted.complete(Unit)
        runCurrent()

        assertEquals(listOf("fast suggestion"), viewModel.suggestions.value)
    }

    @Test
    fun `onSuggestionClick sets the query, clears suggestions, and runs a search`() = runTest {
        val sample = listOf(Video("1", "Cats compilation", "Channel", "", 100))
        val source = FakeContentSource(
            onSearch = { AppResult.Success(sample) },
            onSuggestions = { AppResult.Success(listOf("cats near me")) },
        )
        val viewModel = SearchViewModel(source)
        viewModel.onQueryChange("cat")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("cats near me"), viewModel.suggestions.value)

        viewModel.onSuggestionClick("cats near me")

        assertEquals("cats near me", viewModel.query.value)
        assertEquals(emptyList<String>(), viewModel.suggestions.value)
        assertEquals(SearchUiState.Success(sample), viewModel.results.value)
        assertEquals(1, source.searchCallCount)
    }

    @Test
    fun `search clears any pending suggestions`() = runTest {
        val source = FakeContentSource(onSuggestions = { AppResult.Success(listOf("cats near me")) })
        val viewModel = SearchViewModel(source)
        viewModel.onQueryChange("cats")
        advanceTimeBy(300)
        runCurrent()
        assertEquals(listOf("cats near me"), viewModel.suggestions.value)

        viewModel.search()

        assertEquals(emptyList<String>(), viewModel.suggestions.value)
    }
}
