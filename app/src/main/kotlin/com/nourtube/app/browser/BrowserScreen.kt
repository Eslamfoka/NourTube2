package com.nourtube.app.browser

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.VpnService
import android.widget.Toast
import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.nourtube.app.vpn.VpnConnectionState
import com.nourtube.app.vpn.VpnCountry
import com.nourtube.app.vpn.VpnServerConfig

/**
 * JS that returns the playable source of the video the user is actually watching (or "" if none).
 *
 * B5: the old version grabbed `document.querySelector('video')` — the *first* `<video>` in the DOM.
 * On feed sites (Facebook, Instagram, ...) that's frequently a stale/off-screen element with no
 * source, so every video after the first "wasn't found". This instead scans every `<video>` and
 * prefers the one that's currently *playing* (largest, if several), falling back to the largest
 * element that has any source — so each newly-opened video is picked up.
 */
private const val GRAB_VIDEO_JS =
    "(function(){" +
        "var vids=Array.prototype.slice.call(document.querySelectorAll('video'));" +
        "if(!vids.length)return '';" +
        "function src(v){return v.currentSrc||v.src||'';}" +
        "function area(v){return (v.clientWidth||0)*(v.clientHeight||0);}" +
        "var playing=vids.filter(function(v){return !v.paused&&!v.ended&&v.readyState>2&&src(v);});" +
        "if(playing.length){playing.sort(function(a,b){return area(b)-area(a);});return src(playing[0]);}" +
        "var withSrc=vids.filter(function(v){return src(v);});" +
        "withSrc.sort(function(a,b){return area(b)-area(a);});" +
        "return withSrc.length?src(withSrc[0]):'';" +
    "})()"

/**
 * The External Browser tab (Part B): an address bar + in-app [WebView], plus a "Play in NourTube"
 * action. YouTube pages open by video id; other pages are probed for a raw HTML5 `<video>` source
 * (via [GRAB_VIDEO_JS]) that -- when it's a direct URL, not a blob:/protected stream -- is registered
 * and opened in NourTube's real player with the full feature set (play/download/clip/screenshot/
 * enqueue) through the raw-URL player path. Sites that only expose blob:/DRM video (Facebook/
 * Instagram/TikTok) can't be pulled and fall back to screen record.
 *
 * The WebView is the ViewModel's single persistent instance ([BrowserViewModel.webView]); this
 * composable just hosts it. Loads are driven from the ViewModel ([BrowserViewModel.loadUrl]), and its
 * own link navigation reports back via [BrowserViewModel.onPageUrlChanged] -- so tab switches reuse
 * the live WebView with no reload (N1/N2).
 */
