package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.geometry

import android.view.View
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.corner.CornerOutlineOverrides
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.safely

/**
 * HyperOS measures an island when its content arrives and keeps that width. When a setting changes the
 * size of a text or an icon, the islands on screen are measured again through the call HyperOS makes
 * itself when the clock or the battery beside them grows.
 */
internal object IslandRemeasure {
    private const val TAG = "HyperIsland[IslandRemeasure]"
    private const val CONTENT_VIEW = "miui.systemui.dynamicisland.window.content.DynamicIslandContentView"
    private const val UPDATE_WIDTH = "updateBigIslandViewWidth"

    private val main by lazy { SafeHandler(TAG) }
    private val measure = Runnable {
        safely(TAG) {
            CornerOutlineOverrides.islandViews().filter { it.javaClass.name == CONTENT_VIEW }.toList()
                .forEach { view ->
                    view.javaClass.methods.firstOrNull { it.name == UPDATE_WIDTH && it.parameterCount == 0 }
                        ?.invoke(view)
                }
        }
    }

    /** Call this once the new sizes are applied, or posted to the main thread. */
    fun request() {
        main.removeCallbacks(measure)
        main.post(measure)
    }

    /** For content that was already on screen, and so already measured, when a hook met it for the first time. */
    fun requestIfShown(view: View?) {
        if (view?.isLaidOut == true) request()
    }
}
