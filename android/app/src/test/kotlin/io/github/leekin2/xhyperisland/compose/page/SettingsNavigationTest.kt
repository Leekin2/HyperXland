package io.github.leekin2.xhyperisland.compose.page

import io.github.leekin2.xhyperisland.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsNavigationTest {

    @Test
    fun everySettingsDetailIsReachableFromCatalog() {
        val expected = SettingsDetail.entries.toSet()
        val reachable = SettingsCatalog.parentHeadingsByDetail().keys
        assertEquals(expected, reachable)
    }

    @Test
    fun rootSettingsHasThreeGroupedSectionsWithUniqueDetails() {
        val sections = SettingsCatalog.rootSections
        assertEquals(3, sections.size)
        assertEquals(listOf(4, 3, 2), sections.map { it.rows.size })
        val rows = SettingsCatalog.rootCards.flatten()
        assertEquals(9, rows.size)
        val details = rows.mapNotNull { it.detail }
        assertEquals(details.size, details.toSet().size)
        // Theme, Language, and BackupRestore live directly on root Settings (no App wrapper).
        assertTrue(rows.any { it.id == SettingsRowId.Theme && it.detail == SettingsDetail.Theme })
        assertTrue(rows.any { it.id == SettingsRowId.Language && it.detail == null })
        assertTrue(rows.any { it.id == SettingsRowId.BackupRestore && it.detail == SettingsDetail.BackupRestore })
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
        val expected = SettingsDetail.entries.toSet()
        val indexedPages = SettingsIndex.filter { it.isPageEntry }.map { it.detail }.toSet()
        assertEquals(expected, indexedPages)
    }

    @Test
    fun keyEverydaySettingsAreIndexedForSearch() {
        val titles = SettingsIndex.map { it.title }.toSet()
        listOf(
            R.string.recent_messages,
            R.string.island_quick_replies,
            R.string.keep_until_read,
            R.string.auto_disappear,
            R.string.appearance_fine_tuning,
            R.string.appearance_size_position,
            R.string.appearance_background_glass,
            R.string.appearance_text,
            R.string.appearance_icon,
            R.string.appearance_outline,
            R.string.appearance_animation,
            R.string.mini_bar_section,
        ).forEach { resId ->
            assertTrue("Expected string resource $resId in SettingsIndex", resId in titles)
        }
    }
}
