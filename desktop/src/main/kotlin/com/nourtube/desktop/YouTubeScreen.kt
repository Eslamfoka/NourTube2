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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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

/**
 * YouTube — search and play via NewPipeExtractor + libVLC. Experimental: YouTube changes its internals
 * often, so extraction can fail; when it does the screen says so rather than breaking.
 */
@Composable
fun YouTubeScreen(vlcAvailable: Boolean) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<YtResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var loadingStream by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val subscriptions = remember { Subscriptions.bundled }

    Column(Modifier.fillMaxSize()) {
        Text("YouTube", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.weight(1f), placeholder = { Text("Search YouTube") },
            )
            Button(
                onClick = {
                    note = null
                    searching = true
                    scope.launch {
                        results = YouTube.search(query.trim())
                        searching = false
                        if (results.isEmpty()) note = "No results — YouTube extraction may be temporarily blocked."
                    }
                },
                enabled = !searching && query.isNotBlank(),
            ) {
                if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Search")
            }
        }
        note?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp)) }

        if (subscriptions.isNotEmpty()) {
            Text(
                "Subscriptions",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) {
                items(subscriptions, key = { it.url }) { sub ->
                    SuggestionChip(
                        onClick = {
                            note = null
                            searching = true
                            currentUrl = null
                            scope.launch {
                                results = YouTube.channelVideos(sub.url)
                                searching = false
                                if (results.isEmpty()) note = "Couldn't load ${sub.name}."
                            }
                        },
                        label = { Text(sub.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }

        Row(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.width(360.dp).fillMaxHeight()) {
                items(results, key = { it.url }) { r ->
                    Column(
                        Modifier.fillMaxWidth()
                            .clickable {
                                note = null
                                loadingStream = true
                                currentUrl = null
                                scope.launch {
                                    val s = YouTube.streamUrl(r.url)
                                    loadingStream = false
                                    if (s != null) currentUrl = s else note = "Couldn't play that video."
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (r.uploader.isNotBlank()) {
                            Text(r.uploader, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().padding(start = 12.dp).background(Color.Black), Alignment.Center) {
                val url = currentUrl
                when {
                    loadingStream -> CircularProgressIndicator()
                    url != null && vlcAvailable -> VlcVideo(url, Modifier.fillMaxSize())
                    else -> Text(
                        if (!vlcAvailable) "Install VLC to play." else "Search and pick a video.",
                        color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
                    )
                }
            }
        }
    }
}
