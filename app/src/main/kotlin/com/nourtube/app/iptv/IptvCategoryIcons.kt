package com.nourtube.app.iptv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mosque
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sd
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.Tv
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Round 14 "screening-room doors": every sidebar category gets an icon + signature tint derived
 * from its NAME, so a wall of plain text rows becomes a wall of recognizable doors. Matching is
 * keyword-based over lowercased names and handles BOTH English and Arabic (the user's portal mixes
 * them: "BEIN SPORT HD", "أفلام رمضان", "قنوات إخبارية"…). Most-specific rules first — "WWE" wins
 * over the generic sports match, content types win over quality tiers ("BEIN SPORT HD" is sports,
 * not an HD tier). Pure and unit-tested.
 */
data class CategoryVisual(val icon: ImageVector, val tint: Color)

fun categoryVisual(id: String, name: String): CategoryVisual {
    when (id) {
        SPECIAL_ALL -> return CategoryVisual(Icons.Filled.GridView, IptvPalette.AccentRed)
        SPECIAL_FAVOURITES -> return CategoryVisual(Icons.Filled.Star, IptvPalette.AccentGold)
        SPECIAL_HISTORY -> return CategoryVisual(Icons.Filled.History, Color(0xFF29B6F6))
        SPECIAL_CONTINUE -> return CategoryVisual(Icons.Filled.PlayArrow, IptvPalette.AccentGold)
        SPECIAL_RECENT -> return CategoryVisual(Icons.Filled.NewReleases, Color(0xFF00BFA5))
    }
    val n = name.lowercase()
    return CATEGORY_RULES.firstOrNull { rule -> rule.keywords.any { it in n } }?.visual
        ?: CategoryVisual(Icons.Filled.Tv, IptvPalette.TextSecondary)
}

private class CategoryRule(val keywords: List<String>, val visual: CategoryVisual)

private val CATEGORY_RULES = listOf(
    // Combat sports before the generic sports match ("WWE" must not fall through to soccer).
    CategoryRule(
        listOf("wwe", "ufc", "mma", "wrestl", "مصارع"),
        CategoryVisual(Icons.Filled.SportsMma, Color(0xFFD32F2F)),
    ),
    CategoryRule(
        listOf("sport", "bein", "ssc", "koora", "kora", "كور", "رياض", "سبورت"),
        CategoryVisual(Icons.Filled.SportsSoccer, IptvPalette.AccentRed),
    ),
    CategoryRule(
        listOf("movie", "cinema", "film", "افلام", "أفلام", "فيلم", "سينما"),
        CategoryVisual(Icons.Filled.Movie, Color(0xFF3D5AFE)),
    ),
    CategoryRule(
        listOf("series", "مسلسل"),
        CategoryVisual(Icons.Filled.Theaters, Color(0xFF00BFA5)),
    ),
    CategoryRule(
        listOf("kid", "child", "cartoon", "اطفال", "أطفال", "كرتون"),
        CategoryVisual(Icons.Filled.ChildCare, Color(0xFFFFB300)),
    ),
    CategoryRule(
        listOf("news", "اخبار", "أخبار", "إخبار"),
        CategoryVisual(Icons.Filled.Newspaper, Color(0xFF29B6F6)),
    ),
    CategoryRule(
        listOf("islam", "إسلام", "اسلام", "quran", "قرآن", "قران", "دين", "مكه", "مكة"),
        CategoryVisual(Icons.Filled.Mosque, Color(0xFF2E7D32)),
    ),
    CategoryRule(
        listOf("music", "اغاني", "أغاني", "طرب", "موسيق"),
        CategoryVisual(Icons.Filled.MusicNote, Color(0xFFAB47BC)),
    ),
    CategoryRule(
        listOf("doc", "وثائق"),
        CategoryVisual(Icons.Filled.Explore, Color(0xFFFF7043)),
    ),
    // Countries/regions — after content types so "قنوات مصر أفلام" stays movies.
    CategoryRule(
        listOf(
            "egypt", "مصر", "saudi", "سعود", "arab", "عرب", "turk", "ترك", "maroc", "مغرب",
            "syria", "سوري", "leban", "لبنان", "iraq", "عراق", "gulf", "خليج",
        ),
        CategoryVisual(Icons.Filled.Public, IptvPalette.AccentGold),
    ),
    // Quality tiers LAST among specifics — many portals name whole categories by tier.
    CategoryRule(
        listOf("4k", "uhd"),
        CategoryVisual(Icons.Filled.HighQuality, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("fhd", "full hd"),
        CategoryVisual(Icons.Filled.Hd, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("hd", "hq", "high"),
        CategoryVisual(Icons.Filled.Hd, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("sd", "low", "mini", "512", "1m", "2m"),
        CategoryVisual(Icons.Filled.Sd, Color(0xFF90A4AE)),
    ),
)
