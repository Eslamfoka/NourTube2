package com.nourtube.app.iptv

import app.cash.turbine.test
import com.nourtube.app.feature.downloads.DownloadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class IptvViewModelTest {

    private class FakeStore(initial: IptvCredentials? = null) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        var savedAccountInfo: IptvAccountInfo? = null
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
        override suspend fun saveAccountInfo(info: IptvAccountInfo) { savedAccountInfo = info }
    }

    private class FakeSource(
        val loginResult: Boolean = true,
        val categories: List<IptvCategory> = emptyList(),
        val channels: Result<List<IptvChannel>> = Result.success(emptyList()),
        val vodCats: List<IptvCategory> = emptyList(),
        val movies: Result<List<IptvMovie>> = Result.success(emptyList()),
        val account: IptvAccountInfo? = null,
    ) : IptvSource {
        override suspend fun login() = loginResult
        override suspend fun accountInfo(): IptvAccountInfo? = account
        override suspend fun liveCategories() = categories
        override suspend fun liveStreams(categoryId: String?) = channels.getOrThrow()
        override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
        override suspend fun vodCategories(): List<IptvCategory> = vodCats
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = movies.getOrThrow()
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

    /** Mirrors feature-downloads' DownloadsViewModelTest.FakeDownloadManager exactly. */
    private class FakeIptvDownloadManager : IptvDownloadManager {
        val statusFlows = mutableMapOf<UUID, MutableSharedFlow<DownloadStatus>>()
        val enqueuedRequests = mutableListOf<Pair<String, String>>()
        private var nextId = 0

        override fun enqueueDownload(url: String, title: String): UUID {
            enqueuedRequests += url to title
            val id = UUID(0L, (nextId++).toLong())
            statusFlows[id] = MutableSharedFlow(replay = 1)
            return id
        }

        override fun observeDownload(workId: UUID): Flow<DownloadStatus> = statusFlows.getValue(workId)

        suspend fun emitStatus(workId: UUID, status: DownloadStatus) {
            statusFlows.getValue(workId).emit(status)
        }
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
    fun `successful login also persists the account info (expiration + username)`() = runTest {
        val store = FakeStore()
        val source = FakeSource(loginResult = true, account = IptvAccountInfo("user", 1786579200L))
        val vm = IptvViewModel(FakeFactory(source), store)
        vm.login(server = "host:8080", username = "user", password = "pass")
        assertEquals(IptvAccountInfo("user", 1786579200L), store.savedAccountInfo)
    }

    @Test
    fun `failed login surfaces an error and saves nothing`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource(loginResult = false)), FakeStore())
        vm.login(server = "host", username = "user", password = "bad")
        assertEquals("Login failed — check the server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `https login failure falls back to http and saves the http credentials`() = runTest {
        // Real on-device finding: a valid Xtream account failed login purely because the portal is
        // HTTP-only and the user typed https://. Many portals never terminate TLS at all, so this is a
        // common trap, not a rare edge case -- retry once over http:// before surfacing an error.
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials) =
                FakeSource(loginResult = credentials.serverUrl.startsWith("http://"))
        }
        val vm = IptvViewModel(factory, FakeStore())
        vm.login(server = "https://portal.example.com", username = "user", password = "pass")

        assertEquals(IptvCredentials("http://portal.example.com", "user", "pass"), vm.credentials.value)
        assertNull(vm.loginError.value)
    }

    @Test
    fun `https login failure surfaces the error when http also fails`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource(loginResult = false)), FakeStore())
        vm.login(server = "https://portal.example.com", username = "user", password = "pass")

        assertEquals("Login failed — check the server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `login failure over http does not attempt any further fallback`() = runTest {
        var createCalls = 0
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource {
                createCalls++
                return FakeSource(loginResult = false)
            }
        }
        val vm = IptvViewModel(factory, FakeStore())
        vm.login(server = "http://portal.example.com", username = "user", password = "pass")

        assertEquals(1, createCalls)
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

    @Test
    fun `selecting the Movies tab lazily loads vod categories then movies`() = runTest {
        val source = FakeSource(
            vodCats = listOf(IptvCategory("1", "Action")),
            movies = Result.success(listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))),
        )
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        assertEquals(IptvTab.Live, vm.selectedTab.value)
        assertTrue(vm.vodCategories.value.isEmpty())

        vm.selectTab(IptvTab.Movies)

        assertEquals(IptvTab.Movies, vm.selectedTab.value)
        assertEquals(listOf(IptvCategory("1", "Action")), vm.vodCategories.value)
        assertEquals("1", vm.selectedVodCategoryId.value)
        assertEquals(
            MovieGridState.Content(listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))),
            vm.movieState.value,
        )
    }

    @Test
    fun `empty movie list produces Empty state`() = runTest {
        val source = FakeSource(vodCats = listOf(IptvCategory("1", "Action")), movies = Result.success(emptyList()))
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        vm.selectTab(IptvTab.Movies)
        assertEquals(MovieGridState.Empty, vm.movieState.value)
    }

    @Test
    fun `movie load failure produces an Error state, retry re-fetches`() = runTest {
        var attempt = 0
        val source = object : IptvSource {
            override suspend fun login() = true
            override suspend fun liveCategories() = emptyList<IptvCategory>()
            override suspend fun liveStreams(categoryId: String?) = emptyList<IptvChannel>()
            override fun liveStreamUrl(channel: IptvChannel) = ""
            override suspend fun vodCategories() = listOf(IptvCategory("1", "Action"))
            override suspend fun vodStreams(categoryId: String?): List<IptvMovie> {
                attempt++
                if (attempt == 1) throw RuntimeException("boom")
                return listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))
            }
            override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
            override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
            override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
            override fun movieUrl(movie: IptvMovie) = ""
            override fun episodeUrl(episode: IptvEpisode) = ""
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        vm.selectTab(IptvTab.Movies)
        assertTrue(vm.movieState.value is MovieGridState.Error)

        vm.retryMovies()
        assertEquals(
            MovieGridState.Content(listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))),
            vm.movieState.value,
        )
    }

    @Test
    fun `selecting a different vod category loads that category's movies`() = runTest {
        val source = object : IptvSource {
            override suspend fun login() = true
            override suspend fun liveCategories() = emptyList<IptvCategory>()
            override suspend fun liveStreams(categoryId: String?) = emptyList<IptvChannel>()
            override fun liveStreamUrl(channel: IptvChannel) = ""
            override suspend fun vodCategories() = listOf(IptvCategory("1", "Action"), IptvCategory("2", "Comedy"))
            override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = when (categoryId) {
                "1" -> listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))
                "2" -> listOf(IptvMovie("60", "Airplane", null, "2", "mp4"))
                else -> emptyList()
            }
            override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
            override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
            override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
            override fun movieUrl(movie: IptvMovie) = ""
            override fun episodeUrl(episode: IptvEpisode) = ""
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        vm.selectTab(IptvTab.Movies)
        assertEquals(
            MovieGridState.Content(listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))),
            vm.movieState.value,
        )

        vm.selectVodCategory("2")
        assertEquals(
            MovieGridState.Content(listOf(IptvMovie("60", "Airplane", null, "2", "mp4"))),
            vm.movieState.value,
        )
    }

    @Test
    fun `movies are unfiltered when no parental pin is configured`() = runTest {
        val adult = IptvMovie("51", "Adult Movie", null, "1", "mp4", isAdult = true)
        val kids = IptvMovie("50", "Kids Movie", null, "1", "mp4")
        val source = FakeSource(vodCats = listOf(IptvCategory("1", "Action")), movies = Result.success(listOf(kids, adult)))
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))

        vm.selectTab(IptvTab.Movies)

        assertEquals(MovieGridState.Content(listOf(kids, adult)), vm.movieState.value)
    }

    @Test
    fun `movies hide is_adult content once a parental pin is set, until unlocked`() = runTest {
        val adult = IptvMovie("51", "Adult Movie", null, "1", "mp4", isAdult = true)
        val kids = IptvMovie("50", "Kids Movie", null, "1", "mp4")
        val source = FakeSource(vodCats = listOf(IptvCategory("1", "Action")), movies = Result.success(listOf(kids, adult)))
        val parentalStore = InMemoryIptvParentalStore()
        parentalStore.setPin("1234")
        val vm = IptvViewModel(
            FakeFactory(source),
            FakeStore(IptvCredentials("http://h", "u", "p")),
            parentalStore = parentalStore,
        )

        vm.selectTab(IptvTab.Movies)
        assertEquals(MovieGridState.Content(listOf(kids)), vm.movieState.value)
        assertFalse(vm.isAdultContentUnlocked.value)

        vm.unlockAdultContent("1234")
        assertTrue(vm.isAdultContentUnlocked.value)
        assertEquals(MovieGridState.Content(listOf(kids, adult)), vm.movieState.value)

        vm.lockAdultContent()
        assertFalse(vm.isAdultContentUnlocked.value)
        assertEquals(MovieGridState.Content(listOf(kids)), vm.movieState.value)
    }

    @Test
    fun `unlockAdultContent rejects the wrong pin and surfaces an error`() = runTest {
        val parentalStore = InMemoryIptvParentalStore()
        parentalStore.setPin("1234")
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore(), parentalStore = parentalStore)

        vm.unlockAdultContent("0000")

        assertFalse(vm.isAdultContentUnlocked.value)
        assertEquals("Incorrect PIN", vm.parentalError.value)
    }

    @Test
    fun `clearParentalPin turns lock off and reveals adult movies again`() = runTest {
        val adult = IptvMovie("51", "Adult Movie", null, "1", "mp4", isAdult = true)
        val source = FakeSource(vodCats = listOf(IptvCategory("1", "Action")), movies = Result.success(listOf(adult)))
        val parentalStore = InMemoryIptvParentalStore()
        parentalStore.setPin("1234")
        val vm = IptvViewModel(
            FakeFactory(source),
            FakeStore(IptvCredentials("http://h", "u", "p")),
            parentalStore = parentalStore,
        )
        vm.selectTab(IptvTab.Movies)
        assertEquals(MovieGridState.Empty, vm.movieState.value)

        vm.clearParentalPin()

        assertEquals(MovieGridState.Content(listOf(adult)), vm.movieState.value)
    }

    @Test
    fun `logout re-locks adult content for the next session`() = runTest {
        val adult = IptvMovie("51", "Adult Movie", null, "1", "mp4", isAdult = true)
        val source = FakeSource(vodCats = listOf(IptvCategory("1", "Action")), movies = Result.success(listOf(adult)))
        val parentalStore = InMemoryIptvParentalStore()
        parentalStore.setPin("1234")
        val vm = IptvViewModel(
            FakeFactory(source),
            FakeStore(IptvCredentials("http://h", "u", "p")),
            parentalStore = parentalStore,
        )
        vm.unlockAdultContent("1234")
        assertTrue(vm.isAdultContentUnlocked.value)

        vm.logout()

        assertFalse(vm.isAdultContentUnlocked.value)
    }

    @Test
    fun `logout resets the vod tab and category state`() = runTest {
        val source = FakeSource(
            vodCats = listOf(IptvCategory("1", "Action")),
            movies = Result.success(listOf(IptvMovie("50", "The Odyssey", null, "1", "mp4"))),
        )
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        vm.selectTab(IptvTab.Movies)
        assertEquals(IptvTab.Movies, vm.selectedTab.value)

        vm.logout()

        assertEquals(IptvTab.Live, vm.selectedTab.value)
        assertTrue(vm.vodCategories.value.isEmpty())
        assertNull(vm.selectedVodCategoryId.value)
        assertEquals(MovieGridState.Loading, vm.movieState.value)
    }

    @Test
    fun `downloadMovie enqueues a download with the resolved movie url and tracks its status`() = runTest {
        val downloadManager = FakeIptvDownloadManager()
        val movie = IptvMovie("50", "The Odyssey", null, "1", "mp4")
        val vm = IptvViewModel(
            FakeFactory(FakeSource()),
            FakeStore(IptvCredentials("http://h", "u", "p")),
            downloadManager = downloadManager,
        )

        vm.movieDownloadStatusByMovieId.test {
            assertTrue(awaitItem().isEmpty())

            vm.downloadMovie(movie)

            val queuedMap = awaitItem()
            assertEquals(DownloadStatus.Queued, queuedMap[movie.streamId])

            val workId = downloadManager.statusFlows.keys.single()
            downloadManager.emitStatus(workId, DownloadStatus.Succeeded)

            val succeededMap = awaitItem()
            assertEquals(DownloadStatus.Succeeded, succeededMap[movie.streamId])
        }

        assertEquals("http://x/movie/u/p/50.mp4" to "The Odyssey", downloadManager.enqueuedRequests.single())
    }
}
