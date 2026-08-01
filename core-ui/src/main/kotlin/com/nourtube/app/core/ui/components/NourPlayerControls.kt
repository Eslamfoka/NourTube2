package com.nourtube.app.core.ui.components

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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** off / all / one — the repeat cycle shared by every player. */
enum class NourRepeat { OFF, ALL, ONE }

/**
 * **NourTube's one playback control surface** — the DEFAULT controls of every player (YouTube,
 * IPTV/Live TV) and the layout the media notification mirrors. Stateless: the caller passes the
 * state and the callbacks, so the same look drives any underlying engine (ExoPlayer, libVLC).
 *
 * Composition, top-to-bottom: a **draggable progress bar** with elapsed / remaining time, then the
 * bold high-contrast control row the owner asked for —
 * **repeat · ⏮ · ⏯ (large) · ⏭ · 🔀**.
 *
 * All five buttons are ALWAYS rendered (v1.9.2). Earlier builds hid repeat/⏮/⏭/🔀 whenever their
 * callback was absent, which is how the YouTube player ended up showing only "−10 / pause / +10" —
 * the exact thing the owner rejected. Unavailable skips are now *dimmed*, not removed, so the row
 * never changes shape. [hasPrevious]/[hasNext] control that dimming.
 *
 * The animated waveform this component used to draw is GONE (owner: "waves im not need") — it also
 * took the stray accent-coloured vertical line on the left edge (its first bar) with it.
 *
 * A [durationMs] of 0 or less means live: no seek bar and no times, control row unchanged.
 */
@Composable
fun NourPlayerControls(
    accent: Color,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    hasPrevious: Boolean = true,
    hasNext: Boolean = true,
    repeat: NourRepeat = NourRepeat.OFF,
    onCycleRepeat: () -> Unit = {},
    shuffleOn: Boolean = false,
    onToggleShuffle: () -> Unit = {},
) {
    val dim = Color.White.copy(alpha = 0.45f)
    val disabled = Color.White.copy(alpha = 0.28f)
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
            } else {
                Spacer(Modifier.height(4.dp))
            }

            // The bold control row: repeat · ⏮ · ⏯ · ⏭ · 🔀 — one compact centered group, always
            // all five.
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCycleRepeat) {
                    Icon(
                        if (repeat == NourRepeat.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = when (repeat) {
                            NourRepeat.OFF -> "Repeat off"
                            NourRepeat.ALL -> "Repeat all"
                            NourRepeat.ONE -> "Repeat one"
                        },
                        tint = if (repeat == NourRepeat.OFF) dim else accent,
                        modifier = Modifier.size(26.dp),
                    )
                }
                IconButton(onClick = onSkipPrevious, enabled = hasPrevious) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        "Previous",
                        tint = if (hasPrevious) Color.White else disabled,
                        modifier = Modifier.size(36.dp),
                    )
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
                IconButton(onClick = onSkipNext, enabled = hasNext) {
                    Icon(
                        Icons.Filled.SkipNext,
                        "Next",
                        tint = if (hasNext) Color.White else disabled,
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = onToggleShuffle) {
                    Icon(
                        Icons.Filled.Shuffle,
                        if (shuffleOn) "Shuffle on" else "Shuffle off",
                        tint = if (shuffleOn) accent else dim,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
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
