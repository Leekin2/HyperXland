package io.github.leekin2.xhyperisland.core.data

import io.github.leekin2.xhyperisland.data.RemotePrefsRouting

object CorePrefKeys {

    const val PREF_RUN_WITH_ORIGINAL = "pref_run_with_original"
    const val PREF_ORIGINAL_LSPOSED_STATE = "pref_original_lsposed_state"
    const val PREF_ORIGINAL_CONFIRMED_OFF = "pref_original_confirmed_off"
    const val PREF_COPY_CODE = "pref_copy_code"
    const val PREF_CALL_ISLAND = "pref_call_island"
    const val PREF_DEFAULT_KEEP_UNTIL_READ = "pref_default_keep_until_read"
    const val PREF_ISLAND_REPLY = "pref_island_reply"
    const val PREF_ISLAND_QUICK_REPLIES = "pref_island_quick_replies"
    const val PREF_ISLAND_QUICK_REPLIES_ITEMS = "pref_island_quick_replies_items"
    const val PREF_RECENT_MESSAGES = "pref_recent_messages"
    const val PREF_XIAOMI_REPLY_BOX = "pref_xiaomi_reply_box"
    const val PREF_GUARD_RESET_AT = "pref_guard_reset_at"

    val KEYS: Set<String>
        get() = RemotePrefsRouting.CORE_PREF_KEYS

    fun isCoreKey(rawKey: String): Boolean = RemotePrefsRouting.shardIndexForKey(rawKey) == null
}
