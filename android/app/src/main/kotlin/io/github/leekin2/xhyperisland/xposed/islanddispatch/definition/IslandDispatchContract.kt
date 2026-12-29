package io.github.leekin2.xhyperisland.xposed.islanddispatch.definition

object IslandDispatchContract {
    const val ACTION = "io.github.leekin2.xhyperisland.ACTION_SHOW_ISLAND"
    const val ACTION_CANCEL = "io.github.leekin2.xhyperisland.ACTION_CANCEL_ISLAND"
    const val ACTION_CONFIG_REFRESH = "io.github.leekin2.xhyperisland.ACTION_CONFIG_REFRESH"
    const val ACTION_CONFIG_CHANGED = "io.github.leekin2.xhyperisland.ACTION_CONFIG_CHANGED"

    /** 调试工具：手动触发一次系统防烧屏位移。 */
    const val ACTION_DEBUG_BURN_IN_SHIFT = "io.github.leekin2.xhyperisland.action.DEBUG_BURN_IN_SHIFT"
    const val EXTRA_NOTIF_ID = "notif_id"
    const val EXTRA_SUPPRESS_SOURCE_HEADS_UP =
        "hyperisland.suppress_source_heads_up"
    const val EXTRA_PROXY_ACTION = "hyperisland.proxy_action"
    /** Key of the app's own notification that an island stands for. */
    const val EXTRA_SOURCE_KEY = "hyperisland.source_key"

    const val PERM = "io.github.leekin2.xhyperisland.SEND_ISLAND"
    const val NOTIF_ID = 0x48594944

    const val CHANNEL_ID = "xhyperisland_dispatcher"
    const val CHANNEL_NAME = "xHyperIsland"
    const val SILENT_CHANNEL_ID = "xhyperisland_dispatcher_silent"
    const val SILENT_CHANNEL_NAME = "xHyperIsland (silent)"
    const val TAG = "HyperIsland[Dispatcher]"
}
