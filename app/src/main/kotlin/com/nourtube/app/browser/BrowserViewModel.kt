package com.nourtube.app.browser

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
class BrowserViewModel @Inject constructor() : ViewModel() {

    private val _urlToLoad = MutableStateFlow(BROWSER_HOME_URL)
    /** The URL the WebView should navigate to -- changes only when the user submits the address bar. */
    val urlToLoad: StateFlow<String> = _urlToLoad.asStateFlow()

    private val _addressText = MutableStateFlow(BROWSER_HOME_URL)
    /** The editable address-field text (follows both typing and in-page navigation). */
    val addressText: StateFlow<String> = _addressText.asStateFlow()

    private val _detectedVideo = MutableStateFlow<DetectedVideo?>(detectVideo(BROWSER_HOME_URL))
    val detectedVideo: StateFlow<DetectedVideo?> = _detectedVideo.asStateFlow()

    /** The user is typing in the address field (not yet submitted). */
    fun onAddressChanged(text: String) {
        _addressText.value = text
    }

    /** The user submitted the address bar -- normalize (scheme / search) and load it. */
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
}
