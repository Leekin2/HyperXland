package io.github.leekin2.xhyperisland.core.data

import io.github.leekin2.xhyperisland.data.RemotePrefsRouting

object CorePrefKeys {

    const val PREF_RUN_WITH_ORIGINAL = "pref_run_with_original"
    const val PREF_ORIGINAL_LSPOSED_STATE = "pref_original_lsposed_state"
    const val PREF_ORIGINAL_CONFIRMED_OFF = "pref_original_confirmed_off"
    const val PREF_COPY_CODE = "pref_copy_code"
    const val PREF_ISLAND_REPLY = "pref_island_reply"
    const val PREF_XIAOMI_REPLY_BOX = "pref_xiaomi_reply_box"
    const val PREF_GUARD_RESET_AT = "pref_guard_reset_at"

    val KEYS: Set<String>
        get() = RemotePrefsRouting.CORE_PREF_KEYS

    fun isCoreKey(rawKey: String): Boolean = RemotePrefsRouting.shardIndexForKey(rawKey) == null
}
