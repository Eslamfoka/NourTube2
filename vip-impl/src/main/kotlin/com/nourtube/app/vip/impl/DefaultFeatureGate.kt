package com.nourtube.app.vip.impl

import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.FeatureGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultFeatureGate @Inject constructor(
    entitlementRepository: EntitlementRepository,
    dispatcherProvider: DispatcherProvider,
) : FeatureGate {

    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)

    private val currentEntitlement: StateFlow<Entitlement> = entitlementRepository.observe()
        .stateIn(scope, SharingStarted.Eagerly, Entitlement.free())

    override fun isUnlocked(feature: Feature): Boolean =
        feature in currentEntitlement.value.features

    override fun observeUnlocked(feature: Feature): Flow<Boolean> =
        currentEntitlement.map { feature in it.features }.distinctUntilChanged()
}
