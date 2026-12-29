package io.github.leekin2.xhyperisland.xposed.utils

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalNumbersTest {

    private fun locale(tag: String) = Locale.forLanguageTag(tag)

    /** Spaces and direction marks differ between CLDR versions; what the reader sees does not. */
    private fun String.plain() = replace(Regex("[\\u00A0\\u202F]"), " ").replace(Regex("[\\u200E\\u200F\\u061C]"), "")

    private fun percent(value: Double?, tag: String, decimals: Int = 0) =
        LocalNumbers.percent(value, decimals, locale(tag)).plain()

    @Test
    fun percentSignStandsWhereTheLanguagePutsIt() {
        assertEquals("%96", percent(96.0, "tr"))
        assertEquals("96%", percent(96.0, "en"))
        assertEquals("96%", percent(96.0, "zh-CN"))
        assertEquals("96 %", percent(96.0, "de"))
        assertEquals("96 %", percent(96.0, "fr"))
    }

    @Test
    fun aMissingValueKeepsTheSignInPlace() {
        assertEquals("%--", percent(null, "tr"))
        assertEquals("--%", percent(null, "en"))
        assertEquals("-- %", percent(null, "ru"))
    }

    @Test
    fun percentIsRoundedLikeBefore() {
        (0..100).forEach { assertEquals("$it%", percent(it.toDouble(), "en")) }
        assertEquals("57%", percent(56.5, "en"))
        assertEquals("56%", percent(56.49, "en"))
        assertEquals("96.25%", percent(96.25, "en", decimals = 2))
        assertEquals("96%", percent(96.0, "en", decimals = 2))
    }

    @Test
    fun decimalsUseTheMarkOfTheLanguage() {
        assertEquals("1,8", LocalNumbers.decimal(1.84, 1, locale("tr")))
        assertEquals("1.8", LocalNumbers.decimal(1.84, 1, locale("en")))
        assertEquals("2.50", LocalNumbers.decimal(2.5, 2, locale("en")))
        assertEquals("1234,5", LocalNumbers.decimal(1234.5, 1, locale("de")))
        assertEquals("67", LocalNumbers.decimal(66.5, 0, locale("en")))
        assertEquals("0.2", LocalNumbers.decimal(0.15, 1, locale("en")))
        assertEquals("-5.3", LocalNumbers.decimal(-5.25, 1, locale("en")))
    }

    @Test
    fun shortestDropsOnlyTheZerosAtTheEnd() {
        assertEquals("1,45", LocalNumbers.shortest(1.4502, 2, locale("tr")))
        assertEquals("2,5", LocalNumbers.shortest(2.5, 2, locale("tr")))
        assertEquals("120", LocalNumbers.shortest(120.0, 1, locale("en")))
        assertEquals("0", LocalNumbers.shortest(0.0, 1, locale("en")))
    }

    @Test
    fun aBrokenReadingIsNotShownAsANumber() {
        assertEquals("--", LocalNumbers.decimal(Double.NaN, 1, locale("en")))
        assertEquals("%--", percent(Double.POSITIVE_INFINITY, "tr"))
    }

    @Test
    fun digitsStayTheOnesOfTheOtherIslands() {
        listOf("ar", "ar-EG", "hi", "bn", "bn-BD", "fa").forEach { tag ->
            assertEquals(tag, "96", percent(96.0, tag).filter(Char::isDigit))
            assertEquals(tag, listOf('1', '8'), LocalNumbers.decimal(1.8, 1, locale(tag)).filter(Char::isDigit).toList())
        }
    }
}
