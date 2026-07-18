package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.geometry.Offset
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
    /** Warm gold sibling accent (Round 12 polish): ratings, watched-progress, feature highlights. */
    val AccentGold = Color(0xFFFFC107)
    val BgTop = Color(0xFF0B0B0F)
    /** Mid stop for the Round 12 richer background (deep plum between near-black and crimson). */
    val BgMid = Color(0xFF1A0D1E)
    val BgBottom = Color(0xFF3A0A12)
    val SidebarBlack = Color(0xFF000000)
    val CardWhite = Color.White.copy(alpha = 0.10f)
    /** Hairline stroke that gives frosted surfaces their glass edge (Round 12 polish). */
    val CardStroke = Color.White.copy(alpha = 0.14f)
    val TextPrimary = Color.White
    val TextSecondary = Color.White.copy(alpha = 0.7f)
}

/**
 * Full-screen cinematic backdrop every IPTV screen sits on (Round 12 polish): a three-stop
 * diagonal near-black→plum→crimson gradient with a soft red glow bleeding in from the top corner
 * — depth instead of the old flat two-stop wash, still cheap (two static brushes, no blur).
 */
@Composable
fun IptvGradientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(listOf(IptvPalette.BgTop, IptvPalette.BgMid, IptvPalette.BgBottom)),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(IptvPalette.AccentRed.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(x = 0.85f * 1080f, y = 0f),
                    radius = 900f,
                ),
            ),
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
                .background(Brush.linearGradient(listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep))),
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

/**
 * Nova's translucent "frosted" rounded card/pill, optionally clickable. Round 12 polish: a
 * hairline glass stroke + a faint top-lit vertical sheen so cards read as layered glass.
 */
@Composable
fun IptvFrostedCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.14f), IptvPalette.CardWhite),
                ),
            )
            .border(1.dp, IptvPalette.CardStroke, shape)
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
                // Round 12 polish: gold stars read as "rating" instantly (red stayed too busy
                // against the crimson backdrop).
                tint = if (index < filled) IptvPalette.AccentGold else IptvPalette.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
