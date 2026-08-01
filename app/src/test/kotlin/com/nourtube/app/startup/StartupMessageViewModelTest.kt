package com.nourtube.app.startup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

    /**
     * DataStore is given a scope this test OWNS, cancelled in [tearDown] — but kept on
     * [Dispatchers.IO], which is where DataStore puts itself by default.
     *
     * **Both halves matter.** Owning it closes the leak: previously each DataStore kept a
     * background coroutine alive on its own scope while [TemporaryFolder] deleted the file
     * underneath it, and the resulting IOException surfaced uncaught, failing whichever test class
     * happened to run NEXT with "There were uncaught exceptions before the test started" — a
     * failure that accused an innocent test and disappeared when run alone.
     *
     * Keeping it on IO preserves behaviour: moving it onto the unconfined test dispatcher made
     * DataStore resolve synchronously, so the deliberate `null` seed these tests assert on never
     * appeared. Cancelling here still runs before the rule deletes the folder, so the leak is
     * closed either way — the dispatcher was never the part that fixed it.
     */
    private var storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun newViewModel(policy: StartupMessagePolicy) = StartupMessageViewModel(
        PreferenceDataStoreFactory.create(
            scope = storeScope,
            produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
        ),
        policy,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        storeScope.cancel()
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
