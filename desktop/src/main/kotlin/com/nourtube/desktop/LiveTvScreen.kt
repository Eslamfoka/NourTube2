package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Live TV (Nour TV / IPTV). MVP: paste a stream URL — an Xtream `.../live/…` link, an `.m3u8`, or a
 * direct `.ts` — and play it through libVLC. The full channel list + bundled Xtream login (the
 * Android app's real Nour TV flow) is the next layer on top of this playback core.
 */
@Composable
fun LiveTvScreen(vlcAvailable: Boolean) {
    var url by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Live TV", style = MaterialTheme.typography.headlineMedium)

        if (!vlcAvailable) {
            Text(
                "VLC isn't installed on this PC, so streams can't play yet. Install VLC from " +
                    "videolan.org (free), then restart NourTube — it uses VLC's engine under the hood.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Stream URL — Xtream live link, .m3u8, or .ts") },
            )
            Button(
                onClick = { if (url.isNotBlank()) playing = url.trim() },
                enabled = vlcAvailable && url.isNotBlank(),
            ) { Text("Play") }
        }

        Box(
            modifier = Modifier.fillMaxWidth().weight(1f).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val current = playing
            if (current != null) {
                VlcVideo(current, Modifier.fillMaxSize())
            } else {
                Text(
                    "Enter a stream URL and press Play.",
                    color = Color.White.copy(alpha = 0.6f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            }
        }
    }
}
