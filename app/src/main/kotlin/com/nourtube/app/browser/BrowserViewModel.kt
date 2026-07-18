package com.nourtube.app.browser

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.record.ScreenRecordController
import com.nourtube.app.vpn.VpnCountry
import com.nourtube.app.vpn.VpnManager
import com.nourtube.app.vpn.VpnServerApi
import com.nourtube.app.vpn.VpnServerConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Default landing page for the External Browser tab. */
const val BROWSER_HOME_URL = "https://www.google.com"

/** Chrome-on-desktop user agent for "Desktop site" mode, so sites render their desktop layout (N3). */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/**
 * Backs the External Browser tab (Part B). Owns the tab's single, **persistent** [WebView] and drives
 * all navigation through it, so switching to/from the browser tab is instant and never reloads (N1/N2)
 * -- the ViewModel is retained across tab switches by the bottom nav's saved back stack. Also holds the
 * address text, the current-page [DetectedVideo] classification, and private/desktop toggles.
 */
@HiltViewModel
class BrowserViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val historyStore: BrowserHistoryStore,
    private val externalVideoRegistry: ExternalVideoRegistry,
    private val vpnManager: VpnManager,
    private val vpnServerApi: VpnServerApi,
    private val iptvDownloadManager: com.nourtube.app.iptv.IptvDownloadManager,
    screenRecordController: ScreenRecordController,
) : ViewModel() {

    /**
     * Round 9 browser download: downloads a detected direct video [url] straight to the gallery
     * (Movies/NourTubeDownloads) via the shared download engine's direct-file path — the "download
     * the video I'm watching on this site" action, for pullable http(s) `<video>` sources.
     */
    fun downloadDetectedVideo(url: String, title: String) {
        iptvDownloadManager.enqueueDirectDownload(url, title.ifBlank { "NourTube Download" })
    }

    private val _addressText = MutableStateFlow(BROWSER_HOME_URL)
    /** The editable address-field text (follows both typing and in-page navigation). */
    val addressText: StateFlow<String> = _addressText.asStateFlow()

    private val _detectedVideo = MutableStateFlow<DetectedVideo?>(detectVideo(BROWSER_HOME_URL))
    val detectedVideo: StateFlow<DetectedVideo?> = _detectedVideo.asStateFlow()

    private val _isPrivate = MutableStateFlow(false)
    /** Private/incognito browsing: visited pages aren't saved to history and the WebView doesn't cache. */
    val isPrivate: StateFlow<Boolean> = _isPrivate.asStateFlow()

    private val _isDesktopMode = MutableStateFlow(false)
    /** Desktop-site mode: swaps the WebView user agent so sites render their desktop layout. */
    val isDesktopMode: StateFlow<Boolean> = _isDesktopMode.asStateFlow()

    private val _canGoBack = MutableStateFlow(false)
    /**
     * Whether the WebView has back history right now (B4). Exposed as observable state so the tab's
     * `BackHandler` can react to in-page navigation: `WebView.canGoBack()` read directly in composition
     * is a one-shot call that never recomposes, which used to leave Back disabled after the user
     * navigated and made it jump straight out to the Home/Music tabs instead of going back in-page.
     */
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    /**
     * The single, persistent WebView for the tab -- created once with the application context and kept
     * alive across tab switches (N1/N2). All loads go through here (address bar / shortcuts / history
     * call [loadUrl]), so the hosting composable just displays it. Created lazily on first display.
     */
    val webView: WebView by lazy {
        WebView(appContext).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            webViewClient = object : WebViewClient() {
                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    url?.let(::onPageUrlChanged)
                    // Fires on both forward navigation and goBack(), so it's the one place that keeps
                    // the observable back-history state in sync with the WebView (B4).
                    _canGoBack.value = view?.canGoBack() ?: false
                    // Round 10: a new page invalidates any media URL captured from the previous one.
                    _capturedMediaUrl.value = null
                }

                // Handle non-http(s) links (e.g. the fb:// deep links the Facebook app copies) so they
                // don't hit net::ERR_UNKNOWN_URL_SCHEME: rewrite known app-schemes to a web URL and
                // swallow the rest instead of letting the WebView error on them.
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("http://") || url.startsWith("https://")) return false
                    resolveAppSchemeUrl(url)?.let { view?.loadUrl(it) }
                    return true
                }

                // Round 10: sniff the page's own network requests for the real video media URL, so
                // TikTok/FB/IG videos (whose <video> src is a blob:) become downloadable. Runs on a
                // background thread; StateFlow.value is thread-safe. Never blocks the request
                // (returns null) — it only records the most recent video-looking URL for the
                // download button to fall back on.
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): android.webkit.WebResourceResponse? {
                    val url = request?.url?.toString()
                    if (url != null && isLikelyVideoMediaUrl(url)) _capturedMediaUrl.value = url
                    return null
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    val pageUrl = view?.url ?: return
                    onPageFinished(pageUrl, title ?: pageUrl)
                }
            }
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            loadUrl(BROWSER_HOME_URL)
        }
    }

    private val _capturedMediaUrl = MutableStateFlow<String?>(null)

    /**
     * The most recent real video media URL sniffed from the page's own network requests (Round 10),
     * or null. Lets the browser's Download button work on TikTok/FB/IG, whose `<video>` DOM source
     * is a `blob:` that can't be pulled directly — the actual `.mp4`/`.m3u8` the page fetches is
     * captured here instead. Cleared on navigation to a new page.
     */
    val capturedMediaUrl: StateFlow<String?> = _capturedMediaUrl.asStateFlow()

    /**
     * Registers a raw video [url] grabbed from the current page and returns the synthetic id to open in
     * the player (raw-URL player path) -- the player then gets full features off that URL (play,
     * download, clip, screenshot, enqueue) via the normal StreamResolver flow (see [ExternalVideoRegistry]).
     */
    fun registerExternal(url: String, title: String): String = externalVideoRegistry.register(url, title)

    /** Persisted browsing history (newest first), for the address bar's history dropdown. */
    val history: StateFlow<List<BrowserHistoryEntry>> = historyStore.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Whether a screen recording is in progress -- lets the browser's record button capture ANY
     * on-screen web video (the universal fallback for sites NourTube can't extract). Mirrors the same
     * shared [ScreenRecordController] the player's "Record screen" button uses.
     */
    val isScreenRecording: StateFlow<Boolean> = screenRecordController.isRecording

    /** Toggle private/incognito browsing (no history, no cache). */
    fun togglePrivate() {
        val private = !_isPrivate.value
        _isPrivate.value = private
        webView.settings.cacheMode = if (private) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
    }

    /** Toggle Desktop-site mode: swap the WebView user agent, then reload so the site re-renders (N3). */
    fun toggleDesktopMode() {
        val desktop = !_isDesktopMode.value
        _isDesktopMode.value = desktop
        webView.settings.userAgentString = if (desktop) DESKTOP_USER_AGENT else null
        webView.reload()
    }

    /** The user is typing in the address field (not yet submitted). */
    fun onAddressChanged(text: String) {
        _addressText.value = text
    }

    /** Paste clipboard text into the address bar (fill only) -- the user taps the arrow/Go to load it. */
    fun onPaste(text: String) {
        _addressText.value = text
    }

    /** Load [raw] immediately (address submit, a shortcut tap, or a history entry) -- normalized first. */
    fun loadUrl(raw: String) {
        val url = normalizeBrowserInput(raw)
        if (url.isEmpty()) return
        _addressText.value = url
        _detectedVideo.value = detectVideo(url)
        webView.loadUrl(url)
    }

    /** The user submitted the address bar. */
    fun onAddressSubmitted() = loadUrl(_addressText.value)

    /**
     * Go back one step in the WebView's own history (B4). The subsequent [doUpdateVisitedHistory]
     * callback re-syncs [canGoBack]; we also update it optimistically so the `BackHandler` re-arms
     * without waiting for the page callback.
     */
    fun goBack() {
        if (webView.canGoBack()) webView.goBack()
        _canGoBack.value = webView.canGoBack()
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

    // ---- Built-in VPN for the browser tab (B6) ----

    /** Live VPN connection state / selected server / status line, from the app-wide [VpnManager]. */
    val vpnState = vpnManager.state
    val vpnStatusMessage = vpnManager.statusMessage
    val vpnSelectedServer = vpnManager.selectedServer

    /** Whether a real OpenVPN engine is installed (false today -> the UI stays honest, never fakes a tunnel). */
    val isVpnEngineAvailable: Boolean = vpnManager.isEngineAvailable

    private val _vpnCountries = MutableStateFlow<List<VpnCountry>>(emptyList())
    /** Country/server catalog fetched from the VPN API (empty until [loadVpnServers] lands). */
    val vpnCountries: StateFlow<List<VpnCountry>> = _vpnCountries.asStateFlow()

    private val _isLoadingVpnServers = MutableStateFlow(false)
    val isLoadingVpnServers: StateFlow<Boolean> = _isLoadingVpnServers.asStateFlow()

    /** Fetch the real server list from the VPN API (once at a time). */
    fun loadVpnServers() {
        if (_isLoadingVpnServers.value) return
        viewModelScope.launch {
            _isLoadingVpnServers.value = true
            _vpnCountries.value = vpnServerApi.fetchServers()
            _isLoadingVpnServers.value = false
        }
    }

    fun connectVpn(server: VpnServerConfig) = vpnManager.connect(server)

    fun disconnectVpn() = vpnManager.disconnect()

    override fun onCleared() {
        webView.destroy()
    }
}
