package io.github.leekin2.xhyperisland.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsSearchTest {
    @Test
    fun caseAndAccentsDoNotMatter() {
        assertEquals(0, SettingsSearch.rank("ışık", listOf("IŞIK yönü")))
        assertEquals(0, SettingsSearch.rank("isik", listOf("Işık yönü")))
        assertEquals(0, SettingsSearch.rank("BİLDİRİM", listOf("Bildirim çekme çubuğu")))
        assertEquals(0, SettingsSearch.rank("икон", listOf("Иконки")))
        assertEquals(0, SettingsSearch.rank("布局", listOf("岛布局")))
    }

    @Test
    fun titleRanksBeforeSummaryAndPath() {
        assertEquals(0, SettingsSearch.rank("ada düzeni", listOf("Ada düzeni", "", "Ada")))
        assertEquals(1, SettingsSearch.rank("ada boyut", listOf("Boyut", "", "Ada", "Ada görünümü")))
    }

    @Test
    fun blankOrUnknownWordsFindNothing() {
        assertNull(SettingsSearch.rank("  ", listOf("Ada")))
        assertNull(SettingsSearch.rank("ada wifi", listOf("Ada düzeni")))
    }
}
