package com.nourtube.app.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
    background = NourTubeBackground,
    surface = NourTubeSurface,
)

private val LightColors = lightColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
)

@Composable
fun NourTubeTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, typography = NourTubeTypography, content = content)
}
