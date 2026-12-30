package io.github.leekin2.xhyperisland.xposed.reply

/**
 * Most apps give every chat a notification of its own. Some use one for all of them: a message from someone
 * else then takes over the notification, its key and often even its reply button.
 */
data class ChatIdentity(val shortcutId: String?, val name: String) {

    /** null when the two do not say enough to tell. */
    fun isSameChatAs(other: ChatIdentity): Boolean? = when {
        shortcutId != null && other.shortcutId != null -> shortcutId == other.shortcutId
        name.isEmpty() || other.name.isEmpty() -> null
        else -> name == other.name
    }
}

/**
 * In-memory snapshot of one chat that can be replied to or opened in a small window.
 */
data class ReplyEntry<ActionT, IntentT, IconT>(
    val key: String,
    /** Number of the chat. The notification [key] gets a new one when another chat takes it over. */
    val chat: Long,
    val identity: ChatIdentity,
    val packageName: String,
    val chatTitle: String,
    val sender: String,
    val lastMessage: String,
    val isGroup: Boolean,
    val replyHint: String? = null,
    val replyAction: ActionT? = null,
    val contentIntent: IntentT? = null,
    val avatar: IconT? = null,
    val user: Any? = null,
    val postTime: Long = 0L,
    val draft: String = "",
    val removedWhileOpen: Boolean = false,
    val recentLines: List<String> = emptyList(),
)

/**
 * Bounded in-memory store of the chats behind the notifications of the selected apps.
 *
 * Refreshed on every post so stale [android.app.PendingIntent] references are replaced even on silent
 * updates. Preserves unsent drafts across updates and keeps a chat alive while its reply box is open, even
 * if its notification is dismissed or taken over by another chat in the meantime.
 */
class ReplyStore<ActionT, IntentT, IconT>(
    private val maxEntries: Int = MAX_ENTRIES,
    private val isSameButton: (ActionT, ActionT) -> Boolean = { a, b -> a == b },
) {
    private val entries = LinkedHashMap<String, ReplyEntry<ActionT, IntentT, IconT>>(32, 0.75f, false)
    private var openChat: Long? = null

    /** The open chat once its notification belongs to another one. */
    private var parted: ReplyEntry<ActionT, IntentT, IconT>? = null
    private var lastChat = 0L

    @Synchronized
    fun upsert(
        key: String,
        packageName: String,
        chatTitle: String,
        sender: String,
        lastMessage: String,
        isGroup: Boolean,
        replyHint: String? = null,
        replyAction: ActionT? = null,
        contentIntent: IntentT? = null,
        avatar: IconT? = null,
        user: Any? = null,
        identity: ChatIdentity = ChatIdentity(null, chatTitle),
        postTime: Long = 0L,
        recentLines: List<String> = emptyList(),
    ): ReplyEntry<ActionT, IntentT, IconT> {
        val before = entries.remove(key)
        val known = listOfNotNull(before, parted?.takeIf { it.key == key })
            .firstOrNull { it.identity.isSameChatAs(identity) != false }
        if (known != null && known === parted) {
            parted = null
        } else if (before != null && before !== known && before.chat == openChat) {
            // The system may have turned the old button into the one of the new chat.
            parted = before.copy(
                replyAction = before.replyAction?.takeUnless { replyAction != null && isSameButton(it, replyAction) },
                contentIntent = before.contentIntent?.takeUnless { it == contentIntent },
            )
        }
        val entry = ReplyEntry(
            key = key,
            chat = known?.chat ?: ++lastChat,
            identity = identity.copy(shortcutId = identity.shortcutId ?: known?.identity?.shortcutId),
            packageName = packageName,
            chatTitle = chatTitle,
            sender = sender,
            lastMessage = lastMessage,
            isGroup = isGroup,
            replyHint = replyHint ?: known?.replyHint,
            replyAction = replyAction ?: known?.replyAction?.takeIf { known.chat == openChat },
            contentIntent = contentIntent ?: known?.contentIntent,
            avatar = avatar ?: known?.avatar,
            user = user ?: before?.user,
            postTime = postTime,
            draft = known?.draft.orEmpty(),
            removedWhileOpen = false,
            recentLines = recentLines,
        )
        entries[key] = entry
        evictIfNeeded()
        return entry
    }

    /** The chat this notification shows now. */
    @Synchronized
    fun get(key: String): ReplyEntry<ActionT, IntentT, IconT>? = entries[key]

    /** The open chat is found even after its notification has gone to another one. */
    @Synchronized
    fun chat(number: Long): ReplyEntry<ActionT, IntentT, IconT>? =
        entries.values.firstOrNull { it.chat == number } ?: parted?.takeIf { it.chat == number }

    @Synchronized
    fun saveDraft(chat: Long, draft: String) {
        if (parted?.chat == chat) parted = parted?.copy(draft = draft)
        val current = entries.values.firstOrNull { it.chat == chat } ?: return
        entries[current.key] = current.copy(draft = draft)
    }

    fun clearDraft(chat: Long) = saveDraft(chat, "")

    /**
     * Marks [chat] as currently open in the reply box, or null when the box closes.
     * A previously open chat whose notification is gone by now is dropped.
     */
    @Synchronized
    fun setOpen(chat: Long?) {
        val previous = openChat
        if (previous != chat) {
            entries.values.firstOrNull { it.chat == previous && it.removedWhileOpen }?.let { entries.remove(it.key) }
            if (parted?.chat != chat) parted = null
        }
        openChat = chat
        evictIfNeeded()
    }

    /** Whether the chat this notification shows now is the one the reply box is open for. */
    @Synchronized
    fun isOpen(key: String): Boolean = openChat != null && entries[key]?.chat == openChat

    @Synchronized
    fun openChat(): Long? = openChat

    /**
     * Drops [key] unless the reply box of its chat is currently open, in which case it stays until closed.
     */
    @Synchronized
    fun remove(key: String) {
        val current = entries[key] ?: return
        if (current.chat == openChat) {
            entries[key] = current.copy(removedWhileOpen = true)
        } else {
            entries.remove(key)
        }
    }

    @Synchronized
    fun size(): Int = entries.size

    @Synchronized
    fun clear() {
        entries.clear()
        parted = null
        openChat = null
    }

    private fun evictIfNeeded() {
        if (entries.size <= maxEntries) return
        val iterator = entries.entries.iterator()
        while (entries.size > maxEntries && iterator.hasNext()) {
            val next = iterator.next()
            if (next.value.chat == openChat) continue
            iterator.remove()
        }
    }

    companion object {
        const val MAX_ENTRIES = 50
    }
}
