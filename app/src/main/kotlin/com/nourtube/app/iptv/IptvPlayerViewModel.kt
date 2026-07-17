package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Backs the dedicated libVLC IPTV player (Phase 1). It does not hold the native player (that lives in
 * the composable, tied to composition) — it only rebuilds the channel's `.ts` stream URL from the
 * persisted credentials + the `streamId` nav arg, so the full URL never has to be passed through the
 * navigation route.
 */
@HiltViewModel
class IptvPlayerViewModel @Inject constructor(
    credentialStore: IptvCredentialStore,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val streamId: String = checkNotNull(savedStateHandle["streamId"]) { "streamId nav arg missing" }

    // AndroidX Navigation already URI-decodes route args before they reach SavedStateHandle
    // (see ChannelViewModel), so decoding again would corrupt a title with a literal '+' and
    // throw on a literal '%'. Read it as-is.
    val title: String = savedStateHandle["title"] ?: ""

    /** The playable `.ts` URL, or null until (or unless) credentials are available. */
    val streamUrl: StateFlow<String?> = credentialStore.credentials
        .map { creds -> creds?.let { xtreamLiveStreamUrl(it, streamId) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
