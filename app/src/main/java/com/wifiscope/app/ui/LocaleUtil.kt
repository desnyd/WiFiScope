package com.wifiscope.app.ui

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * In-app language override (Chinese / English), applied to the activity's base context.
 *
 * It has to sit below the activity: dialogs, bottom sheets and dropdown menus create their own
 * compose view and reset `LocalContext` to the activity, so an override provided through
 * composition locals would not reach them. "system" keeps the platform locale untouched.
 */
fun Context.withAppLocale(languageTag: String): Context {
    if (languageTag == LANGUAGE_SYSTEM) return this
    // Only the locale is set, so every other value keeps following the system configuration.
    val override = Configuration().apply {
        fontScale = 0f // 0 = undefined; the constructor default of 1 would override the user's scale
        setLocale(localeFor(languageTag))
    }
    return createConfigurationContext(override)
}

fun localeFor(tag: String): Locale = when (tag) {
    "zh" -> Locale.SIMPLIFIED_CHINESE
    "zh-TW", "zh-rTW" -> Locale.TRADITIONAL_CHINESE
    "en" -> Locale.ENGLISH
    LANGUAGE_SYSTEM -> Locale.getDefault()
    else -> Locale.getDefault()
}

const val LANGUAGE_SYSTEM = "system"

/**
 * Languages the app can actually render: `values/` (English) and `values-zh/` (Simplified
 * Chinese). A `zh-TW` selection would fall back to `values-zh`, so it is deliberately not offered
 * until a Traditional translation exists.
 */
val SUPPORTED_LANGUAGES = listOf(
    LANGUAGE_SYSTEM,
    "zh",
    "en",
)
