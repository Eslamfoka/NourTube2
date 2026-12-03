package com.nourtube.app.iptv

/**
 * Real logos for TV-brand groups (owner request, build 1032 feedback): "OSN", "MBC", "ROTANA",
 * "ART", "AL MAJD", "BEIN MOVIES" and friends show the brand's own logo instead of a generic icon.
 *
 * The logos are fetched at runtime (cached by Coil) from the public feed repo
 * Eslamfoka/NourTube2-apk/logos, a copy of publicly published brand logos (Wikimedia Commons and the
 * open tv-logo/tv-logos collection). If a logo cannot be fetched the tile falls back to its normal
 * icon, so a missing network never leaves a blank tile. Matching is whole-word on the group name, so
 * "ARTE" or "SMART" never match "ART". Pure and unit-tested.
 */
private const val LOGO_BASE = "https://raw.githubusercontent.com/Eslamfoka/NourTube2-apk/main/logos/"

private val LOGO_WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

fun brandLogoUrl(name: String): String? {
    val words = name.lowercase().split(LOGO_WORD_SPLIT).filter { it.isNotBlank() }.toSet()
    fun has(vararg w: String) = w.any { it in words }
    val file = when {
        has("bein") && has("movies", "movie") -> "bein-movies"
        has("bein") && has("4k") -> "bein-4k"
        has("bein") -> "bein"
        has("osn") -> "osn"
        has("mbc") -> "mbc"
        has("rotana", "\u0631\u0648\u062A\u0627\u0646\u0627") -> "rotana"
        has("majd", "almajd", "\u0627\u0644\u0645\u062C\u062F") -> "almajd"
        has("art") -> "art"
        // NoVa (Wikimedia Commons logo) with a graduation-cap badge for the educational bouquet.
        has("nova") && (has("educational", "education", "edu") || name.contains("\u062A\u0639\u0644\u064A\u0645")) -> "nova-edu"
        has("status") -> "status"
        // Any "Arabic" group without a better brand logo: Palestine + Jerusalem ringed by Arab flags.
        words.any { it.startsWith("arab") || it.startsWith("\u0639\u0631\u0628") } -> "arabic-palestine"
        else -> null
    } ?: return null
    return "$LOGO_BASE$file.png"
}
