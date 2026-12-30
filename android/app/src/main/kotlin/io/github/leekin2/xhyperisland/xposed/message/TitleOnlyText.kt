package io.github.leekin2.xhyperisland.xposed.message

/**
 * A notification that only has a title would show the same words on both sides of the island and
 * twice on its card. The app's name goes on the left instead, the text on the right.
 */
internal object TitleOnlyText {
    fun resolve(title: String, body: String, appLabel: () -> String?): Pair<String, String> {
        val text = title.trim()
        if (text.isEmpty() || (body.isNotBlank() && body.trim() != text)) return title to body
        val label = appLabel()?.trim().orEmpty()
        return if (label.isEmpty() || label == text) title to body else label to title
    }
}
