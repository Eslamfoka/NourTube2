package com.nourtube.app.tiktok

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * A single TikTok video resolved from a page's embedded data (Round 10). [playUrl] is the direct
 * mp4 the app can play + download (TikTok's `playAddr`/`downloadAddr`); [author] is the @handle,
 * [description] the caption, [coverUrl] the poster.
 */
data class TikTokVideo(
    val id: String,
    val description: String,
    val author: String,
    val playUrl: String,
    val coverUrl: String?,
) {
    /** The canonical web URL for this video (for share + re-open). */
    val webUrl: String get() = "https://www.tiktok.com/@$author/video/$id"
}

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Pulls the JSON blob TikTok embeds in its web pages. Modern pages use
 * `<script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">...</script>`; older
 * ones use `<script id="SIGI_STATE" type="application/json">...</script>` (or `window['SIGI_STATE']=`).
 * Returns the raw JSON string, or null if neither is present. Tolerant of attribute ordering.
 */
fun extractTikTokEmbeddedJson(html: String): String? {
    scriptById(html, "__UNIVERSAL_DATA_FOR_REHYDRATION__")?.let { return it }
    scriptById(html, "SIGI_STATE")?.let { return it }
    // window['SIGI_STATE']={...}; assignment form.
    val marker = "window['SIGI_STATE']="
    val start = html.indexOf(marker)
    if (start >= 0) {
        val jsonStart = start + marker.length
        val end = matchingBraceEnd(html, jsonStart)
        if (end > jsonStart) return html.substring(jsonStart, end)
    }
    return null
}

private fun scriptById(html: String, id: String): String? {
    val idIdx = html.indexOf("id=\"$id\"")
    if (idIdx < 0) return null
    val open = html.indexOf('>', idIdx)
    if (open < 0) return null
    val close = html.indexOf("</script>", open)
    if (close < 0) return null
    return html.substring(open + 1, close).trim()
}

/** Returns the index just past the matching '}' for the '{' at or after [from], or -1. */
private fun matchingBraceEnd(text: String, from: Int): Int {
    var depth = 0
    var started = false
    var i = from
    while (i < text.length) {
        when (text[i]) {
            '{' -> { depth++; started = true }
            '}' -> {
                depth--
                if (started && depth == 0) return i + 1
            }
        }
        i++
    }
    return -1
}

/**
 * Parses every TikTok video found anywhere in the embedded [json] (Round 10). Rather than depend on
 * TikTok's exact (and frequently-changing) nesting, this recursively scans for any object shaped
 * like an `itemStruct`: it has a `video` object carrying a play URL, an `author`, and an `id`. That
 * resilience is deliberate — the paths move, the shape doesn't. Deduped by id, page order preserved.
 */
fun parseTikTokItems(json: String): List<TikTokVideo> {
    val root = runCatching { lenientJson.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
    val out = LinkedHashMap<String, TikTokVideo>()
    scanForItems(root, out)
    return out.values.toList()
}

private fun scanForItems(element: JsonElement, out: LinkedHashMap<String, TikTokVideo>) {
    when (element) {
        is JsonObject -> {
            toTikTokVideo(element)?.let { if (it.id.isNotBlank()) out.putIfAbsent(it.id, it) }
            element.values.forEach { scanForItems(it, out) }
        }
        is JsonArray -> element.forEach { scanForItems(it, out) }
        else -> Unit
    }
}

/** Builds a [TikTokVideo] from an itemStruct-shaped object, or null if it isn't one. */
private fun toTikTokVideo(obj: JsonObject): TikTokVideo? {
    val video = obj["video"] as? JsonObject ?: return null
    val playUrl = (video["playAddr"] ?: video["downloadAddr"] ?: video["play_addr"]).str()
        .takeIf { it.startsWith("http") } ?: return null
    val id = obj["id"].str().ifBlank { return null }
    val author = when (val a = obj["author"]) {
        is JsonObject -> a["uniqueId"].str().ifBlank { a["unique_id"].str() }
        is JsonPrimitive -> a.contentOrNull.orEmpty()
        else -> ""
    }
    return TikTokVideo(
        id = id,
        description = obj["desc"].str(),
        author = author,
        playUrl = playUrl,
        coverUrl = (video["cover"] ?: video["originCover"] ?: video["dynamicCover"]).str().takeIf { it.isNotBlank() },
    )
}

/** Convenience: extract the embedded JSON from an HTML page and parse its items in one call. */
fun parseTikTokPage(html: String): List<TikTokVideo> =
    extractTikTokEmbeddedJson(html)?.let(::parseTikTokItems).orEmpty()

/**
 * Parses a public no-watermark resolver response (tikwm-style `{"code":0,"data":{...}}`) into a
 * [TikTokVideo] (Round 11). Prefers the HD no-watermark URL, then the SD no-watermark, then the
 * watermarked play URL. Returns null on any error/non-zero code. This is the reliable path since
 * TikTok's own site blocks anonymous scraping (WAF) — resolving a single pasted/shared link works.
 */
fun parseResolverResponse(json: String): TikTokVideo? {
    val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    if (root["code"].str() != "0" && (root["code"] as? JsonPrimitive)?.contentOrNull != "0") {
        // code may be numeric 0; accept both "0" string and 0 number.
        if ((root["code"] as? JsonPrimitive)?.contentOrNull != "0") return null
    }
    val data = root["data"] as? JsonObject ?: return null
    // tikwm frequently returns RELATIVE media paths ("/video/media/play/….mp4") unless hd=1 —
    // rejecting those was the Round 11 on-device "couldn't resolve any link" bug. Absolute them.
    val playUrl = listOf("hdplay", "play", "wmplay")
        .firstNotNullOfOrNull { key -> data[key].str().absoluteTikwmUrlOrNull() }
        ?: return null
    val author = (data["author"] as? JsonObject)?.let { it["unique_id"].str().ifBlank { it["nickname"].str() } }
        .orEmpty()
    return TikTokVideo(
        id = data["id"].str().ifBlank { "resolved" },
        description = data["title"].str(),
        author = author,
        playUrl = playUrl,
        coverUrl = (data["cover"] ?: data["origin_cover"]).str().absoluteTikwmUrlOrNull(),
    )
}

/** Absolutes tikwm's relative media paths against its host; null for blank/other junk. */
private fun String.absoluteTikwmUrlOrNull(): String? = when {
    startsWith("http") -> this
    startsWith("/") -> "https://www.tikwm.com$this"
    else -> null
}

private fun JsonElement?.str(): String = when (this) {
    is JsonPrimitive -> contentOrNull ?: ""
    else -> ""
}
