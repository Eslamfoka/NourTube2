package com.nourtube.app.football

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A competition the user can follow. The names are what TheSportsDB calls them in `strLeague`,
 * because that is the only thing the fixture feed gives us to match on — see [matchesFollowedLeague].
 */
data class FootballCompetition(
    val id: String,
    val label: String,
    val labelAr: String,
    /** How TheSportsDB spells it in `strLeague`; matched by substring. */
    val apiName: String,
    /**
     * API-Football's numeric league id. Needed because that provider names leagues by country
     * ("Premier League" + country "Egypt"), so the NAME can't be matched against a fixed list — two
     * dozen countries have a "Premier League".
     *
     * **These ids are from API-Football's published league list and have not been verified against a
     * live key** (there is none yet). If a competition silently shows no fixtures once a key is in,
     * a wrong id here is the first thing to check: `GET /leagues?search=<name>` returns the right one.
     */
    val apiFootballId: Int?,
)

/**
 * The competitions the owner asked for, in the order they matter to them: Egypt first, then the big
 * European leagues, then the continental cups. Not a "pick from 700 leagues" list — a short one that
 * covers what they actually watch, which is also what keeps the fixture list readable.
 */
val FOOTBALL_COMPETITIONS = listOf(
    FootballCompetition("egy_pl", "Egyptian Premier League", "الدوري المصري الممتاز", "Egyptian Premier League", 233),
    FootballCompetition("caf_cl", "CAF Champions League", "دوري أبطال أفريقيا", "CAF Champions League", 12),
    FootballCompetition("afcon", "Africa Cup of Nations", "كأس الأمم الأفريقية", "African Cup of Nations", 6),
    FootballCompetition("ucl", "UEFA Champions League", "دوري أبطال أوروبا", "UEFA Champions League", 2),
    FootballCompetition("uel", "UEFA Europa League", "الدوري الأوروبي", "UEFA Europa League", 3),
    FootballCompetition("epl", "English Premier League", "الدوري الإنجليزي", "English Premier League", 39),
    FootballCompetition("laliga", "Spanish La Liga", "الدوري الإسباني", "Spanish La Liga", 140),
    FootballCompetition("seriea", "Italian Serie A", "الدوري الإيطالي", "Italian Serie A", 135),
    FootballCompetition("bundesliga", "German Bundesliga", "الدوري الألماني", "German Bundesliga", 78),
    FootballCompetition("ligue1", "French Ligue 1", "الدوري الفرنسي", "French Ligue 1", 61),
)

/** Teams offered as one-tap follows. The owner's picks first; the rest are the usual suspects. */
val SUGGESTED_TEAMS = listOf(
    "Al Ahly", "Zamalek", "Egypt", "Pyramids", "Al Masry",
    "Real Madrid", "Barcelona", "Liverpool", "Manchester City", "Arsenal",
    "Manchester United", "Chelsea", "Bayern Munich", "Paris SG", "Inter",
)

/**
 * What the user follows: teams and competitions. Everything the football feature shows is filtered
 * through this — the raw fixture feed is *every soccer match on earth today*, hundreds of rows, which
 * is unusable as a screen and (once live scores are on a metered key) unaffordable to poll.
 *
 * [SharedPreferences] rather than DataStore for the same reason [com.nourtube.app.AppSettingsStore]
 * uses it: this is a small string set read from a background worker as well as the UI, and the
 * worker has no coroutine scope worth suspending in.
 *
 * Empty follow sets are NOT treated as "show nothing" — see [matchesFollow]. A user who hasn't
 * chosen yet should still see a sensible list, not an empty screen.
 */
