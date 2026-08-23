package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import kotlinx.coroutines.launch

private enum class YtMode(val label: String) { Home("Home"), Subscriptions("Subscriptions"), Search("Search") }

/**
 * YouTube — a **Home** feed (Trending), the owner's **Subscriptions**, and **Search**, as separate
 * modes like the phone app. Picking a video resolves every available quality and plays the best one
 * this PC should start on.
 *
 * Two states this screen deliberately keeps apart, because conflating them is what made the old
 * version useless when anything went wrong:
 *
 * - [failure] — YouTube (or the network, or a VPN's exit address) refused. There is a cause, and it
 *   is shown, with the advice that matches it.
 * - [emptyNote] — YouTube answered fine and had nothing. Not an error; must not be dressed as one.
 */
@Composable
fun YouTubeScreen(vlcAvailable: Boolean) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(YtMode.Home) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YtResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadingStream by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AppError?>(null) }
    var emptyNote by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<DesktopStreamOptions?>(null) }
    var qualityIndex by remember { mutableStateOf(0) }
    var playingUrl by remember { mutableStateOf<String?>(null) }
    var reResolved by remember { mutableStateOf(false) }
    // Where to pick up after a quality switch, so changing quality does not restart the video.
    var resumeMs by remember { mutableStateOf(0L) }
    val subscriptions = remember { Subscriptions.bundled }
    val controller = rememberVlcController()
    var homeLoaded by remember { mutableStateOf(false) }

    /** Applies a list result, keeping "it failed" and "it was empty" as different outcomes. */
    fun applyList(result: AppResult<List<YtResult>>, whenEmpty: String) {
        when (result) {
            is AppResult.Success -> {
                results = result.value
                failure = null
                emptyNote = whenEmpty.takeIf { result.value.isEmpty() }
            }
            is AppResult.Failure -> {
                results = emptyList()
                emptyNote = null
                failure = result.error
            }
        }
    }

    fun applyStream(result: AppResult<DesktopStreamOptions>) {
        when (result) {
            is AppResult.Success -> {
                options = result.value
                qualityIndex = result.value.defaultIndex
                failure = null
            }
            is AppResult.Failure -> {
                options = null
                failure = result.error
            }
        }
    }

    LaunchedEffect(mode) {
        if (mode == YtMode.Home && !homeLoaded) {
            loading = true; failure = null; emptyNote = null
            applyList(YouTube.trending(), whenEmpty = "YouTube's home feed came back empty.")
            loading = false; homeLoaded = true
        }
    }

    fun play(videoUrl: String) {
        failure = null; emptyNote = null; loadingStream = true
        options = null; playingUrl = videoUrl; reResolved = false; resumeMs = 0L
        scope.launch {
            applyStream(YouTube.resolve(videoUrl))
            loadingStream = false
        }
    }

    /**
     * libVLC reported a playback error. On YouTube that most often means the CDN refused an
     * already-issued URL because the exit address changed under us — so re-resolve, bypassing the
     * cache, which would otherwise hand back the very link that was just refused.
     *
     * **Once.** [reResolved] bounds it, exactly as the phone bounds its own 403 recovery: if the
     * fresh URLs fail too, the problem is not staleness and retrying forever would only hide it.
     */
    LaunchedEffect(controller.errorTick) {
        val url = playingUrl
        if (controller.errorTick > 0 && url != null && !reResolved) {
            reResolved = true
            loadingStream = true
            applyStream(YouTube.resolve(url, forceRefresh = true))
            loadingStream = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("YouTube", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            YtMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { mode = m; failure = null; emptyNote = null },
                    label = { Text(m.label) },
                )
            }
        }

        when (mode) {
            YtMode.Search -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f), placeholder = { Text("Search YouTube") })
                Button(enabled = !loading && query.isNotBlank(), onClick = {
                    failure = null; emptyNote = null; loading = true
                    scope.launch {
                        applyList(YouTube.search(query.trim()), whenEmpty = "No results for that search.")
                        loading = false
                    }
                }) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Search, contentDescription = "Search")
                }
            }
            YtMode.Subscriptions -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                items(subscriptions, key = { it.url }) { sub ->
                    SuggestionChip(
                        onClick = {
                            failure = null; emptyNote = null; loading = true; options = null; playingUrl = null
                            scope.launch {
                                applyList(YouTube.channelVideos(sub.url), whenEmpty = "${sub.name} has no recent videos.")
                                loading = false
                            }
                        },
                        label = { Text(sub.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            YtMode.Home -> Unit
        }

        failure?.let { FailureNote(it) }
        emptyNote?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        Row(Modifier.fillMaxSize()) {
            if (!FullscreenController.active) {
                Box(Modifier.width(360.dp).fillMaxHeight()) {
                    if (loading) {
                        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(results, key = { it.url }) { r ->
                                Column(Modifier.fillMaxWidth().clickable { play(r.url) }.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                    Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    if (r.uploader.isNotBlank()) Text(r.uploader, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = if (FullscreenController.active) 0.dp else 12.dp)) {
                val opts = options
                val playback = opts?.playbacks?.getOrNull(qualityIndex)
                when {
                    loadingStream -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { CircularProgressIndicator() }
                    playback != null && vlcAvailable -> {
                        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                            VlcVideo(
                                mrl = playback.videoUrl,
                                modifier = Modifier.fillMaxSize(),
                                controller = controller,
                                audioSlaveUrl = playback.audioUrl,
                                startAtMs = resumeMs,
                            )
                        }
                        PlayerControlBar(controller) {
                            QualityPicker(
                                playbacks = opts.playbacks,
                                selectedIndex = qualityIndex,
                                onSelect = { resumeMs = controller.timeMs(); qualityIndex = it },
                            )
                        }
                    }
                    else -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                        Text(
                            if (!vlcAvailable) "Video engine unavailable." else "Pick a video.",
                            color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The quality selector, shown in the control bar's trailing slot.
 *
 * Adaptive entries are marked, because they are the ones whose picture and sound are two separate
 * files joined by libVLC — worth being able to point at if one ever misbehaves.
 */
@Composable
private fun QualityPicker(
    playbacks: List<DesktopPlayback>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = playbacks.getOrNull(selectedIndex)
    Box {
        TextButton(onClick = { open = true }) {
            Text(current?.qualityLabel ?: "Quality", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            playbacks.forEachIndexed { index, playback ->
                DropdownMenuItem(
                    text = {
                        Text(
                            playback.qualityLabel + if (playback.isAdaptive) "  ·  adaptive" else "",
                            fontWeight = if (index == selectedIndex) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = { onSelect(index); open = false },
                )
            }
        }
    }
}
