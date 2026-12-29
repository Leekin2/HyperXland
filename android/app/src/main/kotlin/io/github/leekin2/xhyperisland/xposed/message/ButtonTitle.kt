package io.github.leekin2.xhyperisland.xposed.message

/**
 * Text of a card button. HyperOS reads it with `Html.fromHtml` and draws it on one line of fixed size,
 * so a long title is cut ("Manage Notifica…"); `<small>` makes it fit without touching any view.
 */
object ButtonTitle {
    /** Letters that fit at full size, for one button and for two side by side. */
    private const val FITS_ALONE = 34
    private const val FITS_PAIRED = 16

    fun html(title: String, buttonCount: Int): String {
        val safe = title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val fits = if (buttonCount > 1) FITS_PAIRED else FITS_ALONE
        val width = DownloadProgressText.visualWidth(title)
        return when {
            width <= fits -> safe
            width <= fits * 5 / 4 -> "<small>$safe</small>"
            else -> "<small><small>$safe</small></small>"
        }
    }
}
