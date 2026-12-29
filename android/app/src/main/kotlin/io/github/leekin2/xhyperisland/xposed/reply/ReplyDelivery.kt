package io.github.leekin2.xhyperisland.xposed.reply

/** The reply button of the app's notification as the system has it right now. */
internal sealed interface CurrentReply<out ReplyT> {
    data class Button<ReplyT>(val reply: ReplyT) : CurrentReply<ReplyT>

    /** The app shows another chat in this notification by now. Its button must never get the reply. */
    data class OtherChat<ReplyT>(val reply: ReplyT?) : CurrentReply<ReplyT>
    data object NoButton : CurrentReply<Nothing>
    data object Gone : CurrentReply<Nothing>
    data object Unknown : CurrentReply<Nothing>
}

/** [note] goes into the status report, so it holds neither text nor names. */
internal data class ReplyOutcome(val result: ReplySender.Result, val note: String)

/**
 * Sends with the button the island was made with. An app can withdraw that button while the reply is being
 * written; then the one its notification carries now gets a try. An app can also hand the very same button to
 * another chat; then nothing is sent, because it would reach the wrong person.
 */
internal fun <ReplyT : Any> deliverReply(
    known: ReplyT?,
    current: () -> CurrentReply<ReplyT>,
    isSame: (ReplyT, ReplyT) -> Boolean,
    send: (ReplyT) -> ReplySender.Result,
): ReplyOutcome {
    val now = current()
    if (known != null && now is CurrentReply.OtherChat && now.reply?.let { isSame(known, it) } == true) {
        return ReplyOutcome(ReplySender.Result.Canceled, "button_of_other_chat")
    }
    val first = if (known == null) ReplySender.Result.Canceled else send(known)
    if (first == ReplySender.Result.Sent) return ReplyOutcome(first, "first_try")
    val why = if (known == null) "no_button" else first.word()
    return when (now) {
        CurrentReply.Gone -> ReplyOutcome(first, "$why+notification_gone")
        CurrentReply.NoButton -> ReplyOutcome(first, "$why+button_gone")
        CurrentReply.Unknown -> ReplyOutcome(first, "$why+unknown")
        is CurrentReply.OtherChat -> ReplyOutcome(first, "$why+other_chat")
        is CurrentReply.Button -> when {
            known != null && isSame(known, now.reply) -> ReplyOutcome(first, "$why+same_button")
            else -> send(now.reply).let { ReplyOutcome(it, "$why+new_button_${it.word()}") }
        }
    }
}

private fun ReplySender.Result.word(): String = when (this) {
    ReplySender.Result.Sent -> "sent"
    ReplySender.Result.Canceled -> "canceled"
    is ReplySender.Result.Failed -> cause
}

/** Formats the target kind of a PendingIntent for the status report. */
internal fun formatReplyTarget(
    isBroadcast: Boolean,
    isForegroundService: Boolean,
    isService: Boolean,
    isActivity: Boolean,
    isImmutable: Boolean,
): String {
    val kind = when {
        isBroadcast -> "receiver"
        isForegroundService -> "foreground_service"
        isService -> "service"
        isActivity -> "activity"
        else -> "unknown"
    }
    return if (isImmutable) "$kind immutable" else kind
}

/** Formats the reason column of a REPLY status-log entry. */
internal fun formatReplyDecision(note: String, target: String?): String =
    listOfNotNull(note.takeIf { it.isNotBlank() }, target?.takeIf { it.isNotBlank() }).joinToString(" ")

/**
 * Picks the chat target to open from the reply box: prefers the live store entry, falls back to
 * the remembered box metadata only when its chat id matches exactly, never opening another chat.
 */
internal fun <T : Any> resolveOpenChatTarget(
    requestedChat: Long,
    liveEntry: T?,
    lastMetaChat: Long?,
    lastMetaTarget: T?,
): T? = liveEntry ?: lastMetaTarget?.takeIf { lastMetaChat == requestedChat }
