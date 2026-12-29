package io.github.leekin2.xhyperisland.xposed.renderer

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.d4viddf.hyperisland_kit.HyperAction
import io.github.leekin2.xhyperisland.xposed.utils.boundedForIsland

private const val PICTURE_PREFIX = "miui.focus.pic_"
private const val ACTION_PREFIX = "miui.focus.action_"

/** Picture name that ends up as `miui.focus.pic_aod`. */
internal const val AOD_PICTURE = "aod"

/**
 * Packs the pictures and buttons that the island JSON refers to, with the keys that
 * hyperisland_kit writes into that JSON.
 *
 * The library's `buildResourceBundle()` is not used: it returns an empty bundle when its own device
 * check says no, and the island then shows without icon and buttons. Whether an island may be shown
 * is decided by `OwnIslandGateHook`.
 */
internal fun focusResources(
    context: Context,
    pictures: Map<String, Icon>,
    actions: List<HyperAction> = emptyList(),
): Bundle {
    val pictureBundle = Bundle()
    val bounded = HashMap<Icon, Icon>(pictures.size)
    for ((name, icon) in pictures) {
        val safeIcon = bounded.getOrPut(icon) { icon.boundedForIsland(context) }
        pictureBundle.putParcelable(PICTURE_PREFIX + name, safeIcon)
    }
    val actionBundle = Bundle()
    for (action in actions) {
        val icon = action.icon
            ?: Icon.createWithResource(context, android.R.drawable.screen_background_light_transparent)
        actionBundle.putParcelable(
            ACTION_PREFIX + action.key,
            Notification.Action.Builder(icon, action.title, action.pendingIntent).build(),
        )
    }
    return Bundle().apply {
        putBundle("miui.focus.pics", pictureBundle)
        putBundle("miui.focus.actions", actionBundle)
    }
}
