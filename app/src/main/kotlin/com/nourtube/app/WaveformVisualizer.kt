package com.nourtube.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.sin

/**
 * The music-player waveform bar from the "Music" player skin — the row of vertical bars that pulse
 * while a video plays, matching the reference screenshot. Decorative (a smooth animated wave, not a
 * live audio FFT — libVLC exposes no cheap sample buffer), which is exactly how most music UIs draw
 * it. Bars past [progress] are dimmed, like a played/unplayed track. Freezes when [playing] is false.
 */
@Composable
fun WaveformVisualizer(
    progress: Float,
    playing: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    bars: Int = 48,
) {
    val transition = rememberInfiniteTransition(label = "waveform")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )
    // A fixed per-bar amplitude offset so the wave looks organic rather than a single sine.
    val seeds = remember(bars) { FloatArray(bars) { (sin(it * 12.9898f) * 43758.5f).let { v -> abs(v - v.toInt()) } } }

    Canvas(modifier = modifier) {
        val n = bars.coerceAtLeast(1)
        val gap = size.width / n
        val barW = gap * 0.5f
        val midY = size.height / 2f
        val playedBars = (progress.coerceIn(0f, 1f) * n).toInt()
        for (i in 0 until n) {
            val animated = if (playing) (sin(phase + seeds[i] * 6.283f) * 0.5f + 0.5f) else 0.35f
            val h = (0.18f + 0.82f * (0.35f + 0.65f * seeds[i]) * animated) * size.height
            val x = i * gap + (gap - barW) / 2f
            val color = if (i <= playedBars) accent else accent.copy(alpha = 0.28f)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, midY - h / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}
