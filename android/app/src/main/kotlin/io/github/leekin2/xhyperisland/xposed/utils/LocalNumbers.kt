package io.github.leekin2.xhyperisland.xposed.utils

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * Numbers on our islands and cards the way the reader's language writes them: "96%" is "%96" in Turkish
 * and "1.8" is "1,8" in German. The digits stay the ones the phone's own islands use.
 */
internal object LocalNumbers {
    private const val NO_VALUE = "--"

    /** [value] is 0..100; without a value the sign stays where the language puts it. */
    fun percent(value: Double?, maxDecimals: Int = 0, locale: Locale = textLocale()): String {
        val format = NumberFormat.getPercentInstance(latinDigits(locale)).apply { prepare(0, maxDecimals) }
        return if (value == null || !value.isFinite()) {
            format.format(0L).replace("0", NO_VALUE)
        } else {
            format.format(rounded(value, maxDecimals).movePointLeft(2))
        }
    }

    fun decimal(value: Double, decimals: Int, locale: Locale = textLocale()): String =
        number(value, minDecimals = decimals, maxDecimals = decimals, locale)

    /** Like [decimal] without the zeros at the end. */
    fun shortest(value: Double, maxDecimals: Int, locale: Locale = textLocale()): String =
        number(value, minDecimals = 0, maxDecimals = maxDecimals, locale)

    private fun number(value: Double, minDecimals: Int, maxDecimals: Int, locale: Locale): String {
        if (!value.isFinite()) return NO_VALUE
        val format = NumberFormat.getNumberInstance(latinDigits(locale)).apply { prepare(minDecimals, maxDecimals) }
        return format.format(rounded(value, maxDecimals))
    }

    private fun rounded(value: Double, decimals: Int): BigDecimal =
        BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP)

    private fun NumberFormat.prepare(minDecimals: Int, maxDecimals: Int) {
        isGroupingUsed = false
        maximumFractionDigits = maxDecimals
        minimumFractionDigits = minDecimals
    }

    private fun latinDigits(locale: Locale): Locale = runCatching {
        Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "latn").build()
    }.getOrDefault(locale)
}
