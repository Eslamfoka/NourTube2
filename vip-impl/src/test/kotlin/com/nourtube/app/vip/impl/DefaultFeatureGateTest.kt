package com.nourtube.app.vip.impl

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.EntitlementRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultFeatureGateTest {

    private class FakeEntitlementRepository(initial: Entitlement) : EntitlementRepository {
        val state = MutableStateFlow(initial)
        override fun observe(): Flow<Entitlement> = state
        override suspend fun refresh(): AppResult<Unit> = AppResult.Success(Unit)
    }

    private class TestDispatchers(dispatcher: CoroutineDispatcher) : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
    }

    @Test
    fun `isUnlocked reflects the current entitlement synchronously`() = runTest {
        val repository = FakeEntitlementRepository(Entitlement.free())
        val gate = DefaultFeatureGate(repository, TestDispatchers(UnconfinedTestDispatcher(testScheduler)))

        assertFalse(gate.isUnlocked(Feature.DOWNLOADS))

        repository.state.value = Entitlement.free().copy(features = setOf(Feature.DOWNLOADS))

        assertTrue(gate.isUnlocked(Feature.DOWNLOADS))
    }
}
