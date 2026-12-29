package io.github.leekin2.xhyperisland.xposed.renderer

import java.text.BreakIterator

/** Room on the first line, counted in Latin letters; a Chinese character takes two. */
private const val FIRST_LINE_WIDTH = 36

/**
 * Splits a text that does not fit on one line into the part for the first line and the rest.
 * Words stay whole; only a word longer than the line is cut, and never inside an emoji.
 */
internal fun splitLongText(content: String): Pair<String, String>? {
    val limit = firstLineLimit(content)
    if (limit >= content.length) return null
    val end = lastBreak(BreakIterator.getLineInstance(), content, limit)
        ?: lastBreak(BreakIterator.getCharacterInstance(), content, limit)
        ?: return null
    val first = content.substring(0, end).trimEnd()
    val rest = content.substring(end).trimStart()
    return if (first.isEmpty() || rest.isEmpty()) null else first to rest
}

private fun lastBreak(breaks: BreakIterator, content: String, limit: Int): Int? {
    breaks.setText(content)
    val end = if (breaks.isBoundary(limit)) limit else breaks.preceding(limit)
    return end.takeIf { it > 0 }
}

/** Index of the first character that no longer fits. */
private fun firstLineLimit(content: String): Int {
    var width = 0
    var index = 0
    while (index < content.length) {
        val codePoint = content.codePointAt(index)
        width += widthOf(codePoint)
        if (width > FIRST_LINE_WIDTH) return index
        index += Character.charCount(codePoint)
    }
    return content.length
}

private fun widthOf(codePoint: Int): Int = when (Character.getType(codePoint).toByte()) {
    Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT -> 0
    else -> if (isWide(codePoint)) 2 else 1
}

private fun isWide(codePoint: Int): Boolean =
    codePoint in 0x1100..0x115F ||      // Hangul letters
        codePoint in 0x2E80..0xA4CF ||  // Chinese, Japanese
        codePoint in 0xAC00..0xD7A3 ||  // Hangul syllables
        codePoint in 0xF900..0xFAFF ||
        codePoint in 0xFE30..0xFE6F ||
        codePoint in 0xFF00..0xFF60 ||  // full-width forms
        codePoint in 0xFFE0..0xFFE6 ||
        codePoint in 0x1F000..0x1FAFF || // emoji
        codePoint in 0x20000..0x3FFFD
