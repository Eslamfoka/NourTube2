package com.nourtube.app.startup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class StartupMessageViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()

    private fun newViewModel(policy: StartupMessagePolicy) = StartupMessageViewModel(
        PreferenceDataStoreFactory.create(
            produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
        ),
        policy,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `shouldOpenWebsite resolves null then true, then false after markOpened under ONCE policy`() = runTest {
        val viewModel = newViewModel(StartupMessagePolicy.ONCE)

        viewModel.shouldOpenWebsite.test {
            // null seed first (unresolved -- the launcher must not open on this), then the real value.
            assertEquals(null, awaitItem())
            assertEquals(true, awaitItem())

            viewModel.markOpened()

            assertEquals(false, awaitItem())
        }
    }

    @Test
    fun `shouldOpenWebsite stays true after markOpened under ALWAYS policy`() = runTest {
        val viewModel = newViewModel(StartupMessagePolicy.ALWAYS)

        viewModel.shouldOpenWebsite.test {
            assertEquals(null, awaitItem())
            assertEquals(true, awaitItem())

            // markOpened is a no-op under ALWAYS: it never persists, so nothing changes.
            viewModel.markOpened()

            expectNoEvents()
        }
    }
}
