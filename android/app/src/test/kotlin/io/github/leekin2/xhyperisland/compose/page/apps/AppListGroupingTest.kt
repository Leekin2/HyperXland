package io.github.leekin2.xhyperisland.compose.page.apps

import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppListGroupingTest {

    private val sampleApps = listOf(
        InstalledApp(appName = "WhatsApp", packageName = "com.whatsapp", isSystem = false),
        InstalledApp(appName = "Telegram", packageName = "org.telegram.messenger", isSystem = false),
        InstalledApp(appName = "Mesajlar", packageName = "com.google.android.apps.messaging", isSystem = false),
        InstalledApp(appName = "Mesajlar", packageName = "com.android.mms", isSystem = true),
        InstalledApp(appName = "İndirilenler", packageName = "com.android.providers.downloads", isSystem = true),
        InstalledApp(appName = "Hesap makinesi", packageName = "com.miui.calculator", isSystem = true),
    )

    @Test
    fun splitsEnabledAndOtherAlphabeticallyUsingSnapshot() {
        val grouped = groupInstalledApps(
            apps = sampleApps,
            query = "",
            showSystemApps = false,
            snapshotEnabledPackages = setOf("com.whatsapp"),
        )
        assertEquals(listOf("com.whatsapp"), grouped.enabled.map { it.packageName })
        assertEquals(
            listOf(
                "com.android.providers.downloads",
                "com.android.mms",
                "com.google.android.apps.messaging",
                "org.telegram.messenger",
            ),
            grouped.other.map { it.packageName },
        )
    }

    @Test
    fun snapshotPreventsRowJumpingWhenRealPreferenceChanges() {
        val snapshot = setOf("com.whatsapp")
        val beforeToggle = groupInstalledApps(sampleApps, "", false, snapshot)
        val afterToggleWithSameSnapshot = groupInstalledApps(sampleApps, "", false, snapshot)
        assertEquals(beforeToggle.enabled, afterToggleWithSameSnapshot.enabled)
        assertEquals(beforeToggle.other, afterToggleWithSameSnapshot.other)
    }

    @Test
    fun hidesSystemAppsUnlessEnabledOrSearching() {
        val calculator = "com.miui.calculator"
        val noSystem = groupInstalledApps(sampleApps, "", showSystemApps = false, emptySet())
        assertFalse(noSystem.visibleApps.any { it.packageName == calculator })

        val enabledSystem = groupInstalledApps(sampleApps, "", showSystemApps = false, setOf(calculator))
        assertEquals(listOf(calculator), enabledSystem.enabled.map { it.packageName })

        val withSystem = groupInstalledApps(sampleApps, "", showSystemApps = true, emptySet())
        assertEquals(sampleApps.size, withSystem.visibleApps.size)

        val searchSystem = groupInstalledApps(sampleApps, "hesap", showSystemApps = false, emptySet())
        assertEquals(listOf(calculator), searchSystem.visibleApps.map { it.packageName })
    }

    @Test
    fun listsWellKnownAppsEvenWhenTheyComeWithThePhone() {
        val gmail = InstalledApp(appName = "Gmail", packageName = "com.google.android.gm", isSystem = true)
        val grouped = groupInstalledApps(sampleApps + gmail, "", showSystemApps = false, emptySet())
        assertTrue(grouped.other.map { it.packageName }.containsAll(
            listOf("com.google.android.gm", "com.android.mms", "com.android.providers.downloads"),
        ))
    }

    @Test
    fun showsPackageNameOnlyOnSearchOrDuplicateName() {
        val grouped = groupInstalledApps(sampleApps, "", showSystemApps = true, emptySet())
        val googleMsg = sampleApps[2]
        val systemMsg = sampleApps[3]
        val whatsapp = sampleApps[0]

        assertTrue(shouldShowPackageName(googleMsg, "", grouped.duplicateNames))
        assertTrue(shouldShowPackageName(systemMsg, "", grouped.duplicateNames))
        assertFalse(shouldShowPackageName(whatsapp, "", grouped.duplicateNames))
        assertTrue(shouldShowPackageName(whatsapp, "whats", grouped.duplicateNames))
    }
}
