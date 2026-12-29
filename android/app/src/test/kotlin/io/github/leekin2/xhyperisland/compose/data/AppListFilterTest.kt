package io.github.leekin2.xhyperisland.compose.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class AppListFilterTest {

    private val apps = listOf(
        InstalledApp(appName = "WhatsApp", packageName = "com.whatsapp", isSystem = false),
        InstalledApp(appName = "İndirilenler", packageName = "com.android.providers.downloads", isSystem = true),
        InstalledApp(appName = "Ayarlar", packageName = "com.android.settings", isSystem = true),
    )

    @Test
    fun sortsLikeTheAlphabetOfThePhonesLanguage() {
        fun sorted(language: String, vararg names: String) = names
            .map { InstalledApp(appName = it, packageName = "pkg.$it", isSystem = false) }
            .sortedByAppName(Locale.forLanguageTag(language))
            .map { it.appName }

        assertEquals(
            listOf("Çiçek", "Haritalar", "Instagram", "İndirilenler", "kamera", "Snapchat", "Şarj", "WhatsApp", "X"),
            sorted("tr", "X", "Şarj", "İndirilenler", "WhatsApp", "kamera", "Instagram", "Snapchat", "Haritalar", "Çiçek"),
        )
        assertEquals(
            listOf("Gmail", "Instagram", "WhatsApp", "X"),
            sorted("en", "X", "Instagram", "WhatsApp", "Gmail"),
        )
    }

    @Test
    fun hidesSystemAppsWhenQueryIsEmptyAndSystemFilterOff() {
        val result = filterInstalledApps(
            apps = apps,
            query = "",
            passesFiltersWhenNotSearching = { !it.isSystem },
            prioritizedPackages = emptySet(),
        )
        assertEquals(listOf("com.whatsapp"), result.map { it.packageName })

        val whitespace = filterInstalledApps(
            apps = apps,
            query = "   ",
            passesFiltersWhenNotSearching = { !it.isSystem },
            prioritizedPackages = emptySet(),
        )
        assertEquals(listOf("com.whatsapp"), whitespace.map { it.packageName })
    }

    @Test
    fun ignoresFiltersAndFindsSystemAppsWhenQueryIsNonEmpty() {
        val byTurkishName = filterInstalledApps(
            apps = apps,
            query = "İndirilenler",
            passesFiltersWhenNotSearching = { !it.isSystem },
            prioritizedPackages = emptySet(),
        )
        assertEquals(listOf("com.android.providers.downloads"), byTurkishName.map { it.packageName })

        val byLowerName = filterInstalledApps(
            apps = apps,
            query = "indirilen",
            passesFiltersWhenNotSearching = { !it.isSystem },
            prioritizedPackages = emptySet(),
        )
        assertEquals(listOf("com.android.providers.downloads"), byLowerName.map { it.packageName })

        val byPackage = filterInstalledApps(
            apps = apps,
            query = "providers.downloads",
            passesFiltersWhenNotSearching = { !it.isSystem },
            prioritizedPackages = emptySet(),
        )
        assertEquals(listOf("com.android.providers.downloads"), byPackage.map { it.packageName })
    }
}
