package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A full-screen player laid over the current screen — used by Movies and Series. Shows the VLCJ
 * surface with a title bar, and buttons to take a **screenshot** and **download** what's playing.
 */
@Composable
fun PlayerOverlay(url: String, title: String, vlcAvailable: Boolean, onClose: () -> Unit) {
    val controller = rememberVlcController()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var timeMs by remember { mutableStateOf(0L) }
    var lengthMs by remember { mutableStateOf(0L) }

    // Poll the player twice a second to keep the seek bar and play/pause state in sync.
    LaunchedEffect(url) {
        while (true) {
            if (!dragging) {
                position = controller.position()
                playing = controller.isPlaying()
                timeMs = controller.timeMs()
                lengthMs = controller.lengthMs()
            }
            delay(500)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (vlcAvailable) {
            VlcVideo(url, Modifier.fillMaxSize(), controller)
        } else {
            Text(
                "Install VLC to play.",
                color = Color.White.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }

        Row(
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
            Text(
                title,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                enabled = vlcAvailable,
                onClick = {
                    val file = MediaFiles.screenshotFile()
                    status = if (controller.snapshot(file)) "Screenshot saved: ${file.name}" else "Screenshot failed"
                },
            ) { Icon(Icons.Filled.PhotoCamera, contentDescription = "Screenshot", tint = Color.White) }
            IconButton(
                enabled = !downloading,
                onClick = {
                    downloading = true
                    progress = 0
                    status = "Downloading…"
                    val ext = url.substringAfterLast('.', "mp4").substringBefore('?').ifBlank { "mp4" }.take(5)
                    val target = MediaFiles.downloadFile(title, ext)
                    scope.launch {
                        val ok = Downloader.download(url, target) { read, total ->
                            progress = if (total > 0) ((read * 100) / total).toInt() else 0
                        }
                        downloading = false
                        status = if (ok) "Saved: NourTube/Downloads/${target.name}" else "Download failed (a live/HLS stream can't be saved directly)."
                    }
                },
            ) { Icon(Icons.Filled.Download, contentDescription = "Download", tint = Color.White) }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)),
        ) {
            val note = if (downloading) "Downloading… $progress%" else status
            note?.let {
                Text(
                    it,
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    textAlign = TextAlign.Center,
                )
            }
            // Seek bar only means something for VOD (a live stream reports no length).
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                IconButton(enabled = vlcAvailable, onClick = { controller.togglePause(); playing = !playing }) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = Color.White,
                    )
                }
                Text(formatTime(timeMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = position,
                    onValueChange = { dragging = true; position = it },
                    onValueChangeFinished = { controller.setPosition(position); dragging = false },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(formatTime(lengthMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** milliseconds → m:ss (or h:mm:ss). */
private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
