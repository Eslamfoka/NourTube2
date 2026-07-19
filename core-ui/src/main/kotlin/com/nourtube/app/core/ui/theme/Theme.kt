package com.nourtube.app.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
    background = NourTubeBackground,
    surface = NourTubeSurface,
)

/**
 * NourTube is a dark-identity video app (OTT screens, black TikTok feed, crimson IPTV) — Round 13
 * pins the DARK scheme unconditionally. Following the system light mode painted default pale
 * Material surfaces (lavender nav bar, purple status bar) under the dark content, the single
 * loudest visual inconsistency on device.
 */
@Composable
fun NourTubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, typography = NourTubeTypography, content = content)
}
