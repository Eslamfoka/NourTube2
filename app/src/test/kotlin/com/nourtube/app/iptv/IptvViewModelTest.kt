package com.nourtube.app.iptv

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
class IptvViewModelTest {

    private class FakeStore(initial: IptvCredentials? = null) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(
        val loginResult: Boolean = true,
        val categories: List<IptvCategory> = emptyList(),
        val channels: Result<List<IptvChannel>> = Result.success(emptyList()),
    ) : IptvSource {
        override suspend fun login() = loginResult
        override suspend fun liveCategories() = categories
        override suspend fun liveStreams(categoryId: String?) = channels.getOrThrow()
        override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = "http://x/movie/u/p/${movie.streamId}.${movie.containerExtension}"
        override fun episodeUrl(episode: IptvEpisode) =
            "http://x/series/u/p/${episode.id}.${episode.containerExtension}"
    }

    private class FakeFactory(private val source: IptvSource) : IptvSourceFactory {
        override fun create(credentials: IptvCredentials) = source
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `login rejects blank input without hitting the source`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore())
        vm.login(server = "  ", username = "", password = "")
        assertEquals("Enter your server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `login with a blank password is rejected client-side`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore())
        vm.login(server = "host:8080", username = "user", password = "")
        assertEquals("Enter your server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `successful login saves credentials and loads categories then channels`() = runTest {
        val source = FakeSource(
            loginResult = true,
            categories = listOf(IptvCategory("1", "News")),
            channels = Result.success(listOf(IptvChannel("10", "CNN", null, "1"))),
        )
        val vm = IptvViewModel(FakeFactory(source), FakeStore())
        vm.login(server = "host:8080", username = "user", password = "pass")

        assertEquals(IptvCredentials("http://host:8080", "user", "pass"), vm.credentials.value)
        assertEquals(listOf(IptvCategory("1", "News")), vm.categories.value)
        assertEquals("1", vm.selectedCategoryId.value)
        assertEquals(IptvListState.Content(listOf(IptvChannel("10", "CNN", null, "1"))), vm.channelState.value)
    }

    @Test
    fun `failed login surfaces an error and saves nothing`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource(loginResult = false)), FakeStore())
        vm.login(server = "host", username = "user", password = "bad")
        assertEquals("Login failed — check the server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `channel load failure produces an Error state, retry re-fetches`() = runTest {
        var attempt = 0
        val source = object : IptvSource {
            override suspend fun login() = true
            override suspend fun liveCategories() = listOf(IptvCategory("1", "News"))
            override suspend fun liveStreams(categoryId: String?): List<IptvChannel> {
                attempt++
                if (attempt == 1) throw RuntimeException("boom")
                return listOf(IptvChannel("10", "CNN", null, "1"))
            }
            override fun liveStreamUrl(channel: IptvChannel) = ""
            override suspend fun vodCategories(): List<IptvCategory> = emptyList()
            override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
            override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
            override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
            override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
            override fun movieUrl(movie: IptvMovie) = ""
            override fun episodeUrl(episode: IptvEpisode) = ""
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        assertTrue(vm.channelState.value is IptvListState.Error)

        vm.retryChannels()
        assertEquals(IptvListState.Content(listOf(IptvChannel("10", "CNN", null, "1"))), vm.channelState.value)
    }

    @Test
    fun `empty channel list produces Empty state`() = runTest {
        val source = FakeSource(categories = listOf(IptvCategory("1", "News")), channels = Result.success(emptyList()))
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        assertEquals(IptvListState.Empty, vm.channelState.value)
    }

    @Test
    fun `selecting a different category loads that category's channels`() = runTest {
        val source = object : IptvSource {
            override suspend fun login() = true
            override suspend fun liveCategories() = listOf(IptvCategory("1", "News"), IptvCategory("2", "Sports"))
            override suspend fun liveStreams(categoryId: String?): List<IptvChannel> = when (categoryId) {
                "1" -> listOf(IptvChannel("10", "CNN", null, "1"))
                "2" -> listOf(IptvChannel("20", "ESPN", null, "2"))
                else -> emptyList()
            }
            override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
            override suspend fun vodCategories(): List<IptvCategory> = emptyList()
            override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
            override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
            override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
            override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
            override fun movieUrl(movie: IptvMovie) = ""
            override fun episodeUrl(episode: IptvEpisode) = ""
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        assertEquals(IptvListState.Content(listOf(IptvChannel("10", "CNN", null, "1"))), vm.channelState.value)

        vm.selectCategory("2")
        assertEquals(IptvListState.Content(listOf(IptvChannel("20", "ESPN", null, "2"))), vm.channelState.value)
    }

    @Test
    fun `logout clears credentials and resets state`() = runTest {
        val source = FakeSource(categories = listOf(IptvCategory("1", "News")))
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        vm.logout()
        assertNull(vm.credentials.value)
        assertTrue(vm.categories.value.isEmpty())
        assertNull(vm.selectedCategoryId.value)
    }
}
