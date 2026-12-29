package io.github.leekin2.xhyperisland.xposed.islanddispatch

import android.content.Context
import android.content.Intent
import io.github.leekin2.xhyperisland.xposed.hook.ActiveIslandDismissHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract

/** The island one of our buttons sits on; the button carries it along to close it when it is pressed. */
internal data class ButtonIsland(
    /** Key of the app's own notification. */
    val sourceKey: String,
    /** Our separate notification that carries the island, unless it is [restyled]. */
    val notifId: Int,
    /** With "Island card" on, the app's own notification carries the island and has to stay. */
    val restyled: Boolean,
    /** Number of the chat in the reply store, 0 without one. */
    val chat: Long = 0L,
) {
    /** Distinct per `(sourceKey, chat)` so `FLAG_UPDATE_CURRENT` never rewrites an older card's chat id. */
    fun intentIdentifier(): String = if (chat != 0L) "$sourceKey#$chat" else sourceKey

    fun requestCode(base: Int): Int {
        val chatHash = (chat xor (chat ushr 32)).toInt()
        val mixed = (sourceKey.hashCode() * 31) xor chatHash
        return base xor (mixed and 0xFFFF)
    }

    fun writeTo(intent: Intent) {
        intent.setIdentifier(intentIdentifier())
        intent.putExtra(EXTRA_SOURCE_KEY, sourceKey)
        intent.putExtra(EXTRA_NOTIF_ID, notifId)
        intent.putExtra(EXTRA_RESTYLED, restyled)
        intent.putExtra(EXTRA_CHAT, chat)
    }

    /** Main thread. */
    fun close(context: Context) {
        if (restyled) ActiveIslandDismissHook.dismiss(sourceKey) else IslandDispatcher.cancel(context, notifId)
    }

    companion object {
        private const val EXTRA_SOURCE_KEY = "source_key"
        private const val EXTRA_NOTIF_ID = "notif_id"
        private const val EXTRA_RESTYLED = "restyled"
        private const val EXTRA_CHAT = "chat"

        fun readFrom(intent: Intent) = ButtonIsland(
            sourceKey = intent.getStringExtra(EXTRA_SOURCE_KEY).orEmpty(),
            notifId = intent.getIntExtra(EXTRA_NOTIF_ID, IslandDispatchContract.NOTIF_ID),
            restyled = intent.getBooleanExtra(EXTRA_RESTYLED, false),
            chat = intent.getLongExtra(EXTRA_CHAT, 0L),
        )
    }
}
