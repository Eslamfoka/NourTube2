package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/** Series list flow (IptvViewModel) + series detail (IptvSeriesDetailViewModel) coverage. */
@OptIn(ExperimentalCoroutinesApi::class)
class IptvSeriesFlowTest {

    private val creds = IptvCredentials("http://h", "u", "p")

    private class FakeStore(initial: IptvCredentials?) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    /** Base fake returning empty for everything; override just what a test needs. */
    private open class BaseSource : IptvSource {
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> = emptyList()
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = listOf(IptvCategory("9", "Drama"))
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = ""
        override fun episodeUrl(episode: IptvEpisode) = ""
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
    fun `selecting the Series tab loads its categories and series (Content)`() = runTest {
        val series = listOf(IptvSeries("373992", "Slow Horses", "http://c.jpg", null, "9"))
        val source = object : BaseSource() {
            override suspend fun seriesList(categoryId: String?) = series
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(creds))
        vm.selectTab(IptvTab.Series)
        assertEquals(SeriesGridState.Content(series), vm.seriesState.value)
        assertEquals("9", vm.selectedSeriesCategoryId.value)
    }

    @Test
    fun `empty series list yields Empty`() = runTest {
        val vm = IptvViewModel(FakeFactory(BaseSource()), FakeStore(creds))
        vm.selectTab(IptvTab.Series)
        assertEquals(SeriesGridState.Empty, vm.seriesState.value)
    }

    @Test
    fun `series load failure yields Error, retry re-fetches`() = runTest {
        var attempt = 0
        val ok = listOf(IptvSeries("1", "S", null, null, "9"))
        val source = object : BaseSource() {
            override suspend fun seriesList(categoryId: String?): List<IptvSeries> {
                attempt++
                if (attempt == 1) throw RuntimeException("boom")
                return ok
            }
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(creds))
        vm.selectTab(IptvTab.Series)
        assertTrue(vm.seriesState.value is SeriesGridState.Error)
        vm.retrySeries()
        assertEquals(SeriesGridState.Content(ok), vm.seriesState.value)
    }

    @Test
    fun `series detail loads seasons and defaults to the first season`() = runTest {
        val info = IptvSeriesInfo(
            seasons = listOf(
                IptvSeason("1", "Season 1", 2),
                IptvSeason("2", "Season 2", 3),
            ),
            episodesBySeason = mapOf(
                "1" to listOf(IptvEpisode("917338", 1, "S01E01", "1", "m3u8")),
                "2" to listOf(IptvEpisode("917400", 1, "S02E01", "2", "m3u8")),
            ),
        )
        val source = object : BaseSource() {
            override suspend fun seriesInfo(seriesId: String) = info
        }
        val handle = SavedStateHandle(mapOf("seriesId" to "373992", "name" to "Slow Horses"))
        val vm = IptvSeriesDetailViewModel(FakeFactory(source), FakeStore(creds), handle)

        assertEquals("Slow Horses", vm.seriesName)
        assertEquals(SeriesDetailState.Content(info), vm.detailState.value)
        assertEquals("1", vm.selectedSeasonNumber.value)

        vm.selectSeason("2")
        assertEquals("2", vm.selectedSeasonNumber.value)
    }

    @Test
    fun `series detail with no seasons yields Error`() = runTest {
        val handle = SavedStateHandle(mapOf("seriesId" to "x", "name" to "Empty+Show"))
        val vm = IptvSeriesDetailViewModel(FakeFactory(BaseSource()), FakeStore(creds), handle)
        assertTrue(vm.detailState.value is SeriesDetailState.Error)
        // name read raw (Navigation already decodes) — literal '+' preserved.
        assertEquals("Empty+Show", vm.seriesName)
    }

    @Test
    fun `downloadEpisode enqueues a download with the resolved episode url and tracks its status`() = runTest {
        val episode = IptvEpisode("917338", 1, "S01E01", "1", "m3u8")
        val source = object : BaseSource() {
            override fun episodeUrl(episode: IptvEpisode) = "http://x/series/u/p/${episode.id}.${episode.containerExtension}"
        }
        val downloadManager = FakeIptvDownloadManager()
        val handle = SavedStateHandle(mapOf("seriesId" to "373992", "name" to "Slow Horses"))
        val vm = IptvSeriesDetailViewModel(FakeFactory(source), FakeStore(creds), handle, downloadManager)

        vm.episodeDownloadStatusByEpisodeId.test {
            assertTrue(awaitItem().isEmpty())

            vm.downloadEpisode(episode)

            val queuedMap = awaitItem()
            assertEquals(DownloadStatus.Queued, queuedMap[episode.id])

            val workId = downloadManager.statusFlows.keys.single()
            downloadManager.emitStatus(workId, DownloadStatus.Succeeded)

            val succeededMap = awaitItem()
            assertEquals(DownloadStatus.Succeeded, succeededMap[episode.id])
        }

        // Redesign T9: the download title is "SeriesName EpisodeTitle" so the file identifies the show.
        assertEquals("http://x/series/u/p/917338.m3u8" to "Slow Horses S01E01", downloadManager.enqueuedRequests.single())
    }
}
