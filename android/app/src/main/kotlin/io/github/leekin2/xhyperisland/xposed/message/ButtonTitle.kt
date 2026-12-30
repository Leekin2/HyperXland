package io.github.leekin2.xhyperisland.xposed.message

/**
 * Text of a card button. HyperOS passes `actionTitle` through `Html.fromHtml`, so special HTML
 * characters are escaped without shrinking the font size (`CardButtonLayoutHook` handles width
 * sharing and two-line wrapping at readable 12-13 sp text size).
 */
object ButtonTitle {
    fun html(title: String, @Suppress("UNUSED_PARAMETER") buttonCount: Int): String =
        title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
