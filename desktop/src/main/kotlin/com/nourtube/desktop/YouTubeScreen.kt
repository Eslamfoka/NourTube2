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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private enum class YtMode(val label: String) { Home("Home"), Subscriptions("Subscriptions"), Search("Search") }

/**
 * YouTube — a **Home** feed (Trending), the owner's **Subscriptions**, and **Search**, as separate
 * modes like the phone app. Picking a video extracts a stream and plays it with the shared controls.
 */
@Composable
fun YouTubeScreen(vlcAvailable: Boolean) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(YtMode.Home) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YtResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadingStream by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val subscriptions = remember { Subscriptions.bundled }
    val controller = rememberVlcController()
    var homeLoaded by remember { mutableStateOf(false) }

    LaunchedEffect(mode) {
        if (mode == YtMode.Home && !homeLoaded) {
            loading = true; note = null
            results = YouTube.trending()
            loading = false; homeLoaded = true
            if (results.isEmpty()) note = "Couldn't load YouTube home."
        }
    }

    fun play(videoUrl: String) {
        note = null; loadingStream = true; currentUrl = null
        scope.launch {
            val s = YouTube.streamUrl(videoUrl)
            loadingStream = false
            if (s != null) currentUrl = s else note = "Couldn't play that video."
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text("YouTube", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            YtMode.entries.forEach { m ->
                FilterChip(selected = mode == m, onClick = { mode = m; note = null }, label = { Text(m.label) })
            }
        }

        when (mode) {
            YtMode.Search -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f), placeholder = { Text("Search YouTube") })
                Button(enabled = !loading && query.isNotBlank(), onClick = {
                    note = null; loading = true
                    scope.launch {
                        results = YouTube.search(query.trim()); loading = false
                        if (results.isEmpty()) note = "No results — YouTube extraction may be temporarily blocked."
                    }
                }) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Search, contentDescription = "Search")
                }
            }
            YtMode.Subscriptions -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                items(subscriptions, key = { it.url }) { sub ->
                    SuggestionChip(
                        onClick = {
                            note = null; loading = true; currentUrl = null
                            scope.launch {
                                results = YouTube.channelVideos(sub.url); loading = false
                                if (results.isEmpty()) note = "Couldn't load ${sub.name}."
                            }
                        },
                        label = { Text(sub.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            YtMode.Home -> Unit
        }
        note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp)) }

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
                val url = currentUrl
                when {
                    loadingStream -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { CircularProgressIndicator() }
                    url != null && vlcAvailable -> {
                        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                            VlcVideo(url, Modifier.fillMaxSize(), controller)
                        }
                        PlayerControlBar(controller)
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
