package com.nourtube.app.startup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import kotlinx.coroutines.CoroutineExceptionHandler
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
     * The scope DataStore runs on: owned by this test, cancelled in [tearDown], on
     * [Dispatchers.IO] (where DataStore puts itself by default), **and carrying an exception
     * handler**.
     *
     * All three parts earn their place, and the third was learned the hard way:
     *
     * - **Owned + cancelled**, so it doesn't outlive the test.
     * - **On IO**, because moving it to the unconfined test dispatcher made DataStore resolve
     *   synchronously and skip the deliberate `null` seed these tests assert on.
     * - **With a handler**, because cancelling does not *await* anything. [TemporaryFolder] deletes
     *   the file while a DataStore write may still be in flight; that write then fails with an
     *   IOException which — with no handler — reaches the global uncaught handler and fails
     *   whichever `runTest` starts next with "There were uncaught exceptions before the test
     *   started", accusing an innocent test.
     *
     * Swallowing here is correct rather than a cover-up: the scope is this test's own, and the
     * exception is a direct consequence of the fixture tearing its file down. It hides nothing
     * about production behaviour.
     */
    private fun newStoreScope() = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> },
    )

    private var storeScope = newStoreScope()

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
        storeScope = newStoreScope()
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
