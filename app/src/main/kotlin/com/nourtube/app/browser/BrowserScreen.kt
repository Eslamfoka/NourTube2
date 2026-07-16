package com.nourtube.app.browser

import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.vpn.VPN_COUNTRIES_BY_REGION
import com.nourtube.app.vpn.VpnCountry

/**
 * The External Browser tab (Part B): an address bar + in-app [WebView], plus an "Open in NourTube"
 * affordance that appears whenever the current page is a recognized video ([DetectedVideo]). A
 * YouTube page opens straight into NourTube's existing player (full download/clip/screenshot/queue
 * feature set) via [onOpenVideo]; other kinds are surfaced honestly (see [DetectedVideoBar]).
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

    var webView by remember { mutableStateOf<WebView?>(null) }
    var lastLoaded by remember { mutableStateOf<String?>(null) }
    var historyExpanded by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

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
                    if (history.isEmpty()) {
                        DropdownMenuItem(text = { Text("No history yet") }, onClick = { historyExpanded = false }, enabled = false)
                    } else {
                        history.take(30).forEach { entry ->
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
            IconButton(onClick = { viewModel.onAddressSubmitted() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Go")
            }
        }

        VpnControlBar(
            enabled = vpnStatus.enabled,
            country = selectedVpnCountry,
            onEnabledChange = viewModel::onVpnEnabledChanged,
            onCountrySelected = viewModel::onVpnCountrySelected,
        )

        detected?.let { DetectedVideoBar(detected = it, onOpenVideo = onOpenVideo) }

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
 * The bar shown above the WebView when the current page is a recognized video. YouTube (and, once
 * B3 lands, direct media) offers a real "Open in NourTube" button; a known-but-unsupported host
 * ([DetectedVideo.UnsupportedSite]) says so plainly rather than pretending.
 */
@Composable
private fun DetectedVideoBar(
    detected: DetectedVideo,
    onOpenVideo: (videoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (detected) {
            is DetectedVideo.YouTube -> {
                Text("Video detected", modifier = Modifier.weight(1f))
                Button(onClick = { onOpenVideo(detected.videoId) }) {
                    Icon(Icons.Filled.PlayCircle, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text("Open in NourTube")
                }
            }
            is DetectedVideo.DirectMedia -> {
                // Playback/download of a raw media URL is wired in B3; detection is in place so the
                // affordance can light up once that path exists.
                Text(
                    "Direct video detected — NourTube playback for raw links is coming (B3)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is DetectedVideo.UnsupportedSite -> {
                Text(
                    "${detected.site} videos can't be imported into NourTube yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
