package io.github.leekin2.xhyperisland.compose.data

import java.text.Collator
import java.util.Locale

internal fun normalizeSearchText(text: String): String {
    val sb = StringBuilder(text.length)
    for (ch in text.trim()) {
        if (ch == '\u0307') continue
        sb.append(
            when (ch) {
                '\u0130', '\u0131', 'I' -> 'i'
                else -> ch.lowercaseChar()
            },
        )
    }
    return sb.toString()
}

/**
 * Alphabetical order of the phone's language. Comparing lower-cased names is not enough: in Turkish
 * "Instagram" becomes "\u0131nstagram" and would be listed after "X".
 */
internal fun Iterable<InstalledApp>.sortedByAppName(locale: Locale = Locale.getDefault()): List<InstalledApp> {
    val collator = Collator.getInstance(locale)
    return map { collator.getCollationKey(it.appName.trim()) to it }
        .sortedWith(compareBy({ it.first }, { it.second.packageName }))
        .map { it.second }
}

/**
 * Filters installed apps for list screens. While a search query is non-blank, list filters are
 * bypassed so system or disabled apps can always be found by name or package.
 */
internal fun filterInstalledApps(
    apps: List<InstalledApp>,
    query: String,
    passesFiltersWhenNotSearching: (InstalledApp) -> Boolean,
    prioritizedPackages: Set<String>,
): List<InstalledApp> {
    val normalizedQuery = normalizeSearchText(query)
    return apps.asSequence()
        .filter { app ->
            if (normalizedQuery.isNotEmpty()) {
                normalizeSearchText(app.appName).contains(normalizedQuery) ||
                    app.packageName.lowercase(Locale.ROOT).contains(normalizedQuery)
            } else {
                passesFiltersWhenNotSearching(app)
            }
        }
        .toList()
        .sortedByAppName()
        .sortedByDescending { it.packageName in prioritizedPackages }
}
