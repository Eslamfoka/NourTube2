package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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
class SubscriptionsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Mirrors [com.nourtube.app.feature.browse.BrowseViewModelTest]'s `FakeContentSource`: a channelId with no entry fails, matching an unresolvable channel. */
    private class FakeContentSource(
        private val channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
    ) : ContentSource {
        val fetchedChannelIds = mutableListOf<String>()

        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> {
            fetchedChannelIds += channelId
            return channelResults[channelId] ?: AppResult.Failure(AppError("no fake result for $channelId"))
        }
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            AppResult.Success(emptyList())
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not used by SubscriptionsViewModel"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not used by SubscriptionsViewModel"))
    }

    private class FakeSubscriptionsRepository(
        initial: List<SubscribedChannel> = emptyList(),
    ) : SubscriptionsRepository {
        private val state = MutableStateFlow(initial)
        override val subscriptions: Flow<List<SubscribedChannel>> = state.asStateFlow()

        /** Records every [subscribeAll] call's argument list -- lets tests assert a bulk import performs exactly one batch call, not one per row. */
        val subscribeAllCalls = mutableListOf<List<SubscribedChannel>>()

        override suspend fun subscribe(channel: SubscribedChannel) {
            state.value = listOf(channel) + state.value.filterNot { it.channelId == channel.channelId }
        }
        override suspend fun subscribeAll(channels: List<SubscribedChannel>) {
            subscribeAllCalls += channels
            if (channels.isEmpty()) return
            // Mirrors SubscriptionsRepositoryImpl.subscribeAll's real semantics: dedupe the batch
            // by channelId (last occurrence wins), then merge it in front of any pre-existing
            // subscriptions the batch doesn't touch.
            val deduped = LinkedHashMap<String, SubscribedChannel>()
            channels.forEach { deduped[it.channelId] = it }
            val withoutBatch = state.value.filterNot { it.channelId in deduped.keys }
            state.value = deduped.values.toList() + withoutBatch
        }
        override suspend fun unsubscribe(channelId: String) {
            state.value = state.value.filterNot { it.channelId == channelId }
        }
        override fun isSubscribed(channelId: String): Flow<Boolean> =
            throw UnsupportedOperationException("not used by SubscriptionsViewModel")
    }

    /** Routes every [DispatcherProvider] dispatcher to a single test dispatcher, so `withContext(dispatcherProvider.io)` in [SubscriptionsViewModel.importFromTakeout] doesn't hop onto a real background thread during tests. */
    private class FakeDispatcherProvider(dispatcher: CoroutineDispatcher) : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun video(id: String, channelId: String? = null, uploadedAtMillis: Long? = null) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
        uploadedAtMillis = uploadedAtMillis,
    )

    private fun subscribedChannel(channelId: String, subscribedAtMillis: Long) =
        SubscribedChannel(channelId = channelId, name = "Name $channelId", avatarUrl = "avatar-$channelId", subscribedAtMillis = subscribedAtMillis)

    private class Harness(
        val viewModel: SubscriptionsViewModel,
        val contentSource: FakeContentSource,
        val repository: FakeSubscriptionsRepository,
        val cache: SubscriptionsFeedCache,
    )

    private fun buildViewModel(
        channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
        subscriptions: List<SubscribedChannel> = emptyList(),
        cache: SubscriptionsFeedCache = SubscriptionsFeedCache(),
        dispatcherProvider: DispatcherProvider = FakeDispatcherProvider(dispatcher),
    ): Harness {
        val contentSource = FakeContentSource(channelResults)
        val repository = FakeSubscriptionsRepository(subscriptions)
        val viewModel = SubscriptionsViewModel(
            contentSource = contentSource,
            subscriptionsRepository = repository,
            subscriptionsFeedCache = cache,
            dispatcherProvider = dispatcherProvider,
        )
        return Harness(viewModel, contentSource, repository, cache)
    }

    @Test
    fun `channels reflects the subscriptions repository's list`() = runTest {
        val subscriptions = listOf(subscribedChannel("ch1", 1000), subscribedChannel("ch2", 2000))
        val harness = buildViewModel(subscriptions = subscriptions)

        assertEquals(subscriptions, harness.viewModel.channels.value)
    }

    @Test
    fun `feed and channels are empty when there are no subscriptions`() = runTest {
        val harness = buildViewModel(subscriptions = emptyList())

        assertTrue(harness.viewModel.channels.value.isEmpty())
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())
        assertTrue(harness.contentSource.fetchedChannelIds.isEmpty())
    }

    @Test
    fun `every subscription is fetched, not just the 5 newest`() = runTest {
        // 7 subscriptions -- distinct from BrowseViewModel's Home-feed section, which caps at the
        // 5 most-recently-subscribed channels; the Subscriptions tab fetches ALL of them.
        val subscriptions = (1..7).map { subscribedChannel("ch$it", subscribedAtMillis = it.toLong()) }
        val channelResults = subscriptions.associate { sub ->
            sub.channelId to AppResult.Success(
                ChannelContent(Channel(sub.channelId, sub.name, ""), listOf(video("v-${sub.channelId}", channelId = sub.channelId, uploadedAtMillis = 1))),
            )
        }
        val harness = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        assertEquals(7, harness.contentSource.fetchedChannelIds.size)
        assertEquals(7, harness.viewModel.feedVideos.value.size)
    }

    @Test
    fun `feed takes at most 3 newest videos per channel, sorted desc with nulls last`() = runTest {
        val newest = video("newest", channelId = "ch1", uploadedAtMillis = 300)
        val middle = video("middle", channelId = "ch1", uploadedAtMillis = 200)
        val oldest = video("oldest", channelId = "ch1", uploadedAtMillis = 100)
        val noDateA = video("no-date-a", channelId = "ch1", uploadedAtMillis = null)
        val noDateB = video("no-date-b", channelId = "ch1", uploadedAtMillis = null)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(Channel("ch1", "Ch1", ""), listOf(middle, noDateA, newest, noDateB, oldest)),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )

        assertEquals(listOf(newest, middle, oldest), harness.viewModel.feedVideos.value)
    }

    @Test
    fun `feed interleaves multiple channels newest-first and caps the overall total at 50`() = runTest {
        // 20 channels x 4 videos each; per-channel cap limits each to its top 3 (60 candidates),
        // capped at 50 overall and globally re-sorted newest-first across channels.
        val subscriptions = (1..20).map { subscribedChannel("ch$it", subscribedAtMillis = (100 - it).toLong()) }
        val channelResults = subscriptions.associate { sub ->
            val n = sub.channelId.removePrefix("ch").toInt()
            val videos = (0..3).map { i -> video("v-$n-$i", channelId = sub.channelId, uploadedAtMillis = (n * 10 - i).toLong()) }
            sub.channelId to AppResult.Success(ChannelContent(Channel(sub.channelId, sub.name, ""), videos))
        }
        val harness = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        val result = harness.viewModel.feedVideos.value
        assertEquals(50, result.size)
        val expectedOrder = (20 downTo 1).flatMap { n -> (0..2).map { i -> "v-$n-$i" } }.take(50)
        assertEquals(expectedOrder, result.map { it.id })
    }

    @Test
    fun `a per-channel fetch failure is tolerated -- other channels videos still show`() = runTest {
        val okVideo = video("ok", channelId = "ch-ok", uploadedAtMillis = 100)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch-ok" to AppResult.Success(ChannelContent(Channel("ch-ok", "Ok", ""), listOf(okVideo))),
                "ch-fail" to AppResult.Failure(AppError("channel unavailable")),
            ),
            subscriptions = listOf(subscribedChannel("ch-fail", 2000), subscribedChannel("ch-ok", 1000)),
        )

        assertEquals(listOf(okVideo), harness.viewModel.feedVideos.value)
    }

    @Test
    fun `the feed's newest upload is recorded into the shared cache`() = runTest {
        val cache = SubscriptionsFeedCache()
        buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(
                        Channel("ch1", "Ch1", ""),
                        listOf(video("older", channelId = "ch1", uploadedAtMillis = 100), video("newer", channelId = "ch1", uploadedAtMillis = 900)),
                    ),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            cache = cache,
        )

        assertEquals(900L, cache.newestUploadMillis.value)
    }

    @Test
    fun `re-fetches the feed when the subscription list changes`() = runTest {
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(video("v1", channelId = "ch1", uploadedAtMillis = 1)))),
            ),
            subscriptions = emptyList(),
        )
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())

        harness.repository.subscribe(subscribedChannel("ch1", 1000))

        assertEquals(listOf("v1"), harness.viewModel.feedVideos.value.map { it.id })
        assertEquals(listOf("ch1"), harness.contentSource.fetchedChannelIds)
    }

    private fun takeoutCsv(vararg rows: Pair<String, String>): String {
        val header = "Channel Id,Channel Url,Channel Title"
        val body = rows.joinToString("\n") { (id, title) -> "$id,https://www.youtube.com/channel/$id,$title" }
        return "$header\n$body"
    }

    @Test
    fun `importFromTakeout subscribes every parsed channel and reports them all as new`() = runTest {
        val harness = buildViewModel()
        val csv = takeoutCsv("UC1" to "First Channel", "UC2" to "Second Channel")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(2), harness.viewModel.importResult.value)
        assertEquals(
            setOf("https://www.youtube.com/channel/UC1", "https://www.youtube.com/channel/UC2"),
            harness.viewModel.channels.value.map { it.channelId }.toSet(),
        )
        // One batch call, not two -- this is the O(n^2) import-cascade fix.
        assertEquals(1, harness.repository.subscribeAllCalls.size)
    }

    @Test
    fun `importFromTakeout imports 1000 rows with exactly one repository batch call`() = runTest {
        val harness = buildViewModel()
        val rows = (1..1000).map { "UC$it" to "Channel $it" }.toTypedArray()
        val csv = takeoutCsv(*rows)

        harness.viewModel.importFromTakeout(nowMillis = 1_000_000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(1000), harness.viewModel.importResult.value)
        // The whole point of subscribeAll: a 1000-row import is ONE repository write/emission,
        // not 1000 -- see the Critical finding this guards against (an O(n^2) network-fetch
        // cascade from a reactive collector re-running on every subscribe() emission).
        assertEquals(1, harness.repository.subscribeAllCalls.size)
        assertEquals(1000, harness.repository.subscribeAllCalls.single().size)
        assertEquals(1000, harness.viewModel.channels.value.size)
    }

    @Test
    fun `importFromTakeout only counts channels that weren't already subscribed`() = runTest {
        val harness = buildViewModel(
            subscriptions = listOf(subscribedChannel("https://www.youtube.com/channel/UC1", 1000)),
        )
        val csv = takeoutCsv("UC1" to "Already Subscribed", "UC2" to "Brand New")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(1), harness.viewModel.importResult.value)
        assertEquals(2, harness.viewModel.channels.value.size)
    }

    @Test
    fun `importFromTakeout dedupes repeated channel ids within the same file`() = runTest {
        val harness = buildViewModel()
        val csv = takeoutCsv("UC1" to "First Row", "UC1" to "Duplicate Row")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(1), harness.viewModel.importResult.value)
    }

    @Test
    fun `importFromTakeout reports no subscriptions found for a file with no usable rows`() = runTest {
        val harness = buildViewModel()

        harness.viewModel.importFromTakeout(nowMillis = 5000) { "not,a,takeout,file\nfoo,bar,baz".byteInputStream() }

        assertEquals(SubscriptionsImportResult.NoneFound, harness.viewModel.importResult.value)
        assertTrue(harness.viewModel.channels.value.isEmpty())
    }

    @Test
    fun `importFromTakeout reports no subscriptions found when the stream can't be opened`() = runTest {
        val harness = buildViewModel()

        harness.viewModel.importFromTakeout(nowMillis = 5000) { null }

        assertEquals(SubscriptionsImportResult.NoneFound, harness.viewModel.importResult.value)
    }

    @Test
    fun `importResultShown clears the pending import result`() = runTest {
        val harness = buildViewModel()
        harness.viewModel.importFromTakeout(nowMillis = 5000) { null }
        assertEquals(SubscriptionsImportResult.NoneFound, harness.viewModel.importResult.value)

        harness.viewModel.importResultShown()

        assertEquals(null, harness.viewModel.importResult.value)
    }

    @Test
    fun `isImporting is false before and after a completed import`() = runTest {
        val harness = buildViewModel()
        assertFalse(harness.viewModel.isImporting.value)

        harness.viewModel.importFromTakeout(nowMillis = 5000) { takeoutCsv("UC1" to "First").byteInputStream() }

        assertFalse(harness.viewModel.isImporting.value)
    }

    @Test
    fun `a second importFromTakeout call while one is still in flight is ignored`() = runTest {
        // Uses a StandardTestDispatcher (queued, not eager) instead of the class-level
        // UnconfinedTestDispatcher so the first import's launched coroutine doesn't run to
        // completion synchronously inside the first importFromTakeout(...) call -- that's what
        // lets the second call below actually race a still-in-flight first import instead of an
        // already-finished one.
        val standardDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(standardDispatcher)
        val harness = buildViewModel(dispatcherProvider = FakeDispatcherProvider(standardDispatcher))
        val csv = takeoutCsv("UC1" to "First Channel", "UC2" to "Second Channel")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }
        assertTrue(harness.viewModel.isImporting.value)

        // A second tap while the first import is still running -- must be a no-op, not a second
        // concurrent import racing the first.
        harness.viewModel.importFromTakeout(nowMillis = 6000) { csv.byteInputStream() }

        testScheduler.advanceUntilIdle()

        assertEquals(1, harness.repository.subscribeAllCalls.size)
        assertEquals(SubscriptionsImportResult.Imported(2), harness.viewModel.importResult.value)
        assertFalse(harness.viewModel.isImporting.value)
    }
}
