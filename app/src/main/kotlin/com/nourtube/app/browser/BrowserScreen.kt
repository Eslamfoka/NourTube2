package com.nourtube.app.browser

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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

    var webView by remember { mutableStateOf<WebView?>(null) }
    var lastLoaded by remember { mutableStateOf<String?>(null) }

    // Android back walks the WebView's own history first, only falling through to leaving the tab
    // once there's nothing left to go back to.
    BackHandler(enabled = webView?.canGoBack() == true) { webView?.goBack() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = addressText,
                onValueChange = viewModel::onAddressChanged,
                singleLine = true,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search or type a link") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { viewModel.onAddressSubmitted() }),
            )
            IconButton(onClick = { viewModel.onAddressSubmitted() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Go")
            }
        }

        detected?.let { DetectedVideoBar(detected = it, onOpenVideo = onOpenVideo) }

        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    webViewClient = object : WebViewClient() {
                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            url?.let(viewModel::onPageUrlChanged)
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
