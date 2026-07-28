package com.nourtube.app

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Round 23: applies the user's chosen language by wrapping the Activity's base context in
 * `MainActivity.attachBaseContext`. Reads the language straight from [SharedPreferences]
 * synchronously — attachBaseContext runs before Hilt exists, so it can't use [AppSettingsStore].
 * SYSTEM leaves the device locale untouched; otherwise it forces "en"/"ar" so string resources
 * (values / values-ar) and layout direction (RTL for Arabic) resolve to that language regardless
 * of the phone's system language.
 */
object AppLocale {
    fun wrap(base: Context): Context {
        val prefs = base.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        // Default SYSTEM (0.23.x): follow the phone's language unless the user picked EN/AR manually.
        val tag = prefs.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.tag) ?: AppLanguage.SYSTEM.tag
        if (tag == AppLanguage.SYSTEM.tag) return base
        val locale = Locale(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
