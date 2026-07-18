package com.nourtube.app.iptv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Builds a live stream URL from persisted credentials for the Live screen's mini preview (Round 11). */
@HiltViewModel
class IptvLivePreviewViewModel @Inject constructor(
    credentialStore: IptvCredentialStore,
) : ViewModel() {

    private val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun streamUrlFor(streamId: String): String? =
        credentials.value?.let { xtreamLiveStreamUrl(it, streamId) }
}
