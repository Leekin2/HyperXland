package io.github.leekin2.xhyperisland.xposed.template

import io.github.leekin2.xhyperisland.xposed.template.core.filters.KeywordFilter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordFilterTest {

    private fun blacklisted(keyword: String, title: String, body: String) =
        KeywordFilter.isExcluded("blacklist", emptyList(), listOf(keyword), title, body)

    @Test
    fun withoutKeywordsNothingIsExcluded() {
        assertFalse(KeywordFilter.isExcluded("blacklist", emptyList(), emptyList(), "Ali", "Selam"))
        assertFalse(KeywordFilter.isExcluded("whitelist", emptyList(), emptyList(), "Ali", "Selam"))
    }

    @Test
    fun turkishLettersMatchInAnyCase() {
        assertTrue(blacklisted("indirim", "Mağaza", "BÜYÜK İNDİRİM BAŞLADI"))
        assertTrue(blacklisted("İndirim", "Mağaza", "büyük indirim"))
        assertTrue(blacklisted("satış", "SATIŞ EKİBİ", "Merhaba"))
        assertTrue(blacklisted("распродажа", "Магазин", "РАСПРОДАЖА"))
        assertFalse(blacklisted("indirim", "Ali", "Yarın geliyor musun?"))
    }

    @Test
    fun keywordIsNotFoundAcrossTitleAndBody() {
        assertFalse(blacklisted("kod", "Banka: k", "odak"))
    }

    @Test
    fun blacklistWinsOverWhitelist() {
        fun excluded(body: String) =
            KeywordFilter.isExcluded("whitelist", listOf("kargo"), listOf("kampanya"), "Mağaza", body)
        assertFalse(excluded("Kargonuz yola çıktı"))
        assertTrue(excluded("Kargo bedava kampanya"))
        assertTrue(excluded("Merhaba"))
    }
}
