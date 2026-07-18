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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvMultiScreenTest {

    private fun channel(id: String) = IptvChannel(id, "Ch $id", null, null)

    @Test
    fun `withChannel fills a slot and focused only lands on filled slots`() {
        var slots = MultiScreenSlots().withChannel(1, channel("a"))
        assertEquals(listOf(null, "a", null, null), slots.slots.map { it?.streamId })

        slots = slots.focused(1)
        assertEquals(1, slots.focusedIndex)
        // Focusing an empty slot is a no-op.
        assertEquals(1, slots.focused(2).focusedIndex)
    }

    @Test
    fun `removing the focused slot moves focus to the first remaining channel`() {
        val slots = MultiScreenSlots()
            .withChannel(0, channel("a"))
            .withChannel(2, channel("b"))
            .focused(0)
            .without(0)
        assertNull(slots.slots[0])
        assertEquals(2, slots.focusedIndex)
        // Removing the last channel falls back to slot 0.
        assertEquals(0, slots.without(2).focusedIndex)
    }

    @Test
    fun `out-of-range indices are no-ops`() {
        val slots = MultiScreenSlots().withChannel(7, channel("a")).without(-1).focused(9)
        assertEquals(MultiScreenSlots(), slots)
    }

    // --- ViewModel ---

    private class FakeStore(initial: IptvCredentials? = IptvCredentials("http://x", "u", "p")) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource : IptvSource {
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
            listOf(IptvChannel("1", "One", null, null))
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = ""
        override fun episodeUrl(episode: IptvEpisode) = ""
    }

    private fun vm(store: FakeStore = FakeStore()): IptvMultiScreenViewModel {
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource = FakeSource()
        }
        return IptvMultiScreenViewModel(IptvCatalogRepository(factory, store), store)
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `assign fills the slot, focuses it, and remove clears it`() = runTest {
        val viewModel = vm()
        viewModel.assign(2, channel("x"))
        assertEquals("x", viewModel.slots.value.slots[2]?.streamId)
        assertEquals(2, viewModel.slots.value.focusedIndex)
        viewModel.remove(2)
        assertNull(viewModel.slots.value.slots[2])
    }

    @Test
    fun `picker loads the live list and streamUrl needs credentials`() = runTest {
        val viewModel = vm()
        assertEquals(listOf("1"), viewModel.pickerChannels.value.map { it.streamId })
        assertEquals("http://x/live/u/p/9.ts", viewModel.streamUrl(channel("9")))

        val loggedOut = vm(FakeStore(initial = null))
        assertNull(loggedOut.streamUrl(channel("9")))
    }
}