@Singleton
class FootballFollowStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var followedTeams: Set<String>
        get() = prefs.getStringSet(KEY_TEAMS, DEFAULT_TEAMS).orEmpty()
        set(value) = prefs.edit().putStringSet(KEY_TEAMS, value).apply()

    var followedCompetitions: Set<String>
        get() = prefs.getStringSet(KEY_COMPETITIONS, DEFAULT_COMPETITIONS).orEmpty()
        set(value) = prefs.edit().putStringSet(KEY_COMPETITIONS, value).apply()

    fun toggleTeam(team: String) {
        val current = followedTeams.toMutableSet()
        if (!current.remove(team)) current.add(team)
        followedTeams = current
    }

    fun toggleCompetition(id: String) {
        val current = followedCompetitions.toMutableSet()
        if (!current.remove(id)) current.add(id)
        followedCompetitions = current
    }

    fun isFollowingTeam(team: String): Boolean = followedTeams.any { it.equalsTeam(team) }

    fun isFollowingCompetition(id: String): Boolean = id in followedCompetitions

    /** Emits now and on every change, so the matches screen re-filters the moment a follow flips. */
    fun flow(): Flow<Unit> = callbackFlow {
        trySend(Unit)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object {
        const val PREFS = "nourtube_football_follows"
        const val KEY_TEAMS = "followed_teams"
        const val KEY_COMPETITIONS = "followed_competitions"

        /** First run: the owner's teams, so the screen is useful before anyone opens settings. */
        val DEFAULT_TEAMS = setOf("Al Ahly", "Zamalek", "Egypt")
        val DEFAULT_COMPETITIONS = FOOTBALL_COMPETITIONS.map { it.id }.toSet()
    }
}

/**
 * Club-type words that carry no identity: "Al Ahly", "Al-Ahly SC" and "Al Ahly" are one club, and
 * "FC Barcelona" is "Barcelona". Kept deliberately SHORT — every entry here is a chance to collapse
 * two genuinely different clubs into one, which is a worse failure than missing a suffix.
 */
private val TEAM_NOISE_TOKENS = setOf("al", "fc", "sc", "cf", "afc", "cfc")

/**
 * Loose team-name comparison, because no two football feeds spell a club the same way. This is
 * load-bearing: the live-score feed and the fixture feed disagree constantly, and a mismatch means
 * the user's own team's score silently never appears.
 */
fun String.equalsTeam(other: String): Boolean = normaliseTeam() == other.normaliseTeam()

/**
 * Lowercase, split on anything that isn't a letter or digit, drop [TEAM_NOISE_TOKENS], rejoin.
 *
 * Token-based rather than "strip a prefix off the whole string": the suffix form ("Al-Ahly SC") is
 * just as common as the prefix one, and a plain `removePrefix` left them unequal — which is exactly
 * the bug the tests caught.
 */
fun String.normaliseTeam(): String =
    lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotBlank() && it !in TEAM_NOISE_TOKENS }
        .joinToString("")

/**
 * Whether this fixture's competition is followed.
 *
 * Prefers [leagueId] when the provider supplies one — API-Football's league names are ambiguous
 * across countries ("Premier League" exists in dozens), so the numeric id is the only reliable
 * handle. Falls back to substring-matching the name, which is all TheSportsDB gives.
 */
fun matchesFollowedLeague(
    league: String,
    followedCompetitionIds: Set<String>,
    leagueId: String? = null,
): Boolean {
    val followed = FOOTBALL_COMPETITIONS.filter { it.id in followedCompetitionIds }
    if (leagueId != null && followed.any { it.apiFootballId?.toString() == leagueId }) return true
    if (league.isBlank()) return false
    return followed.any { league.contains(it.apiName, ignoreCase = true) }
}

/**
 * The filter the whole feature runs on: a fixture is worth showing when either side is a followed
 * team OR it belongs to a followed competition.
 *
 * **Both sets empty means show everything, not nothing.** A user who has unfollowed the lot has
 * asked for a wide net, not a blank screen — and this is also what makes the very first render
 * (before any preference is written) behave.
 */
fun matchesFollow(
    homeTeam: String,
    awayTeam: String,
    league: String,
    followedTeams: Set<String>,
    followedCompetitionIds: Set<String>,
    leagueId: String? = null,
): Boolean {
    if (followedTeams.isEmpty() && followedCompetitionIds.isEmpty()) return true
    if (followedTeams.any { it.equalsTeam(homeTeam) || it.equalsTeam(awayTeam) }) return true
    return matchesFollowedLeague(league, followedCompetitionIds, leagueId)
}
