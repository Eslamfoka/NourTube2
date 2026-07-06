package com.nourtube.app.feature.downloads

import app.cash.turbine.test
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.FeatureGate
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
class DownloadsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeFeatureGate : FeatureGate {
        val unlockedState = MutableStateFlow(false)
        override fun isUnlocked(feature: Feature): Boolean = unlockedState.value
        override fun observeUnlocked(feature: Feature): Flow<Boolean> = unlockedState
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `downloadsUnlocked reflects the feature gate and updates live`() = runTest {
        val gate = FakeFeatureGate()
        val viewModel = DownloadsViewModel(gate)

        viewModel.downloadsUnlocked.test {
            assertEquals(false, awaitItem())

            gate.unlockedState.value = true

            assertEquals(true, awaitItem())
        }
    }
}
