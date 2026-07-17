package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The IPTV section's Nova-style "red edition" visual language (redesign T1). One palette + a handful
 * of shared building blocks, so no leaf screen ever hardcodes a color — the whole IPTV redesign
 * (spec: docs/superpowers/specs/2026-07-17-iptv-nova-redesign-design.md §2) derives from here.
 */
object IptvPalette {
    val AccentRed = Color(0xFFE50914)
    val AccentDeep = Color(0xFFB00610)
    val BgTop = Color(0xFF0B0B0F)
    val BgBottom = Color(0xFF3A0A12)
    val SidebarBlack = Color(0xFF000000)
    val CardWhite = Color.White.copy(alpha = 0.10f)
    val TextPrimary = Color.White
    val TextSecondary = Color.White.copy(alpha = 0.7f)
}

/** Full-screen near-black→deep-crimson gradient backdrop every IPTV screen sits on. */
@Composable
fun IptvGradientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(IptvPalette.BgTop, IptvPalette.BgBottom))),
        content = content,
    )
}

/** The NourTube brand mark (red N tile + wordmark) — stands where Nova's logo stood in the reference UI. */
@Composable
fun NourTubeLogo(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(IptvPalette.AccentRed),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "N",
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = "NourTube",
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Nova's translucent "frosted" rounded card/pill, optionally clickable. */
@Composable
fun IptvFrostedCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(IptvPalette.CardWhite)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/** Primary action button: red gradient pill with white text (Nova's "Play - S1:E1" treatment). */
@Composable
fun IptvPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.horizontalGradient(listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep)))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Five-star rating row: filled count = rating rounded, red on dim (Nova's detail/episode stars). */
@Composable
fun IptvStarRating(rating5: Float?, modifier: Modifier = Modifier) {
    val filled = rating5?.roundToInt()?.coerceIn(0, 5) ?: 0
    Row(modifier = modifier) {
        repeat(5) { index ->
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = if (index < filled) IptvPalette.AccentRed else IptvPalette.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
