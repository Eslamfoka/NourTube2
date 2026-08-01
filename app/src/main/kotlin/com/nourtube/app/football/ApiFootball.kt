package com.nourtube.app.football

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant

/**
 * api-sports.io's football API (v3) — the fallback provider, built after TheSportsDB's free tier
 * measured at three fixtures a day worldwide.
 *
 * Trade-off versus TheSportsDB, so a future session doesn't have to rediscover it: API-Football
 * covers the Egyptian Premier League and returns a full day's fixtures in ONE request, but its free
 * tier allows only **100 requests per day** — and because the key ships inside a sideloaded APK,
 * that ceiling is shared by every install. Fine for the owner's personal build; not viable for the
 * shared one without a paid plan.
 *
 * Auth is the `x-apisports-key` header. A missing key returns HTTP 403 with
 * `{"errors":{"token":"Missing application key…"}}` — verified against the live host.
 */
const val API_FOOTBALL_HOST = "https://v3.football.api-sports.io"

private val apiFootballJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Parses `/fixtures` (and `/fixtures?live=all`, which has the identical shape).
 *
 * Pure, so the whole provider can be tested without a key — which matters here more than usual,
 * because there IS no key to test with yet.
 */
fun parseApiFootballFixtures(json: String): List<FootballMatch> {
    val root = runCatching { apiFootballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    val response = root["response"] as? JsonArray ?: return emptyList()
    return response.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val fixture = obj["fixture"] as? JsonObject
        val teams = obj["teams"] as? JsonObject
        val home = (teams?.get("home") as? JsonObject)?.str("name").orEmpty()
        val away = (teams?.get("away") as? JsonObject)?.str("name").orEmpty()
        if (home.isBlank() || away.isBlank()) return@mapNotNull null

        val league = obj["league"] as? JsonObject
        val goals = obj["goals"] as? JsonObject
        val status = fixture?.get("status") as? JsonObject
        val elapsed = status?.int("elapsed")

        FootballMatch(
            id = fixture?.int("id")?.toString() ?: "$home-$away",
            homeTeam = home,
            awayTeam = away,
            // "Egypt · Premier League" reads better than the bare "Premier League" the API returns,
            // and disambiguates the dozen leagues that share a name across countries.
            league = listOfNotNull(
                league?.str("country")?.takeIf { it.isNotBlank() },
                league?.str("name")?.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            leagueId = league?.int("id")?.toString(),
            kickoffUtc = fixture?.str("date")?.takeIf { it.isNotBlank() }
                ?.let { runCatching { Instant.parse(it) }.getOrNull() ?: parseOffsetDate(it) },
            broadcaster = "", // API-Football carries no TV station on the free plan.
            homeBadgeUrl = (teams?.get("home") as? JsonObject)?.str("logo")?.takeIf { it.isNotBlank() },
            awayBadgeUrl = (teams?.get("away") as? JsonObject)?.str("logo")?.takeIf { it.isNotBlank() },
            status = apiFootballStatus(status?.str("short").orEmpty()),
            homeScore = goals?.int("home"),
            awayScore = goals?.int("away"),
            minute = elapsed?.toString(),
        )
    }
}

/** Dates arrive as ISO-8601 with an offset ("2026-08-01T18:00:00+00:00"), which [Instant] rejects. */
private fun parseOffsetDate(value: String): Instant? =
    runCatching { java.time.OffsetDateTime.parse(value).toInstant() }.getOrNull()

/**
 * API-Football's `status.short` codes. Documented and stable, unlike TheSportsDB's free-text status,
 * so this is an exhaustive map rather than the heuristics [parseStatus] needs.
 *
 * NS not started · 1H/2H/ET/BT/P/LIVE in play · HT half time · FT/AET/PEN finished ·
 * PST postponed · CANC cancelled · ABD abandoned · SUSP/INT interrupted · TBD unscheduled.
 */
internal fun apiFootballStatus(short: String): MatchStatus = when (short.uppercase()) {
    "1H", "2H", "ET", "BT", "P", "LIVE" -> MatchStatus.Live
    "HT" -> MatchStatus.HalfTime
    "FT", "AET", "PEN" -> MatchStatus.Finished
    "PST", "CANC", "ABD", "SUSP", "INT" -> MatchStatus.Postponed
    else -> MatchStatus.Scheduled
}

private fun JsonObject.str(key: String): String = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    is JsonNull, null -> ""
    else -> ""
}

/** Null-safe int read: API-Football uses `null` for "no score yet", which must stay null, not 0. */
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
