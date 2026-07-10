package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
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
    }

    private class FakeSubscriptionsRepository(
        initial: List<SubscribedChannel> = emptyList(),
    ) : SubscriptionsRepository {
        private val state = MutableStateFlow(initial)
        override val subscriptions: Flow<List<SubscribedChannel>> = state.asStateFlow()
        override suspend fun subscribe(channel: SubscribedChannel) {
            state.value = listOf(channel) + state.value.filterNot { it.channelId == channel.channelId }
        }
        override suspend fun unsubscribe(channelId: String) {
            state.value = state.value.filterNot { it.channelId == channelId }
        }
        override fun isSubscribed(channelId: String): Flow<Boolean> =
            throw UnsupportedOperationException("not used by SubscriptionsViewModel")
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
    ): Harness {
        val contentSource = FakeContentSource(channelResults)
        val repository = FakeSubscriptionsRepository(subscriptions)
        val viewModel = SubscriptionsViewModel(
            contentSource = contentSource,
            subscriptionsRepository = repository,
            subscriptionsFeedCache = cache,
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
}
