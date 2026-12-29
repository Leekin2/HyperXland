package io.github.leekin2.xhyperisland.compose.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {

    @Test
    fun everySettingsDetailExceptOnboardingIsReachableFromCatalog() {
        val expected = SettingsDetail.entries.toSet() - SettingsDetail.Onboarding
        val reachable = SettingsCatalog.parentHeadingsByDetail().keys
        assertEquals(expected, reachable)
    }

    @Test
    fun rootSettingsHasThreeUntitledCardsWithUniqueDetails() {
        assertEquals(3, SettingsCatalog.rootCards.size)
        assertEquals(listOf(4, 2, 5), SettingsCatalog.rootCards.map { it.size })
        val details = SettingsCatalog.rootCards.flatten().mapNotNull { it.detail }
        assertEquals(details.size, details.toSet().size)
    }

    @Test
    fun everySearchIndexPathMatchesActualCatalogLocation() {
        val reachable = SettingsCatalog.parentHeadingsByDetail().keys
        assertTrue(SettingsIndex.isNotEmpty())
        SettingsIndex.forEach { entry ->
            assertTrue("Unreachable detail in SettingsIndex: ${entry.detail}", entry.detail in reachable)
            val expectedPath = SettingsCatalog.expectedPath(entry.detail, isSelfEntry = entry.isPageEntry)
            assertEquals(
                "Path mismatch for detail=${entry.detail} title=${entry.title}",
                expectedPath,
                entry.path,
            )
        }
    }

    @Test
    fun everyReachableDetailHasAPageEntryInSearchIndex() {
        val expected = SettingsDetail.entries.toSet() - SettingsDetail.Onboarding
        val indexedPages = SettingsIndex.filter { it.isPageEntry }.map { it.detail }.toSet()
        assertEquals(expected, indexedPages)
    }
}
