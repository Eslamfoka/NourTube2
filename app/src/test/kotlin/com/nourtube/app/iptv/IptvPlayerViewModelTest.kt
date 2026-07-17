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
    fun `rebuilds the ts url from persisted creds and reads the already-decoded title as-is`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("streamId" to "42", "title" to "CNN HD"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("CNN HD", vm.title)
        vm.streamUrl.test {
            assertEquals("http://host:8080/live/user/pass/42.ts", awaitItem())
        }
    }

    @Test
    fun `does not double-decode a title containing a literal plus`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("streamId" to "42", "title" to "Fox+ Movies"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("Fox+ Movies", vm.title)
    }
}
