package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

/**
 * The picture inside a division tile's medallion (Round 32): a real image wherever one exists,
 * the drawn vector icon only as a last resort. Order: brand logo (OSN, MBC, ...), country flag,
 * a representative poster from the category's own content (movies / series), then the icon.
 * An image that fails to load falls back to the icon, so a tile is never blank.
 */
@Composable
internal fun TileMedallionContent(
    visual: CategoryVisual,
    logoUrl: String?,
    flag: String?,
    posterUrl: String?,
    iconSize: Int = 24,
    yearLabel: String? = null,
) {
    @Composable
    fun fallbackIcon() = Icon(visual.icon, null, tint = visual.tint, modifier = Modifier.size(iconSize.dp))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
    when {
        logoUrl != null -> Box(
            Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.92f)).padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            SubcomposeAsyncImage(
                model = logoUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                loading = { fallbackIcon() },
                error = { fallbackIcon() },
            )
        }
        flag != null -> Text(flag, fontSize = 22.sp)
        posterUrl != null -> SubcomposeAsyncImage(
            model = posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { fallbackIcon() } },
            error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { fallbackIcon() } },
        )
        else -> fallbackIcon()
    }
    if (yearLabel != null) {
        // The year, so 2024 / 2025 / 2026 groups can be told apart at a glance.
        Text(
            text = yearLabel,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(vertical = 1.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
    }
}
