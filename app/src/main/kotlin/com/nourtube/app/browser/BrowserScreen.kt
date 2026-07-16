package com.nourtube.app.browser

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import com.nourtube.app.record.ACTION_START_SCREEN_RECORD
import com.nourtube.app.record.ACTION_STOP_SCREEN_RECORD
import com.nourtube.app.record.EXTRA_SCREEN_RECORD_DATA
import com.nourtube.app.record.EXTRA_SCREEN_RECORD_RESULT_CODE
import com.nourtube.app.record.ScreenRecordService
import com.nourtube.app.vpn.VPN_COUNTRIES_BY_REGION
import com.nourtube.app.vpn.VpnCountry

/** JS that returns the current page's first `<video>` element's playable source (or "" if none). */
private const val GRAB_VIDEO_JS =
    "(function(){var v=document.querySelector('video');return v?(v.currentSrc||v.src||''):'';})()"

/**
 * The External Browser tab (Part B): an address bar + in-app [WebView], plus a "Play in NourTube"
 * action. YouTube pages open by video id; other pages are probed for a raw HTML5 `<video>` source
 * (via [GRAB_VIDEO_JS]) that -- when it's a direct URL, not a blob:/protected stream -- is registered
 * and opened in NourTube's real player with the full feature set (play/download/clip/screenshot/
 * enqueue) through the raw-URL player path. Sites that only expose blob:/DRM video (Facebook/
 * Instagram/TikTok) can't be pulled and fall back to screen record.
 *
 * The WebView is only told to (re)load when [BrowserViewModel.urlToLoad] changes (an explicit
 * address submit); its own link navigation just reports back via [BrowserViewModel.onPageUrlChanged],
 * so the two never fight into a reload loop.
 */
