package io.github.leekin2.xhyperisland

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.data.AppLanguages

/**
 * Android keeps the chosen language, because it can also be changed on its own "App languages" page.
 * The preference is only a copy, so that the texts we draw inside System UI use the same language.
 */
internal object AppLocaleController {

    /** Empty means the language of the phone. */
    fun selected(context: Context): String {
        val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
        return if (locales.isEmpty) "" else AppLanguages.match(locales[0].toLanguageTag())?.tag.orEmpty()
    }

    fun choose(context: Context, tag: String) {
        val language = AppLanguages.match(tag)?.tag.orEmpty()
        store(context, language)
        if (selected(context) == language) return
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (language.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language)
    }

    fun syncPreference(context: Context) = store(context, selected(context))

    private fun store(context: Context, language: String) {
        val prefs = FlutterPrefsRepository(context)
        when {
            prefs.getString(AppLanguages.PREF_KEY) == language -> Unit
            language.isEmpty() -> prefs.remove(AppLanguages.PREF_KEY)
            else -> prefs.putString(AppLanguages.PREF_KEY, language)
        }
    }
}
