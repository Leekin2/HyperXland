package io.github.leekin2.xhyperisland.compose.page.apps

import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.data.normalizeSearchText
import io.github.leekin2.xhyperisland.compose.data.sortedByAppName
import io.github.leekin2.xhyperisland.core.data.PopularApps
import java.util.Locale

internal data class GroupedAppLists(
    val enabled: List<InstalledApp>,
    val other: List<InstalledApp>,
    val duplicateNames: Set<String>,
) {
    val visibleApps: List<InstalledApp> get() = enabled + other
    val isEmpty: Boolean get() = enabled.isEmpty() && other.isEmpty()
}

/**
 * Splits installed apps into enabled and other groups using [snapshotEnabledPackages] so toggling
 * a switch never jumps the row under the user's finger. Non-blank queries search system apps too.
 * System apps that are already enabled are always listed, otherwise they could not be found again. So are the
 * well-known ones in [PopularApps]: on a Global ROM Gmail, Messages or Maps come with the phone.
 */
internal fun groupInstalledApps(
    apps: List<InstalledApp>,
    query: String,
    showSystemApps: Boolean,
    snapshotEnabledPackages: Set<String>,
): GroupedAppLists {
    val normalizedQuery = normalizeSearchText(query)
    val filtered = apps.asSequence()
        .filter { app ->
            if (normalizedQuery.isNotEmpty()) {
                normalizeSearchText(app.appName).contains(normalizedQuery) ||
                    app.packageName.lowercase(Locale.ROOT).contains(normalizedQuery)
            } else {
                showSystemApps || !app.isSystem || app.packageName in snapshotEnabledPackages ||
                    app.packageName in PopularApps.PACKAGES
            }
        }
        .toList()
        .sortedByAppName()

    val enabled = ArrayList<InstalledApp>()
    val other = ArrayList<InstalledApp>()
    val nameCounts = HashMap<String, Int>(filtered.size)
    for (app in filtered) {
        if (app.packageName in snapshotEnabledPackages) {
            enabled += app
        } else {
            other += app
        }
        val key = canonicalAppName(app.appName)
        nameCounts[key] = (nameCounts[key] ?: 0) + 1
    }
    val duplicates = nameCounts.entries
        .asSequence()
        .filter { it.value > 1 }
        .map { it.key }
        .toSet()

    return GroupedAppLists(
        enabled = enabled,
        other = other,
        duplicateNames = duplicates,
    )
}

internal fun shouldShowPackageName(
    app: InstalledApp,
    query: String,
    duplicateNames: Set<String>,
): Boolean = query.isNotBlank() || canonicalAppName(app.appName) in duplicateNames

private fun canonicalAppName(name: String): String = name.trim().lowercase(Locale.getDefault())
