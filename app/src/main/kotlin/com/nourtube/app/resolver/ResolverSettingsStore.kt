package com.nourtube.app.resolver

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Config for the cobalt-style resolver engine ([CobaltResolver]): which cobalt instance(s) to call
 * and an optional API key. Backed by SharedPreferences (like [com.nourtube.app.AppSettingsStore]).
 *
 * Ships with a small default list of community instances (best-effort). Public cobalt instances
 * come and go and the main `api.cobalt.tools` blocks third-party apps, so this is user-editable in
 * Settings, and self-hosting (a one-command Docker deploy) is the reliable option — point
 * [instancesRaw] at your own instance for guaranteed uptime.
 */
@Singleton
class ResolverSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** User-entered instance base URLs (newline/comma/space separated); blank = use the defaults. */
    var instancesRaw: String
        get() = prefs.getString(KEY_INSTANCES, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_INSTANCES, value).apply()

    /** Optional `Authorization: Api-Key <key>` for instances that require it. */
    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_KEY, value).apply()

    /** The effective, parsed instance list: the user's override if any, else [DEFAULT_INSTANCES]. */
    fun instances(): List<String> = parseInstances(instancesRaw).ifEmpty { DEFAULT_INSTANCES }

    companion object {
        private const val PREFS = "nourtube_resolver"
        private const val KEY_INSTANCES = "instances"
        private const val KEY_API_KEY = "api_key"

        /**
         * Best-effort community cobalt instances tried in order. Editable in Settings; self-host for
         * reliability. Kept short so a resolve doesn't hang across a long dead list.
         *
         * **Round 23: all three previous defaults were dead** — which is why pasting a Facebook,
         * Instagram or X link stopped working entirely. Probed 2026-08-10:
         *
         * | instance | result |
         * |---|---|
         * | `cobalt-api.kwiatekmiki.com` | connection refused |
         * | `cobalt-backend.canine.tools` | 400 `error.api.auth.jwt.missing` |
         * | `co.eepy.today` | 502 |
         *
         * The auth errors are the pattern to recognise: **cobalt v10 made authentication mandatory**,
         * so most public instances now refuse anonymous third-party apps outright. When this list
         * rots again — it will — the check is a POST of `{"url":"..."}` and a look for
         * `"status":"tunnel"`; anything answering `auth.key.missing` or `auth.jwt.missing` needs a
         * key this app deliberately does not ship, so it does not belong here.
         *
         * `co.otomir23.me` was verified answering 200 on cobalt v11.7.1 with no key, and reports
         * tiktok/facebook/instagram/twitter/youtube among its services.
         */
        val DEFAULT_INSTANCES = listOf(
            "https://co.otomir23.me",
            "https://cobalt-api.kwiatekmiki.com",
            "https://cobalt-backend.canine.tools",
        )

        /** Splits raw user input into clean base URLs (trailing slash stripped). Pure — unit-tested. */
        fun parseInstances(raw: String): List<String> =
            raw.split('\n', ',', ' ', '\t')
                .map { it.trim().trimEnd('/') }
                .filter { it.startsWith("http://") || it.startsWith("https://") }
    }
}
