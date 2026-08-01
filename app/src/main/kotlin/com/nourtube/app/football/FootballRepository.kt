package com.nourtube.app.football

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How long a day's fixture list is reused before refetching. Fixtures barely move, and every call
 * spends the shared key's quota — see [FootballRepository]'s note on that.
 */
private const val FIXTURES_TTL_MS = 30L * 60 * 1000

/** Live scores are the one thing that must be fresh; this is the floor between two live fetches. */
private const val LIVE_TTL_MS = 25L * 1000

/**
 * Football fixtures and live scores from TheSportsDB.
 *
 * **Two tiers, deliberately separated.** Fixtures come from the free `eventsday` feed and work for
 * everyone. Live in-play scores are a PREMIUM endpoint: without a Patreon key [liveScores] returns
 * empty and every screen simply shows no score, rather than showing a wrong one or an error. That's
 * why [hasLiveScoreKey] exists — the UI asks before promising the user anything.
 *
 * **Quota is shared, not per-user.** The key is baked into a sideloaded APK, so every install draws
 * on the same allowance. Hence the caches above and the rule that live polling only ever runs for
 * matches actually in their play window ([FootballMatch.isInPlayWindow]) — never a background sweep
 * of every fixture on earth.
 */
@Singleton
class FootballRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keyStore: FootballKeyStore,
) {
    private val fixturesCache = mutableMapOf<String, CacheEntry<List<FootballMatch>>>()
    private var liveCache: CacheEntry<List<FootballMatch>>? = null

    private data class CacheEntry<T>(val value: T, val fetchedAtMs: Long) {
        fun isFresh(ttlMs: Long) = System.currentTimeMillis() - fetchedAtMs < ttlMs
    }

    /**
     * Whether live scores are available at all — the UI hides the score slot when false.
     *
     * True for API-Football as soon as a key exists (live scores are on its free plan); for
     * TheSportsDB only with a premium key, since its livescore endpoint is paid.
     */
    fun hasLiveScoreKey(): Boolean = when (keyStore.provider()) {
        FootballProvider.ApiFootball -> keyStore.apiFootballKey.isNotBlank()
        FootballProvider.SportsDb -> keyStore.key.isNotBlank()
    }

    /** Fixtures for [date], from whichever provider is configured. */
    suspend fun fixturesOn(date: LocalDate): List<FootballMatch> = withContext(Dispatchers.IO) {
        val day = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
        fixturesCache[day]?.takeIf { it.isFresh(FIXTURES_TTL_MS) }?.let { return@withContext it.value }
        val parsed = when (keyStore.provider()) {
            FootballProvider.ApiFootball -> {
                // One request returns the whole day worldwide — which is what makes a 100/day
                // allowance workable at all.
                val body = get(
                    "$API_FOOTBALL_HOST/fixtures?date=$day",
                    apiFootballKey = keyStore.apiFootballKey,
                ) ?: return@withContext fixturesCache[day]?.value.orEmpty()
                parseApiFootballFixtures(body)
            }
            FootballProvider.SportsDb -> {
                val key = keyStore.effectiveKey()
                val body = get("https://www.thesportsdb.com/api/v1/json/$key/eventsday.php?d=$day&s=Soccer")
                    ?: return@withContext fixturesCache[day]?.value.orEmpty() // keep stale over empty
                parseFixtures(body)
            }
        }
        fixturesCache[day] = CacheEntry(parsed, System.currentTimeMillis())
        parsed
    }

    /**
     * Live in-play scores, or empty when there is no premium key.
     *
     * Returns empty rather than throwing on a free key so callers need no special case: no key
     * means no live matches, which renders as "no scores yet" — honest, and identical to a quiet
     * afternoon with nothing being played.
     */
    suspend fun liveScores(): List<FootballMatch> = withContext(Dispatchers.IO) {
        if (!hasLiveScoreKey()) return@withContext emptyList()
        liveCache?.takeIf { it.isFresh(LIVE_TTL_MS) }?.let { return@withContext it.value }
        val parsed = when (keyStore.provider()) {
            FootballProvider.ApiFootball -> {
                val body = get("$API_FOOTBALL_HOST/fixtures?live=all", apiFootballKey = keyStore.apiFootballKey)
                    ?: return@withContext liveCache?.value.orEmpty()
                parseApiFootballFixtures(body)
            }
            FootballProvider.SportsDb -> {
                val key = keyStore.key
                val body = get("https://www.thesportsdb.com/api/v2/json/livescore/soccer", apiKeyHeader = key)
                    ?: get("https://www.thesportsdb.com/api/v1/json/$key/livescore.php?s=Soccer")
                    ?: return@withContext liveCache?.value.orEmpty()
                parseLiveScores(body)
            }
        }
        liveCache = CacheEntry(parsed, System.currentTimeMillis())
        parsed
    }

    /**
     * Today's and the next [days] days of fixtures, merged with any live score we hold.
     *
     * Returns BOTH the followed subset and the raw total. The caller needs the total to tell two
     * very different situations apart: "the feed gave us plenty and none of it is yours" versus
     * "the feed gave us almost nothing" — which on the free key is the normal case, and blaming the
     * user's follow list for it would send them hunting a setting that isn't the problem.
     *
     * **Measured, not assumed (v1.9.7):** the free key returns exactly THREE events per day from
     * `eventsday`, and one per league from `eventsnextleague` — verified across seven consecutive
     * days. The schedule is effectively unusable without a premium key, not just the live scores.
     */
    suspend fun upcoming(days: Int, follow: FootballFollowStore): FixtureResult {
        val teams = follow.followedTeams
        val competitions = follow.followedCompetitions
        val today = LocalDate.now()
        val all = (0..days).flatMap { offset -> fixturesOn(today.plusDays(offset.toLong())) }
        val merged = mergeLive(all, liveScores()).sortedBy { it.kickoffUtc ?: Instant.MAX }
        return FixtureResult(
            followed = merged.filter {
                matchesFollow(it.homeTeam, it.awayTeam, it.league, teams, competitions, it.leagueId)
            },
            all = merged,
        )
    }

    /** [followed] is what the user asked to see; [all] is everything the feed actually returned. */
    data class FixtureResult(val followed: List<FootballMatch>, val all: List<FootballMatch>)

    private fun get(url: String, apiKeyHeader: String? = null, apiFootballKey: String? = null): String? {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            if (apiKeyHeader != null) setRequestProperty("X-API-KEY", apiKeyHeader)
            // api-sports.io's own header. Verified against the live host: a request without it
            // returns 403 with {"errors":{"token":"Missing application key…"}}.
            if (apiFootballKey != null) setRequestProperty("x-apisports-key", apiFootballKey)
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) null
            else connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * Folds live scores into a fixture list: a fixture that is currently being played takes its score,
 * clock and status from the live feed, everything else is left alone.
 *
 * Matched on event id first, then on the two team names — the live feed and the day feed don't
 * always agree on ids across competitions, and losing the score because of that would be the whole
 * feature failing quietly.
 */
fun mergeLive(fixtures: List<FootballMatch>, live: List<FootballMatch>): List<FootballMatch> {
    if (live.isEmpty()) return fixtures
    val byId = live.associateBy { it.id }
    return fixtures.map { fixture ->
        val update = byId[fixture.id] ?: live.firstOrNull {
            it.homeTeam.equalsTeam(fixture.homeTeam) && it.awayTeam.equalsTeam(fixture.awayTeam)
        } ?: return@map fixture
        fixture.copy(
            status = update.status,
            homeScore = update.homeScore ?: fixture.homeScore,
            awayScore = update.awayScore ?: fixture.awayScore,
            minute = update.minute ?: fixture.minute,
            // The live feed usually omits the broadcaster; keep whatever the day feed knew.
            broadcaster = fixture.broadcaster.ifBlank { update.broadcaster },
        )
    }
}
