package com.nourtube.app.browser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.record.ScreenRecordController
import com.nourtube.app.vpn.VPN_COUNTRIES
import com.nourtube.app.vpn.VpnCountry
import com.nourtube.app.vpn.VpnManager
import com.nourtube.app.vpn.VpnStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Default landing page for the External Browser tab. */
const val BROWSER_HOME_URL = "https://www.google.com"

/**
 * Backs the External Browser tab (Part B). Holds the address-bar text, the URL the WebView should
 * load (only bumped on an explicit submit, so it never fights the WebView's own link navigation),
 * and the [DetectedVideo] classification of whatever page is currently shown -- which the UI uses to
 * offer "Open in NourTube". Pure/no-network: detection is [detectVideo]; extraction/playback happen
 * downstream (B3).
 */
@HiltViewModel
class BrowserViewModel @Inject constructor(
    private val vpnManager: VpnManager,
    private val historyStore: BrowserHistoryStore,
    private val externalVideoRegistry: ExternalVideoRegistry,
    screenRecordController: ScreenRecordController,
) : ViewModel() {

    /**
     * Registers a raw video [url] grabbed from the current page and returns the synthetic id to open
     * in the player (raw-URL player path). The player then gets full features off that URL -- play,
     * download, clip, screenshot, enqueue -- via the normal StreamResolver flow (see
     * [ExternalVideoRegistry]).
     */
    fun registerExternal(url: String, title: String): String = externalVideoRegistry.register(url, title)

    /** Persisted browsing history (newest first), for the address bar's history dropdown. */
    val history: StateFlow<List<BrowserHistoryEntry>> = historyStore.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Whether a screen recording is in progress -- lets the browser's record button capture ANY
     * on-screen web video (the universal fallback for sites NourTube can't extract). Mirrors the
     * same shared [ScreenRecordController] the player's "Record screen" button uses; the consent +
     * start/stop plumbing lives in the screen (it needs an Activity), same split as the player route.
     */
    val isScreenRecording: StateFlow<Boolean> = screenRecordController.isRecording

    /** VPN on/off + connected country for the tab's VPN control (B4). */
    val vpnStatus: StateFlow<VpnStatus> = vpnManager.status

    private val _selectedVpnCountry = MutableStateFlow(VPN_COUNTRIES.first()) // Egypt
    /** The country shown in the picker, tracked even while the VPN is off. */
    val selectedVpnCountry: StateFlow<VpnCountry> = _selectedVpnCountry.asStateFlow()

    /** Toggle the VPN: connect to the selected country, or disconnect (scaffold -- see VpnManager). */
    fun onVpnEnabledChanged(enabled: Boolean) {
        if (enabled) vpnManager.connect(_selectedVpnCountry.value) else vpnManager.disconnect()
    }

    /** Pick a VPN exit country; reconnects immediately if the VPN is already on. */
    fun onVpnCountrySelected(country: VpnCountry) {
        _selectedVpnCountry.value = country
        if (vpnManager.status.value.enabled) vpnManager.connect(country)
    }

    private val _urlToLoad = MutableStateFlow(BROWSER_HOME_URL)
    /** The URL the WebView should navigate to -- changes only when the user submits the address bar. */
    val urlToLoad: StateFlow<String> = _urlToLoad.asStateFlow()

    private val _addressText = MutableStateFlow(BROWSER_HOME_URL)
    /** The editable address-field text (follows both typing and in-page navigation). */
    val addressText: StateFlow<String> = _addressText.asStateFlow()

    private val _detectedVideo = MutableStateFlow<DetectedVideo?>(detectVideo(BROWSER_HOME_URL))
    val detectedVideo: StateFlow<DetectedVideo?> = _detectedVideo.asStateFlow()

    private val _isPrivate = MutableStateFlow(false)
    /** Private/incognito browsing: visited pages aren't saved to history and the WebView doesn't cache. */
    val isPrivate: StateFlow<Boolean> = _isPrivate.asStateFlow()

    fun togglePrivate() {
        _isPrivate.value = !_isPrivate.value
    }

    /** The user is typing in the address field (not yet submitted). */
    fun onAddressChanged(text: String) {
        _addressText.value = text
    }

    /** Paste clipboard text into the address bar (fill only) -- the user then taps the arrow/Go to load it. */
    fun onPaste(text: String) {
        _addressText.value = text
    }

    /** Load a URL directly (e.g. tapping a history entry). */
    fun loadUrl(url: String) {
        _addressText.value = url
        onAddressSubmitted()
    }

    /** The user submitted the address bar -- normalize (app-scheme / scheme / search) and load it. */
    fun onAddressSubmitted() {
        val url = normalizeBrowserInput(_addressText.value)
        if (url.isEmpty()) return
        _urlToLoad.value = url
        _addressText.value = url
        _detectedVideo.value = detectVideo(url)
    }

    /** The WebView navigated to [url] on its own (link tap, redirect) -- sync the address + re-detect. */
    fun onPageUrlChanged(url: String) {
        _addressText.value = url
        _detectedVideo.value = detectVideo(url)
    }

    /** A page finished loading with [title] -- record it in browsing history (skipped in private mode). */
    fun onPageFinished(url: String, title: String) {
        if (url.isBlank() || _isPrivate.value) return
        viewModelScope.launch { historyStore.record(url, title) }
    }

    /** Clear all browsing history. */
    fun clearHistory() {
        viewModelScope.launch { historyStore.clear() }
    }
}
