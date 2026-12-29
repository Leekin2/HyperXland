package io.github.leekin2.xhyperisland.data

import java.text.Normalizer
import java.util.Locale

/** Text matching for the settings search box. */
internal object SettingsSearch {
    private val combiningMarks = Regex("\\p{M}+")
    private val spaces = Regex("\\s+")

    /** Case and accents never matter: "bildirim", "BİLDİRİM" and "ışık"/"isik" find the same rows. */
    fun normalize(text: String): String =
        Normalizer.normalize(text.replace('ı', 'i'), Normalizer.Form.NFD)
            .replace(combiningMarks, "")
            .lowercase(Locale.ROOT)
            .trim()

    /**
     * Every typed word must occur in one of [texts]. Returns null when it does not match, otherwise
     * a rank: 0 when the first text (the title) contains the whole query, 1 for everything else.
     */
    fun rank(query: String, texts: List<String>): Int? {
        val wanted = normalize(query)
        if (wanted.isEmpty()) return null
        val normalized = texts.map(::normalize)
        if (normalized.firstOrNull()?.contains(wanted) == true) return 0
        return if (wanted.split(spaces).all { word -> normalized.any { word in it } }) 1 else null
    }
}
