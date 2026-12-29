package io.github.leekin2.xhyperisland.xposed.reply

import io.github.leekin2.xhyperisland.xposed.reply.ReplySender.Result
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyDeliveryTest {

    private val sentWith = mutableListOf<String>()
    private var lookups = 0

    private fun deliver(
        known: String?,
        current: CurrentReply<String> = CurrentReply.Unknown,
        answers: Map<String, Result> = emptyMap(),
    ): ReplyOutcome = deliverReply(
        known = known,
        current = { lookups++; current },
        isSame = { a, b -> a == b },
        send = { reply ->
            sentWith += reply
            answers[reply] ?: Result.Sent
        },
    )

    @Test
    fun `the button of the island is enough when it works`() {
        assertEquals(ReplyOutcome(Result.Sent, "first_try"), deliver("old", CurrentReply.Button("new")))
        assertEquals(listOf("old"), sentWith)
        assertEquals(1, lookups)
    }

    @Test
    fun `a withdrawn button is replaced by the one the notification has now`() {
        val outcome = deliver("old", CurrentReply.Button("new"), mapOf("old" to Result.Canceled))
        assertEquals(ReplyOutcome(Result.Sent, "canceled+new_button_sent"), outcome)
        assertEquals(listOf("old", "new"), sentWith)
    }

    @Test
    fun `the same dead button is not pressed twice`() {
        val outcome = deliver("old", CurrentReply.Button("old"), mapOf("old" to Result.Canceled))
        assertEquals(ReplyOutcome(Result.Canceled, "canceled+same_button"), outcome)
        assertEquals(listOf("old"), sentWith)
    }

    @Test
    fun `a button that belongs to another chat now is never pressed`() {
        val outcome = deliver("button", CurrentReply.OtherChat("button"))
        assertEquals(ReplyOutcome(Result.Canceled, "button_of_other_chat"), outcome)
        assertEquals(emptyList<String>(), sentWith)
    }

    @Test
    fun `a chat that left its notification can still use a button of its own`() {
        assertEquals(ReplyOutcome(Result.Sent, "first_try"), deliver("mine", CurrentReply.OtherChat("theirs")))
        assertEquals(ReplyOutcome(Result.Sent, "first_try"), deliver("mine", CurrentReply.OtherChat(null)))
        assertEquals(listOf("mine", "mine"), sentWith)
    }

    @Test
    fun `the button of another chat is no replacement for a dead one`() {
        val outcome = deliver("mine", CurrentReply.OtherChat("theirs"), mapOf("mine" to Result.Canceled))
        assertEquals(ReplyOutcome(Result.Canceled, "canceled+other_chat"), outcome)
        assertEquals(listOf("mine"), sentWith)
        assertEquals("no_button+other_chat", deliver(null, CurrentReply.OtherChat("theirs")).note)
        assertEquals(listOf("mine"), sentWith)
    }

    @Test
    fun `without a button the notification is asked for one`() {
        assertEquals(ReplyOutcome(Result.Sent, "no_button+new_button_sent"), deliver(null, CurrentReply.Button("new")))
        assertEquals(listOf("new"), sentWith)
    }

    @Test
    fun `the note tells why nothing could be sent`() {
        val dead = mapOf("old" to Result.Canceled, "new" to Result.Failed("SecurityException"))
        assertEquals("canceled+notification_gone", deliver("old", CurrentReply.Gone, dead).note)
        assertEquals("canceled+button_gone", deliver("old", CurrentReply.NoButton, dead).note)
        assertEquals("canceled+unknown", deliver("old", CurrentReply.Unknown, dead).note)
        assertEquals("SecurityException+same_button", deliver("new", CurrentReply.Button("new"), dead).note)
        assertEquals(
            ReplyOutcome(Result.Failed("SecurityException"), "canceled+new_button_SecurityException"),
            deliver("old", CurrentReply.Button("new"), dead),
        )
        assertEquals(ReplyOutcome(Result.Canceled, "no_button+notification_gone"), deliver(null, CurrentReply.Gone))
    }

    @Test
    fun `formats pending intent target kinds including service variants and missing record notes`() {
        assertEquals(
            "service",
            formatReplyTarget(
                isBroadcast = false,
                isForegroundService = false,
                isService = true,
                isActivity = false,
                isImmutable = false,
            ),
        )
        assertEquals(
            "foreground_service immutable",
            formatReplyTarget(
                isBroadcast = false,
                isForegroundService = true,
                isService = false,
                isActivity = false,
                isImmutable = true,
            ),
        )
        assertEquals(
            "receiver",
            formatReplyTarget(
                isBroadcast = true,
                isForegroundService = false,
                isService = false,
                isActivity = false,
                isImmutable = false,
            ),
        )
        assertEquals("record_missing service", formatReplyDecision("record_missing", "service"))
        assertEquals("record_missing", formatReplyDecision("record_missing", null))
    }

    @Test
    fun `open chat falls back to matching chat metadata when record is gone and never opens wrong chat`() {
        assertEquals(
            "live",
            resolveOpenChatTarget(requestedChat = 10L, liveEntry = "live", lastMetaChat = 10L, lastMetaTarget = "meta"),
        )
        assertEquals(
            "meta",
            resolveOpenChatTarget(requestedChat = 10L, liveEntry = null, lastMetaChat = 10L, lastMetaTarget = "meta"),
        )
        assertEquals(
            null,
            resolveOpenChatTarget(requestedChat = 11L, liveEntry = null, lastMetaChat = 10L, lastMetaTarget = "meta"),
        )
    }
}
