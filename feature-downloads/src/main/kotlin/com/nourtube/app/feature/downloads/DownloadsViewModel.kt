package com.nourtube.app.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Feature
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    featureGate: FeatureGate,
) : ViewModel() {

    val downloadsUnlocked: StateFlow<Boolean> = featureGate.observeUnlocked(Feature.DOWNLOADS)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), featureGate.isUnlocked(Feature.DOWNLOADS))
}