@Composable
fun BrowserScreen(
    onOpenVideo: (videoId: String) -> Unit,
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val addressText by viewModel.addressText.collectAsStateWithLifecycle()
    val detected by viewModel.detectedVideo.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val isScreenRecording by viewModel.isScreenRecording.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivate.collectAsStateWithLifecycle()
    val isDesktopMode by viewModel.isDesktopMode.collectAsStateWithLifecycle()
    val canGoBack by viewModel.canGoBack.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val vpnStatusMessage by viewModel.vpnStatusMessage.collectAsStateWithLifecycle()
    val vpnSelectedServer by viewModel.vpnSelectedServer.collectAsStateWithLifecycle()
    val vpnCountries by viewModel.vpnCountries.collectAsStateWithLifecycle()
    val isLoadingVpnServers by viewModel.isLoadingVpnServers.collectAsStateWithLifecycle()
    val capturedMediaUrl by viewModel.capturedMediaUrl.collectAsStateWithLifecycle()

    // The one persistent WebView, owned by the ViewModel so it survives tab switches (N1/N2).
    val webView = viewModel.webView
    var historyExpanded by remember { mutableStateOf(false) }
    var showVpnSheet by remember { mutableStateOf(false) }
    var isStartingScreenRecord by remember { mutableStateOf(false) }
    var pageHasPullableVideo by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    // Auto-detect: while this tab is on screen, poll the page for a pullable <video> so the "Play in
    // NourTube" button can badge itself when there's actually something to pull. Cancels when the tab
    // leaves composition (no polling in the background). Light: one JS eval every ~1.5s.
    LaunchedEffect(Unit) {
        while (true) {
            webView.evaluateJavascript(GRAB_VIDEO_JS) { result ->
                pageHasPullableVideo = isPullableVideoSrc(parseEvaluatedJsString(result))
            }
            delay(1_500)
        }
    }
    // A YouTube page is always pullable (by id); other pages only when the poll found a direct source.
    val canPlayVideo = detected is DetectedVideo.YouTube || pageHasPullableVideo
    // Round 10: the Download button also appears when the page's network requests exposed a real
    // media URL (TikTok/FB/IG, whose <video> is a blob: the DOM grab can't pull).
    val canDownloadVideo = pageHasPullableVideo || capturedMediaUrl != null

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
    // B7: ask for RECORD_AUDIO before the capture consent so the recording carries the video's own
    // audio. Already-granted fires the callback immediately (no dialog); audio is best-effort, so we
    // proceed to the capture whether it's granted or denied (video-only if unavailable).
    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
    // B6: VpnService consent + connect. openvpn_flutter (the working reference app) obtains the
    // system VPN-consent dialog itself, then starts the tunnel via VPNLaunchHelper -- NourTube mirrors
    // that here: VpnService.prepare returns a consent Intent the first time (null once granted); only
    // after consent do we hand the config to the engine.
    var pendingVpnConfig by remember { mutableStateOf<VpnServerConfig?>(null) }
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingVpnConfig?.let { viewModel.connectVpn(it) }
        } else {
            Toast.makeText(context, "VPN permission denied", Toast.LENGTH_SHORT).show()
        }
    }
    fun requestVpnConnect(config: VpnServerConfig) {
        pendingVpnConfig = config
        val consentIntent = VpnService.prepare(context)
        if (consentIntent != null) vpnConsentLauncher.launch(consentIntent) else viewModel.connectVpn(config)
    }
    // Import a working .ovpn file and connect through it. The reference app's server API is a
    // gated/obfuscated backend that can't be cleanly replicated, so importing a real config is the
    // reliable path -- the engine (ics-openvpn) connects with any valid OpenVPN config.
    val importVpnConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            val config = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!config.isNullOrBlank()) {
                requestVpnConnect(VpnServerConfig("Imported config", config, "manual"))
            } else {
                Toast.makeText(context, "Couldn't read that .ovpn file", Toast.LENGTH_LONG).show()
            }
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
                recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // "Play in NourTube": a YouTube page opens by id; otherwise probe the page for a raw <video>
    // source and, if it's a pullable direct URL, register + open it in the real player (raw-URL
    // path). A blob:/protected source (FB/IG/TikTok) can't be pulled -> point the user at screen record.
    fun playInNourTube() {
        val pageUrl = webView.url ?: addressText
        youtubeVideoIdOrNull(pageUrl)?.let { onOpenVideo(it); return }
        webView.evaluateJavascript(GRAB_VIDEO_JS) { result ->
            val src = parseEvaluatedJsString(result)
            if (isPullableVideoSrc(src)) {
                onOpenVideo(viewModel.registerExternal(src, webView.title ?: src))
            } else {
                Toast.makeText(
                    context,
                    "No pullable video on this page — use Screen record for this site",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // Round 9: download the video the user is watching on this page directly to the gallery. Grabs
    // the current <video> src at tap time (same detection as Play in NourTube); a YouTube page or a
    // blob:/protected source can't be pulled -> point the user at the player download / screen record.
    fun downloadCurrentVideo() {
        val pageUrl = webView.url ?: addressText
        if (youtubeVideoIdOrNull(pageUrl) != null) {
            Toast.makeText(context, "For YouTube, open it in the player and use its Download button", Toast.LENGTH_LONG).show()
            return
        }
        webView.evaluateJavascript(GRAB_VIDEO_JS) { result ->
            val src = parseEvaluatedJsString(result)
            // Prefer the DOM's direct <video> src; otherwise fall back to the media URL sniffed from
            // the page's network requests (the TikTok/FB/IG path, where the DOM src is a blob:).
            val url = src.takeIf { isPullableVideoSrc(it) } ?: capturedMediaUrl
            if (url != null) {
                viewModel.downloadDetectedVideo(url, webView.title ?: "NourTube Download")
                Toast.makeText(context, "Downloading… it'll appear in your gallery", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    context,
                    "Couldn't find the video's media URL yet — let it play a moment, then try again (or use Screen record)",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // Android back walks the WebView's own history first, only falling through to leaving the tab
    // once there's nothing left to go back to. `canGoBack` is observable state (B4) so this
    // BackHandler re-arms as the user navigates in-page -- reading webView.canGoBack() directly here
    // never recomposed, so Back used to jump straight out to Home/Music after the first navigation.
    BackHandler(enabled = canGoBack) { viewModel.goBack() }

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
                        text = { Text(if (isDesktopMode) "Desktop site: On" else "Desktop site: Off") },
                        leadingIcon = { Icon(if (isDesktopMode) Icons.Filled.DesktopWindows else Icons.Filled.PhoneAndroid, contentDescription = null) },
                        onClick = {
                            historyExpanded = false
                            viewModel.toggleDesktopMode()
                        },
                    )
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
                            webView.clearCache(true)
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
            // VPN control (B6): opens the country/server picker. Green icon once a tunnel is up.
            IconButton(onClick = { showVpnSheet = true }) {
                Icon(
                    Icons.Filled.VpnKey,
                    contentDescription = "VPN",
                    tint = if (vpnState == VpnConnectionState.Connected) {
                        Color(0xFF2E7D32)
                    } else {
                        LocalContentColor.current
                    },
                )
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

        PlayInNourTubeBar(
            detected = detected,
            canPlay = canPlayVideo,
            canDownload = canDownloadVideo,
            onPlay = { playInNourTube() },
            onDownload = { downloadCurrentVideo() },
        )

        AndroidView(
            // Host the ViewModel's single persistent WebView (configured + driven there). Detach it
            // from any previous parent first, since the same instance is reattached across tab
            // re-entries -- that's what makes returning to the browser instant with no reload.
            factory = {
                (webView.parent as? android.view.ViewGroup)?.removeView(webView)
                webView
            },
            modifier = Modifier.fillMaxSize(),
        )
    }

    if (showVpnSheet) {
        VpnSheet(
            state = vpnState,
            statusMessage = vpnStatusMessage,
            selectedServer = vpnSelectedServer,
            countries = vpnCountries,
            isLoading = isLoadingVpnServers,
            isEngineAvailable = viewModel.isVpnEngineAvailable,
            onLoad = { viewModel.loadVpnServers() },
            onConnect = { requestVpnConnect(it) },
            onDisconnect = { viewModel.disconnectVpn() },
            onImportConfigFile = { importVpnConfigLauncher.launch("*/*") },
            onConnectPastedConfig = { config ->
                requestVpnConnect(VpnServerConfig("Pasted config", config, "manual"))
            },
            onDismiss = { showVpnSheet = false },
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
 * Always-visible action bar above the WebView: a context label for the current page plus a "Play in
 * NourTube" button that triggers the grab ([onPlay]). The label is a hint only -- the button works on
 * any page (it probes for a raw `<video>` at tap time), and for blob:-only sites it points the user at
 * screen record via the toast [onPlay] shows.
 */
@Composable
private fun PlayInNourTubeBar(
    detected: DetectedVideo?,
    canPlay: Boolean,
    canDownload: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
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
        // A Download button appears alongside Play whenever the video can be grabbed — either a
        // pullable <video> (Round 9) or a media URL sniffed from network requests (Round 10, TikTok).
        if (canDownload) {
            IconButton(onClick = onDownload) {
                Icon(Icons.Filled.Download, contentDescription = "Download this video")
            }
        }
        BadgedBox(badge = { if (canPlay) Badge() }) {
            Button(onClick = onPlay) {
                Icon(Icons.Filled.PlayCircle, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text("Play in NourTube")
            }
        }
    }
}

/**
 * The browser tab's VPN control (B6): a bottom sheet showing the live connection status, a
 * disconnect action, and the real country/server catalog fetched from the VPN API (each country
 * expands to its servers; tapping one connects). It stays honest -- when no OpenVPN engine is
 * installed, tapping a server surfaces the engine's "not integrated" reason via [statusMessage]
 * instead of a fake "connected".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VpnSheet(
    state: VpnConnectionState,
    statusMessage: String?,
    selectedServer: VpnServerConfig?,
    countries: List<VpnCountry>,
    isLoading: Boolean,
    isEngineAvailable: Boolean,
    onLoad: () -> Unit,
    onConnect: (VpnServerConfig) -> Unit,
    onDisconnect: () -> Unit,
    onImportConfigFile: () -> Unit,
    onConnectPastedConfig: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Fetch the real server list once when the sheet opens.
    LaunchedEffect(Unit) { onLoad() }
    var expandedCountry by remember { mutableStateOf<String?>(null) }
    var pastedConfig by remember { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    // Round 9: the auto server-list endpoint is third-party and frequently dead; when it returns
    // nothing, open the reliable Import-a-config path automatically so the user isn't stuck.
    LaunchedEffect(isLoading, countries.isEmpty()) {
        if (!isLoading && countries.isEmpty()) showImport = true
    }

    val statusColor = when (state) {
        VpnConnectionState.Connected -> Color(0xFF2E7D32)
        VpnConnectionState.Connecting -> Color(0xFFF9A825)
        VpnConnectionState.Failed -> Color(0xFFC62828)
        VpnConnectionState.Disconnected -> Color.Gray
    }
    val statusLabel = when (state) {
        VpnConnectionState.Connected -> "Connected"
        VpnConnectionState.Connecting -> "Connecting…"
        VpnConnectionState.Failed -> "Not connected"
        VpnConnectionState.Disconnected -> "Not connected"
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text("VPN", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.size(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(statusColor))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = buildString {
                        append(statusLabel)
                        selectedServer?.let { append(" · ${it.serverName}") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor,
                )
            }
            statusMessage?.let {
                Spacer(Modifier.size(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!isEngineAvailable) {
                Spacer(Modifier.size(4.dp))
                Text(
                    "Servers below are live; turning on the tunnel needs the OpenVPN engine added to the app.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state == VpnConnectionState.Connecting || state == VpnConnectionState.Connected) {
                Spacer(Modifier.size(8.dp))
                FilledTonalButton(onClick = onDisconnect) { Text("Disconnect") }
            }

            // Import a working .ovpn config -- the reliable path, since the reference server API is a
            // gated backend NourTube can't replicate. The engine connects with any valid OpenVPN config.
            Spacer(Modifier.size(8.dp))
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().clickable { showImport = !showImport }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Import .ovpn config", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(if (showImport) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            }
            if (showImport) {
                Text(
                    "Use any working OpenVPN config (exported from a VPN app, or a free provider like VPN Gate). Pick a .ovpn file or paste it below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(8.dp))
                FilledTonalButton(onClick = onImportConfigFile) { Text("Pick .ovpn file") }
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = pastedConfig,
                    onValueChange = { pastedConfig = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 200.dp),
                    placeholder = { Text("Paste .ovpn config here…") },
                    textStyle = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = { onConnectPastedConfig(pastedConfig) },
                    enabled = pastedConfig.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Connect with pasted config") }
            }

            Spacer(Modifier.size(8.dp))
            HorizontalDivider()
            Spacer(Modifier.size(8.dp))
            when {
                isLoading -> Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                countries.isEmpty() -> Column {
                    Text(
                        "The built-in server list is unavailable (it's a third-party service). " +
                            "Use \"Import .ovpn config\" above — that's the reliable way, and once " +
                            "connected the VPN protects your whole phone, not just the browser.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.size(8.dp))
                    FilledTonalButton(onClick = onLoad) { Text("Retry server list") }
                }
                else -> LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(countries) { country ->
                        val expanded = expandedCountry == country.country
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedCountry = if (expanded) null else country.country }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(country.country, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${country.servers.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = null,
                                )
                            }
                            if (expanded) {
                                country.servers.forEach { server ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onConnect(server) }
                                            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(server.serverName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        if (server.isPremium) {
                                            Text(
                                                "Premium",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
