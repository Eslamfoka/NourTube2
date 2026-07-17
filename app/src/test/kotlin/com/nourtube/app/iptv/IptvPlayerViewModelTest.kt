package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvPlayerViewModelTest {

    private class FakeStore(initial: IptvCredentials?) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `live kind rebuilds the ts url from persisted creds and reads the already-decoded title as-is`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "live", "id" to "42", "ext" to "ts", "title" to "CNN HD"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("CNN HD", vm.title)
        vm.streamUrl.test {
            assertEquals("http://host:8080/live/user/pass/42.ts", awaitItem())
        }
    }

    @Test
    fun `movie kind rebuilds the movie url with its container extension`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "movie", "id" to "535660", "ext" to "mp4", "title" to "Some Movie"))
        val vm = IptvPlayerViewModel(store, handle)

        vm.streamUrl.test {
            assertEquals("http://host:8080/movie/user/pass/535660.mp4", awaitItem())
        }
    }

    @Test
    fun `series kind rebuilds the episode url with its container extension`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "series", "id" to "917338", "ext" to "m3u8", "title" to "Some Episode"))
        val vm = IptvPlayerViewModel(store, handle)

        vm.streamUrl.test {
            assertEquals("http://host:8080/series/user/pass/917338.m3u8", awaitItem())
        }
    }

    @Test
    fun `does not double-decode a title containing a literal plus`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "live", "id" to "42", "ext" to "ts", "title" to "Fox+ Movies"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("Fox+ Movies", vm.title)
    }
}
