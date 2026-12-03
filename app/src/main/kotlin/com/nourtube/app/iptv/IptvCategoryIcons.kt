package com.nourtube.app.iptv

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FiberNew
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Mosque
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Sd
import androidx.compose.material.icons.outlined.SportsMma
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Every category division gets an icon + signature tint derived from its NAME, so a wall of plain
 * text rows becomes a wall of recognizable tiles. All icons come from the OUTLINED Material set —
 * the unified line style the rest of the app switched to — so no tile looks hand-drawn or alien.
 *
 * Matching is keyword-based over lowercased names and handles BOTH English and Arabic (the user's
 * portal mixes them: "BEIN SPORT HD", "أفلام رمضان", "قنوات إخبارية"…). Most-specific rules first:
 * RECENTLY ADDED before content types ("أفلام اضيفت حديثا" is a recency shelf, not a generic movie
 * shelf), content types before languages ("ENGLISH HORROR 2026" is horror, not English), languages
 * before quality tiers ("ENGLISH MOVIES 2026" is movies, not a 2026 tier). Pure and unit-tested.
 */
data class CategoryVisual(val icon: ImageVector, val tint: Color)

fun categoryVisual(id: String, name: String): CategoryVisual {
    when (id) {
        SPECIAL_ALL -> return CategoryVisual(Icons.Outlined.GridView, IptvPalette.AccentRed)
        SPECIAL_FAVOURITES -> return CategoryVisual(Icons.Outlined.Star, IptvPalette.AccentGold)
        SPECIAL_HISTORY -> return CategoryVisual(Icons.Outlined.History, Color(0xFF29B6F6))
        SPECIAL_CONTINUE -> return CategoryVisual(Icons.Outlined.PlayArrow, IptvPalette.AccentGold)
        SPECIAL_RECENT -> return CategoryVisual(Icons.Outlined.NewReleases, Color(0xFF00BFA5))
    }
    val n = name.lowercase()
    return CATEGORY_RULES.firstOrNull { rule -> rule.keywords.any { it in n } }?.visual
        ?: CategoryVisual(Icons.Outlined.Tv, IptvPalette.TextSecondary)
}

private class CategoryRule(val keywords: List<String>, val visual: CategoryVisual)

private val CATEGORY_RULES = listOf(
    // Recency shelves first — "أفلام اضيفت حديثا" / "RECENTLY ADDED" must not fall through to
    // movies. No bare English "new" keyword: "NOVA NEWS" contains " new" as a substring and
    // would be misread as a recency shelf.
    CategoryRule(
        listOf("اضيفت", "أضيفت", "حديثا", "حديثاً", "recently"),
        CategoryVisual(Icons.Outlined.FiberNew, Color(0xFF00BFA5)),
    ),
    // Combat sports before the generic sports match ("WWE" must not fall through to soccer).
    CategoryRule(
        listOf("wwe", "ufc", "mma", "wrestl", "مصارع"),
        CategoryVisual(Icons.Outlined.SportsMma, Color(0xFFD32F2F)),
    ),
    CategoryRule(
        listOf("sport", "bein", "ssc", "koora", "kora", "كور", "رياض", "سبورت"),
        CategoryVisual(Icons.Outlined.SportsSoccer, IptvPalette.AccentRed),
    ),
    // Genres before the generic movie/series match — "ENGLISH HORROR 2026" is horror.
    CategoryRule(
        listOf("horror", "رعب"),
        CategoryVisual(Icons.Outlined.NightsStay, Color(0xFF6A3FB5)),
    ),
    CategoryRule(
        listOf("action", "اكشن", "أكشن"),
        CategoryVisual(Icons.Outlined.LocalFireDepartment, Color(0xFFE64A19)),
    ),
    CategoryRule(
        listOf("comedy", "كوميد", "مضحك"),
        CategoryVisual(Icons.Outlined.Theaters, Color(0xFFF9A825)),
    ),
    CategoryRule(
        listOf("drama", "دراما", "series", "مسلسل"),
        CategoryVisual(Icons.Outlined.Theaters, Color(0xFF00BFA5)),
    ),
    CategoryRule(
        listOf("movie", "cinema", "film", "افلام", "أفلام", "فيلم", "سينما"),
        CategoryVisual(Icons.Outlined.Movie, Color(0xFF3D5AFE)),
    ),
    CategoryRule(
        listOf("kid", "child", "cartoon", "اطفال", "أطفال", "كرتون"),
        CategoryVisual(Icons.Outlined.ChildCare, Color(0xFFFFB300)),
    ),
    CategoryRule(
        listOf("news", "اخبار", "أخبار", "إخبار"),
        CategoryVisual(Icons.Outlined.Newspaper, Color(0xFF29B6F6)),
    ),
    CategoryRule(
        listOf("islam", "إسلام", "اسلام", "quran", "قرآن", "قران", "دين", "مكه", "مكة"),
        CategoryVisual(Icons.Outlined.Mosque, Color(0xFF2E7D32)),
    ),
    CategoryRule(
        listOf("music", "اغاني", "أغاني", "طرب", "موسيق"),
        CategoryVisual(Icons.Outlined.MusicNote, Color(0xFFAB47BC)),
    ),
    CategoryRule(
        listOf("doc", "وثائق"),
        CategoryVisual(Icons.Outlined.Explore, Color(0xFFFF7043)),
    ),
    // Languages — after every content type so "ENGLISH MOVIES 2026" stays movies.
    CategoryRule(
        listOf("english", "انجليزي", "إنجليزي", "اجنبي", "أجنبي", "foreign", "franç", "french", "hindi", "هندي"),
        CategoryVisual(Icons.Outlined.Language, Color(0xFF5C6BC0)),
    ),
    CategoryRule(
        listOf("arabic", "عربي"),
        CategoryVisual(Icons.Outlined.Translate, Color(0xFF8D6E63)),
    ),
    // Countries/regions — after content types so "قنوات مصر أفلام" stays movies.
    CategoryRule(
        listOf(
            "egypt", "مصر", "saudi", "سعود", "arab", "عرب", "turk", "ترك", "maroc", "مغرب",
            "syria", "سوري", "leban", "لبنان", "iraq", "عراق", "gulf", "خليج",
        ),
        CategoryVisual(Icons.Outlined.Public, IptvPalette.AccentGold),
    ),
    // Quality tiers LAST among specifics — many portals name whole categories by tier.
    CategoryRule(
        listOf("4k", "uhd"),
        CategoryVisual(Icons.Outlined.HighQuality, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("fhd", "full hd"),
        CategoryVisual(Icons.Outlined.Hd, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("hd", "hq", "high"),
        CategoryVisual(Icons.Outlined.Hd, Color(0xFF90A4AE)),
    ),
    CategoryRule(
        listOf("sd", "low", "mini", "512", "1m", "2m"),
        CategoryVisual(Icons.Outlined.Sd, Color(0xFF90A4AE)),
    ),
)
