package com.vincitikus.emulationstore.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/** The in-app language choice. An empty tag follows the system language. */
object AppLocale {
    /** Language tags the app is translated into, with their own names. */
    val Languages = listOf(
        "en" to "English",
        "de" to "Deutsch",
        "es" to "Español",
        "fr" to "Français",
        "ja" to "日本語",
        "pt" to "Português",
        "zh" to "中文",
    )

    /** A context whose strings come out in the chosen language. */
    fun wrap(base: Context, tag: String): Context {
        if (tag.isBlank()) return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return base.createConfigurationContext(config)
    }

    /** Tells Android about the choice too (13+), so notifications and system settings agree. */
    fun apply(context: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching {
                context.getSystemService(LocaleManager::class.java).applicationLocales =
                    if (tag.isBlank()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            }
        }
    }
}
