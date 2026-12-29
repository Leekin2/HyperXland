package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

/** The class of System UI that builds HyperOS's own music island. */
internal object MediaIslandController {
    private const val PACKAGE = "com.android.systemui.statusbar.notification.mediaisland"

    private val NAMES = listOf(
        "$PACKAGE.MiuiIslandMediaControllerImpl",
        // HyperOS 3 for Android 15
        "$PACKAGE.MiuiIslandMediaController",
    )

    fun find(loader: ClassLoader): Class<*> {
        var missing: ClassNotFoundException? = null
        for (name in NAMES) {
            try {
                return Class.forName(name, false, loader)
            } catch (e: ClassNotFoundException) {
                if (missing == null) missing = e
            }
        }
        throw missing!!
    }
}
