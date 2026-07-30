package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * The shared player control bar used by every player (Live TV, YouTube, Movies, Series) so they all
 * behave like the phone: −10s, play/pause, +10s, stop, a live time/seek bar, and a slot for
 * screen-specific extras (screenshot, download, record).
 */
@Composable
fun PlayerControlBar(
    controller: VlcController,
    modifier: Modifier = Modifier,
    extra: @Composable RowScope.() -> Unit = {},
) {
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var timeMs by remember { mutableStateOf(0L) }
    var lengthMs by remember { mutableStateOf(0L) }

    LaunchedEffect(Unit) {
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

    Row(
        modifier = modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(onClick = { controller.skip(-10_000) }) {
            Icon(Icons.Filled.Replay10, contentDescription = "Back 10s", tint = Color.White)
        }
        IconButton(onClick = { controller.togglePause(); playing = !playing }) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = "Play/Pause", tint = Color.White)
        }
        IconButton(onClick = { controller.skip(10_000) }) {
            Icon(Icons.Filled.Forward10, contentDescription = "Forward 10s", tint = Color.White)
        }
        IconButton(onClick = { controller.stop() }) {
            Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White)
        }
        Text(formatTime(timeMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
        Slider(
            value = position,
            onValueChange = { dragging = true; position = it },
            onValueChangeFinished = { controller.setPosition(position); dragging = false },
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
        )
        Text(formatTime(lengthMs), color = Color.White, style = MaterialTheme.typography.labelSmall)
        extra()
        IconButton(onClick = { FullscreenController.toggle() }) {
            Icon(
                if (FullscreenController.active) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                contentDescription = if (FullscreenController.active) "Exit fullscreen" else "Fullscreen",
                tint = Color.White,
            )
        }
    }
}

/** milliseconds → m:ss (or h:mm:ss). */
fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
