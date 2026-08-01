package com.nourtube.app.core.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.sin

/** off / all / one — the repeat cycle shared by every player. */
enum class NourRepeat { OFF, ALL, ONE }

/**
 * **NourTube's one playback control surface** — the design language used by every player (YouTube,
 * IPTV/Live TV, and, in a slimmer form, the mini-player). Stateless: the caller passes the state and
 * the callbacks, so the same look drives any underlying engine (ExoPlayer, libVLC).
 *
 * The composition, top-to-bottom, mirrors the reference music-player: an animated **waveform**, a
 * **draggable progress bar** with elapsed / remaining time, then a bold high-contrast control row —
 * **repeat · ⏮ · ⏯ (large) · ⏭ · 🔀**. Optional pieces (waveform, repeat, shuffle) hide when their
 * callback is null / disabled. A [durationMs] of 0 or less means live (no seek bar / times).
 */
@Composable
fun NourPlayerControls(
    accent: Color,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipBack: () -> Unit,
    onSkipForward: () -> Unit,
    modifier: Modifier = Modifier,
    showWaveform: Boolean = true,
    repeat: NourRepeat? = null,
    onCycleRepeat: (() -> Unit)? = null,
    shuffleOn: Boolean = false,
    onToggleShuffle: (() -> Unit)? = null,
) {
    val dim = Color.White.copy(alpha = 0.45f)
    // Centered, width-capped panel so in landscape the controls form one compact group (like the
    // reference) instead of stretching edge-to-edge across the whole screen.
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Column(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        if (showWaveform) {
            NourWaveform(
                progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                playing = isPlaying,
                accent = accent,
                modifier = Modifier.fillMaxWidth().height(36.dp),
            )
            Spacer(Modifier.height(2.dp))
        }

        // Progress bar + times — only for seekable content (live has no fixed duration).
        if (durationMs > 0) {
            var scrubbing by remember { mutableStateOf(false) }
            var scrubValue by remember { mutableStateOf(0f) }
            val fraction = if (scrubbing) scrubValue else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            Slider(
                value = fraction,
                onValueChange = { scrubbing = true; scrubValue = it },
                onValueChangeFinished = { onSeekTo((scrubValue * durationMs).toLong()); scrubbing = false },
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(formatTime(positionMs), color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                // Remaining time, like the reference — "-3:20".
                Text("-" + formatTime((durationMs - positionMs).coerceAtLeast(0)), color = Color.White, fontSize = 12.sp)
            }
        }

        // The bold control row: repeat · ⏮ · ⏯ · ⏭ · 🔀 — one compact centered group.
        Row(
            modifier = Modifier.padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (repeat != null && onCycleRepeat != null) {
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        if (repeat == NourRepeat.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Repeat",
                        tint = if (repeat == NourRepeat.OFF) dim else accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            IconButton(onClick = onSkipBack) {
                Icon(Icons.Filled.Replay10, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            // Large, high-contrast play/pause — the anchor of the row.
            Box(
                modifier = Modifier.size(64.dp),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(onClick = onPlayPause, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (isPlaying) "Pause" else "Play",
                        tint = accent,
                        modifier = Modifier.size(52.dp),
                    )
                }
            }
            IconButton(onClick = onSkipForward) {
                Icon(Icons.Filled.Forward10, "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(34.dp))
            }
            if (onToggleShuffle != null) {
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Filled.Shuffle,
                        "Shuffle",
                        tint = if (shuffleOn) accent else dim,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
      }
    }
}

/**
 * The animated equalizer/waveform bar — NourTube's playback signature. Decorative (a smooth animated
 * wave, not a live audio FFT; libVLC/ExoPlayer expose no cheap sample buffer, and that's how most
 * music UIs draw it). Bars up to [progress] use [accent]; the rest are dimmed. Freezes when paused.
 */
@Composable
fun NourWaveform(
    progress: Float,
    playing: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    bars: Int = 56,
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    val seeds = remember(bars) { FloatArray(bars) { (sin(it * 12.9898f) * 43758.5f).let { v -> abs(v - v.toInt()) } } }
    Canvas(modifier = modifier) {
        val n = bars.coerceAtLeast(1)
        val gap = size.width / n
        val barW = gap * 0.45f
        val midY = size.height / 2f
        val played = (progress.coerceIn(0f, 1f) * n).toInt()
        for (i in 0 until n) {
            val a = if (playing) (sin(phase + seeds[i] * 6.283f) * 0.5f + 0.5f) else 0.3f
            val h = (0.14f + 0.86f * (0.3f + 0.7f * seeds[i]) * a) * size.height
            val x = i * gap + (gap - barW) / 2f
            drawRoundRect(
                color = if (i <= played) accent else accent.copy(alpha = 0.25f),
                topLeft = Offset(x, midY - h / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW, barW),
            )
        }
    }
}

/** milliseconds → m:ss (or h:mm:ss). Shared by every player + the time labels above. */
fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
