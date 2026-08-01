package com.nourtube.app.football

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * TheSportsDB's publicly documented no-signup test key. Enough for fixture lists; it cannot see
 * live in-play scores, which is the whole reason [FootballKeyStore.key] exists.
 */
const val SPORTSDB_FREE_KEY = "3"

/**
 * Holds the owner's TheSportsDB **Patreon** key, which is what unlocks live in-play scores.
 *
 * Kept in settings rather than baked into the source for two reasons: the owner is subscribing after
 * this shipped, so the app has to work before the key exists and light up afterwards without a
 * rebuild; and a key in the repo would be published to a public APK and to GitHub. It's set in
 * Settings ▸ Live scores.
 *
 * The rest of the football feature treats a blank key as "no live scores available" and hides the
 * score UI — see [FootballRepository.hasLiveScoreKey]. Nothing breaks without it.
 */
@Singleton
class FootballKeyStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The premium key, or "" when the owner hasn't entered one. */
    var key: String
        get() = prefs.getString(KEY_SPORTSDB, "").orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_SPORTSDB, value.trim()).apply()

    /** What to put in a v1 URL path: the premium key when there is one, else the free test key. */
    fun effectiveKey(): String = key.ifBlank { SPORTSDB_FREE_KEY }

    private companion object {
        const val PREFS = "nourtube_football"
        const val KEY_SPORTSDB = "sportsdb_premium_key"
    }
}
