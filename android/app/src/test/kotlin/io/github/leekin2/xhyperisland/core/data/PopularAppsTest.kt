package io.github.leekin2.xhyperisland.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PopularAppsTest {
    private val validPackagePattern = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    @Test
    fun packagesHaveNoDuplicates() {
        assertEquals(PopularApps.PACKAGES.size, PopularApps.PACKAGES.toSet().size)
    }

    @Test
    fun packagesHaveValidNames() {
        assertTrue(PopularApps.PACKAGES.isNotEmpty())
        PopularApps.PACKAGES.forEach { pkg ->
            assertTrue("Invalid package name: $pkg", validPackagePattern.matches(pkg))
        }
    }

    @Test
    fun installedPreservesListOrderAndExcludesUninstalled() {
        val devicePackages = listOf(
            "com.example.unlisted",
            "com.google.android.calendar",
            "com.discord",
            "com.whatsapp",
            "com.waze",
        )
        assertEquals(
            listOf(
                "com.whatsapp",
                "com.discord",
                "com.waze",
                "com.google.android.calendar",
            ),
            PopularApps.installed(devicePackages),
        )
    }

    @Test
    fun installedReturnsEmptyWhenNoneMatch() {
        assertEquals(
            emptyList<String>(),
            PopularApps.installed(listOf("com.example.one", "com.example.two")),
        )
        assertEquals(emptyList<String>(), PopularApps.installed(emptyList()))
    }

    @Test
    fun weChatAndQqAreSuggestedOnlyWhenInstalled() {
        assertTrue("com.tencent.mm" in PopularApps.PACKAGES)
        assertTrue("com.tencent.mobileqq" in PopularApps.PACKAGES)
        assertEquals(
            listOf("com.tencent.mm"),
            PopularApps.installed(listOf("com.tencent.mm", "com.example.other")),
        )
        assertEquals(
            emptyList<String>(),
            PopularApps.installed(listOf("com.example.other")),
        )
    }

    @Test
    fun offersPlayAndSystemDownloads() {
        assertEquals(
            listOf("com.android.vending", "com.android.providers.downloads"),
            PopularApps.installed(listOf("com.android.providers.downloads", "com.android.vending")),
        )
    }
}