@Composable
fun BrowserScreen(
    onOpenVideo: (videoId: String) -> Unit,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val urlToLoad by viewModel.urlToLoad.collectAsStateWithLifecycle()
    val addressText by viewModel.addressText.collectAsStateWithLifecycle()
    val detected by viewModel.detectedVideo.collectAsStateWithLifecycle()
    val vpnStatus by viewModel.vpnStatus.collectAsStateWithLifecycle()
    val selectedVpnCountry by viewModel.selectedVpnCountry.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val isScreenRecording by viewModel.isScreenRecording.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivate.collectAsStateWithLifecycle()

    var webView by remember { mutableStateOf<WebView?>(null) }
    var lastLoaded by remember { mutableStateOf<String?>(null) }
    var historyExpanded by remember { mutableStateOf(false) }
    var isStartingScreenRecord by remember { mutableStateOf(false) }
    var pageHasPullableVideo by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    // Auto-detect: while this tab is on screen, poll the page for a pullable <video> so the "Play in
    // NourTube" button can badge itself when there's actually something to pull. Cancels when the tab
    // leaves composition (no polling in the background). Light: one JS eval every ~1.5s.
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        while (true) {
            view.evaluateJavascript(GRAB_VIDEO_JS) { result ->
                pageHasPullableVideo = isPullableVideoSrc(parseEvaluatedJsString(result))
            }
            delay(1_500)
        }
    }
    // A YouTube page is always pullable (by id); other pages only when the poll found a direct source.
    val canPlayVideo = detected is DetectedVideo.YouTube || pageHasPullableVideo

    // Screen-record consent (MediaProjection): capture ANY on-screen web video -- the universal
    // fallback for sites NourTube can't extract (Facebook/Instagram/TikTok). Reuses the app's
    // existing ScreenRecordService, same consent-then-start flow the player's "Record screen" uses.
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isStartingScreenRecord = false
        val consentData = result.data
        if (result.resultCode == Activity.RESULT_OK && consentData != null) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ScreenRecordService::class.java).apply {
                    action = ACTION_START_SCREEN_RECORD
                    putExtra(EXTRA_SCREEN_RECORD_RESULT_CODE, result.resultCode)
                    putExtra(EXTRA_SCREEN_RECORD_DATA, consentData)
                },
            )
        }
    }
    fun toggleScreenRecord() {
        when {
            isScreenRecording -> context.startService(
                Intent(context, ScreenRecordService::class.java).apply { action = ACTION_STOP_SCREEN_RECORD },
            )
            isStartingScreenRecord -> Unit
            else -> {
                isStartingScreenRecord = true
                val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
                screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
            }
        }
    }

    // "Play in NourTube": a YouTube page opens by id; otherwise probe the page for a raw <video>
    // source and, if it's a pullable direct URL, register + open it in the real player (raw-URL
    // path). A blob:/protected source (FB/IG/TikTok) can't be pulled -> point the user at screen record.
    fun playInNourTube() {
        val pageUrl = webView?.url ?: addressText
        youtubeVideoIdOrNull(pageUrl)?.let { onOpenVideo(it); return }
        val view = webView ?: return
        view.evaluateJavascript(GRAB_VIDEO_JS) { result ->
            val src = parseEvaluatedJsString(result)
            if (isPullableVideoSrc(src)) {
                onOpenVideo(viewModel.registerExternal(src, view.title ?: src))
            } else {
                Toast.makeText(
                    context,
                    "No pullable video on this page — use Screen record for this site",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // Android back walks the WebView's own history first, only falling through to leaving the tab
    // once there's nothing left to go back to.
    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                IconButton(onClick = { historyExpanded = true }) {
                    Icon(Icons.Filled.History, contentDescription = "History")
                }
                DropdownMenu(expanded = historyExpanded, onDismissRequest = { historyExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(if (isPrivate) "Private browsing: On" else "Private browsing: Off") },
                        leadingIcon = { Icon(if (isPrivate) Icons.Filled.Lock else Icons.Filled.LockOpen, contentDescription = null) },
                        onClick = {
                            historyExpanded = false
                            viewModel.togglePrivate()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Clear cookies & cache") },
                        leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                        onClick = {
                            historyExpanded = false
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                            webView?.clearCache(true)
                        },
                    )
                    HorizontalDivider()
                    if (history.isEmpty()) {
                        DropdownMenuItem(text = { Text("No history yet") }, onClick = { historyExpanded = false }, enabled = false)
                    } else {
                        history.take(20).forEach { entry ->
                            DropdownMenuItem(
                                text = { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    historyExpanded = false
                                    viewModel.loadUrl(entry.url)
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Clear history") },
                            onClick = {
                                historyExpanded = false
                                viewModel.clearHistory()
                            },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = addressText,
                onValueChange = viewModel::onAddressChanged,
                singleLine = true,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search or type a link") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { viewModel.onAddressSubmitted() }),
            )
            IconButton(onClick = {
                clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let(viewModel::onPaste)
            }) {
                Icon(Icons.Filled.ContentPaste, contentDescription = "Paste link")
            }
            // Screen record: captures whatever's on screen (works for any web video), red while active.
            IconButton(onClick = { toggleScreenRecord() }, enabled = !isStartingScreenRecord) {
                Icon(
                    Icons.Filled.FiberManualRecord,
                    contentDescription = if (isScreenRecording) "Stop screen recording" else "Screen record this video",
                    tint = if (isScreenRecording) Color.Red else LocalContentColor.current,
                )
            }
            IconButton(onClick = { viewModel.onAddressSubmitted() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Go")
            }
        }

        if (isPrivate) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(
                    "Private browsing — pages aren't saved to history, no cache",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        BrowserShortcutsRow(onOpen = viewModel::loadUrl)

        VpnControlBar(
            enabled = vpnStatus.enabled,
            country = selectedVpnCountry,
            onEnabledChange = viewModel::onVpnEnabledChanged,
            onCountrySelected = viewModel::onVpnCountrySelected,
        )

        PlayInNourTubeBar(detected = detected, canPlay = canPlayVideo, onPlay = { playInNourTube() })

        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    webViewClient = object : WebViewClient() {
                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            url?.let(viewModel::onPageUrlChanged)
                        }

                        // Handle non-http(s) links (e.g. the fb:// deep links the Facebook app copies)
                        // so they don't hit net::ERR_UNKNOWN_URL_SCHEME: rewrite the ones we know to a
                        // web URL, and swallow the rest instead of letting the WebView error on them.
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val url = request?.url?.toString() ?: return false
                            if (url.startsWith("http://") || url.startsWith("https://")) return false
                            val web = resolveAppSchemeUrl(url)
                            if (web != null) view?.loadUrl(web)
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            val pageUrl = view?.url ?: return
                            viewModel.onPageFinished(pageUrl, title ?: pageUrl)
                        }
                    }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                }
            },
            update = { view ->
                webView = view
                view.settings.cacheMode = if (isPrivate) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                // Load only when the *target* URL changed (an address submit), never on the WebView's
                // own navigation -- otherwise every link tap would snap back to the submitted URL.
                if (urlToLoad != lastLoaded) {
                    view.loadUrl(urlToLoad)
                    lastLoaded = urlToLoad
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * A horizontal row of one-tap shortcuts to popular sites ([BROWSER_SHORTCUTS]). Each shows the
 * site's real favicon (via Google's favicon service) over its name; tapping loads the site.
 */
@Composable
private fun BrowserShortcutsRow(onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
    ) {
        items(BROWSER_SHORTCUTS) { shortcut ->
            Column(
                modifier = Modifier
                    .width(64.dp)
                    .clickable { onOpen(shortcut.url) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = faviconUrl(shortcut.url),
                    contentDescription = shortcut.name,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    text = shortcut.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The External Browser's VPN control (B4): an on/off switch plus a region-grouped country picker.
 * Scaffold — flipping it on records the selected country via `VpnManager` but establishes no real
 * tunnel (see that class / `NourTubeVpnService`); the "scaffold, no live server" note keeps that
 * honest in the UI rather than implying traffic is actually being routed.
 */
@Composable
private fun VpnControlBar(
    enabled: Boolean,
    country: VpnCountry,
    onEnabledChange: (Boolean) -> Unit,
    onCountrySelected: (VpnCountry) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.VpnKey, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("VPN", style = MaterialTheme.typography.labelLarge)
        Switch(checked = enabled, onCheckedChange = onEnabledChange, modifier = Modifier.padding(start = 4.dp))
        TextButton(onClick = { expanded = true }) {
            Text(country.name)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose country")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            VPN_COUNTRIES_BY_REGION.forEach { (region, countries) ->
                Text(
                    text = region.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
                countries.forEach { c ->
                    DropdownMenuItem(
                        text = { Text(c.name) },
                        onClick = {
                            onCountrySelected(c)
                            expanded = false
                        },
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (enabled) {
            Text(
                "scaffold — no live server",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Always-visible action bar above the WebView: a context label for the current page plus a "Play in
 * NourTube" button that triggers the grab ([onPlay]). The label is a hint only -- the button works on
 * any page (it probes for a raw `<video>` at tap time), and for blob:-only sites it points the user at
 * screen record via the toast [onPlay] shows.
 */
@Composable
private fun PlayInNourTubeBar(
    detected: DetectedVideo?,
    canPlay: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // When a pullable video is detected, the label leads with that (and the button badges); otherwise
    // it falls back to the URL-based hint.
    val label = when {
        canPlay -> "Video found on this page"
        detected is DetectedVideo.UnsupportedSite -> "${detected.site} — may need screen record"
        else -> "Play a video from this page"
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        BadgedBox(badge = { if (canPlay) Badge() }) {
            Button(onClick = onPlay) {
                Icon(Icons.Filled.PlayCircle, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text("Play in NourTube")
            }
        }
    }
}
