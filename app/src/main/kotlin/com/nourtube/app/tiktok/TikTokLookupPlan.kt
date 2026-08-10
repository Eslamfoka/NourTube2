package com.nourtube.app.tiktok

import java.net.URLEncoder

/** What the user asked for. Each maps to an ordered list of tikwm endpoints to try. */
enum class TikTokLookup { USER, HASHTAG, KEYWORD, TRENDING }

/**
 * Which tikwm endpoints to try, in order, for a given lookup — extracted as a pure function so the
 * routing rule is testable without a network, the same way [com.nourtube.app.player] keeps its
 * service rules in `foregroundStartOutcome()`.
 *
 * **The rule: every plan must contain at least one endpoint that is not currently walled off, and
 * walled endpoints go LAST rather than being deleted.**
 *
 * Both halves matter. Before this round each lookup had a single endpoint plus a fallback to keyword
 * search; when tikwm put Cloudflare in front of keyword search on 2026-08-10, `@user`, `#hashtag`,
 * keyword search and trending all failed in the same instant, because every fallback pointed at the
 * one endpoint that had just died. Keeping the walled ones last means the app self-heals the day
 * tikwm lifts the challenge, without another release.
 *
 * Measured 2026-08-10 (403 bodies are Cloudflare "Just a moment..." challenge pages — bot
 * protection answering a plain HTTP client, NOT a blocked network):
 *
 * | endpoint               | result | used by |
 * |------------------------|--------|---------|
 * | `/api/feed/list`       | 200    | trending |
 * | `/api/challenge/posts` | 200    | hashtag, and every fallback |
 * | `/api/feed/search`     | 403    | keyword search (kept last) |
 * | `/api/user/posts`      | 403    | @user (kept first — it is the correct answer if it returns) |
 *
 * A hashtag feed is not the same thing as keyword search: it matches a tag rather than TikTok's own
 * relevance ranking. It is a deliberate degradation, chosen because it returns real videos for the
 * user's words where the alternative is an error screen.
 */
fun tikwmLookupPaths(lookup: TikTokLookup, term: String): List<String> {
    val clean = term.removePrefix("@").removePrefix("#").trim()
    val encoded = URLEncoder.encode(clean, "UTF-8")

    val hashtag = "/api/challenge/posts?challenge_name=$encoded&count=$COUNT"
    val keyword = "/api/feed/search?keywords=$encoded&count=$COUNT"

    return when (lookup) {
        // Trending takes no term; #fyp stands in for the personalised feed an anonymous client
        // cannot have, and replaces the old fallback to keyword search.
        TikTokLookup.TRENDING -> listOf(
            "/api/feed/list?count=$COUNT",
            "/api/challenge/posts?challenge_name=fyp&count=$COUNT",
        )
        // A blank term would query for everything or nothing depending on the endpoint's mood; the
        // caller treats an empty plan as "no results" rather than firing a meaningless request.
        else -> if (clean.isBlank()) emptyList() else when (lookup) {
            TikTokLookup.USER -> listOf("/api/user/posts?unique_id=$encoded&count=$COUNT", hashtag)
            TikTokLookup.HASHTAG -> listOf(hashtag, keyword)
            TikTokLookup.KEYWORD -> listOf(hashtag, keyword)
            TikTokLookup.TRENDING -> emptyList() // unreachable; handled above
        }
    }
}

private const val COUNT = 30

/**
 * Turns a raw transport failure into something a person can act on.
 *
 * The message this replaces said *"your network may block www.tikwm.com"* for **every** failure,
 * including the 403 the owner actually hit — sending them to look at their phone and their
 * connection when the cause was the resolver's own bot protection, reachable perfectly well. Same
 * defect class as v1.11.3's player screen: the app knew more than it said.
 *
 * A blocked network and a refused request are distinguishable, so they are distinguished: a real
 * block surfaces as `UnknownHostException` / a connect failure, never as an HTTP status.
 */
fun tikTokFailureMessage(failure: String): String = when {
    failure.contains("403") || failure.contains("429") -> BLOCKED_BY_RESOLVER
    isResolverRateLimitReason(failure) -> RATE_LIMITED
    failure.contains("UnknownHost", ignoreCase = true) ||
        failure.contains("ConnectException", ignoreCase = true) ||
        failure.contains("Timeout", ignoreCase = true) -> NETWORK_UNREACHABLE
    else -> "The TikTok service couldn't answer.\n\nReason: $failure\n\n" +
        "Trending, #hashtags and pasted video links use different endpoints and may still work."
}

/** tikwm's free tier answers too-fast calls with `{"code":-1,"msg":"Free Api Limit..."}`. */
private fun isResolverRateLimitReason(failure: String): Boolean =
    failure.contains("Free Api Limit", ignoreCase = true) || failure.contains("rate limit", ignoreCase = true)

private const val BLOCKED_BY_RESOLVER =
    "TikTok keyword search is blocked right now.\n\n" +
        "The free TikTok service started refusing automated requests (it answers with a browser " +
        "check). This is not your phone, your connection, or the app — it fails the same way on " +
        "every network.\n\n" +
        "What still works: trending, #hashtags, and pasting a TikTok/Facebook/Instagram link to " +
        "play and download it. Try searching a #hashtag instead."

private const val RATE_LIMITED =
    "Too many requests in a moment — the free TikTok service allows about one per second.\n\n" +
        "Wait a couple of seconds and try again."

private const val NETWORK_UNREACHABLE =
    "Couldn't reach the TikTok service.\n\n" +
        "This one does look like a connection problem: check your internet, and if you are on a " +
        "VPN try turning it off."
