package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageGateTest {

    private fun basePost(
        key: String = "0|com.whatsapp|1|null|1000",
        groupKey: String? = "0|com.whatsapp|g:chats",
        packageName: String = "",
        kind: MessageGate.Kind = MessageGate.Kind.MESSAGE,
        signature: String = "Ali\u0000Selam",
        messageTime: Long = 100_000L,
        messageCount: Int = 1,
        whenTime: Long = 100_000L,
        postTime: Long = 100_000L,
        now: Long = 100_500L,
        fromSelf: Boolean = false,
        promoted: Boolean = false,
        interruptive: Boolean = false,
        locked: Boolean = false,
        screenOn: Boolean = true,
        flaggedSilent: Boolean = false,
        groupSummary: Boolean = false,
        groupAlertBehavior: Int = MessageGate.GROUP_ALERT_ALL,
        onlyAlertOnce: Boolean = false,
        importance: Int? = 4,
        dndBlocked: Boolean = false,
        dndRuleChosen: Boolean = false,
        channelChosen: Boolean = false,
        liveAllowed: Boolean = false,
        liveFinished: Boolean = false,
        terminalResult: Boolean = false,
        canHold: Boolean = true,
        islandAvailable: Boolean = true,
        islandHidden: Boolean = false,
    ) = MessageGate.Post(
        key = key,
        groupKey = groupKey,
        packageName = packageName,
        kind = kind,
        signature = signature,
        messageTime = messageTime,
        messageCount = messageCount,
        whenTime = whenTime,
        postTime = postTime,
        now = now,
        fromSelf = fromSelf,
        promoted = promoted,
        interruptive = interruptive,
        locked = locked,
        screenOn = screenOn,
        flaggedSilent = flaggedSilent,
        groupSummary = groupSummary,
        groupAlertBehavior = groupAlertBehavior,
        onlyAlertOnce = onlyAlertOnce,
        importance = importance,
        dndBlocked = dndBlocked,
        dndRuleChosen = dndRuleChosen,
        channelChosen = channelChosen,
        liveAllowed = liveAllowed,
        liveFinished = liveFinished,
        terminalResult = terminalResult,
        canHold = canHold,
        islandAvailable = islandAvailable,
        islandHidden = islandHidden,
    )

    @Test
    fun rule1HardBlocksAlwaysLeave() {
        val gate = MessageGate()
        assertEquals(MessageGate.Action.LEAVE, gate.decide(basePost(promoted = true)).action)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(basePost(key = "k2", interruptive = true)).action)
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "k3", interruptive = true, groupSummary = true)).action,
        )
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "k4", interruptive = true, kind = MessageGate.Kind.RESTYLE)).action,
        )
        assertEquals(MessageGate.Action.LEAVE, gate.decide(basePost(key = "k5", locked = true)).action)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(basePost(key = "k6", screenOn = false)).action)
        assertEquals(MessageGate.Action.SHOW, gate.decide(basePost(key = "k7")).action)
    }

    @Test
    fun fullscreenLeavesMessagesToThePhoneAndKeepsJobs() {
        val gate = MessageGate()
        val message = gate.decide(basePost(islandHidden = true))
        assertEquals(MessageGate.Action.LEAVE, message.action)
        assertEquals("fullscreen", message.reason)

        // The summary must not be held either, it may be the one that alerts.
        val summary = gate.decide(basePost(key = "sum", groupSummary = true, islandHidden = true))
        assertEquals(MessageGate.Action.LEAVE, summary.action)
        assertFalse(summary.scheduleFallback)

        val job = basePost(key = "job", kind = MessageGate.Kind.LIVE, signature = "p=10", liveAllowed = true, islandHidden = true)
        assertEquals(MessageGate.Action.SHOW, gate.decide(job).action)
        val card = basePost(key = "card", kind = MessageGate.Kind.RESTYLE, islandHidden = true)
        assertEquals(MessageGate.Action.SHOW, gate.decide(card).action)
    }

    @Test
    fun messageSeenInFullscreenIsNotShownAgainAfterwards() {
        val gate = MessageGate()
        gate.decide(basePost(islandHidden = true))
        val again = gate.decide(basePost(now = 103_000L, postTime = 103_000L))
        assertEquals(MessageGate.Action.LEAVE, again.action)
        val next = gate.decide(
            basePost(signature = "Ali\u0000Yeni", messageTime = 104_000L, whenTime = 104_000L, postTime = 104_000L, now = 104_100L),
        )
        assertEquals(MessageGate.Action.SHOW, next.action)
    }

    @Test
    fun rule2SilentAndGroupAlertBehavior() {
        val gate = MessageGate()
        assertEquals(MessageGate.Action.LEAVE, gate.decide(basePost(key = "s1", flaggedSilent = true)).action)

        // Summary with GROUP_ALERT_CHILDREN leaves and marks the group.
        val summary = gate.decide(
            basePost(
                key = "sum",
                groupKey = "g1",
                groupSummary = true,
                groupAlertBehavior = MessageGate.GROUP_ALERT_CHILDREN,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, summary.action)

        // Child with GROUP_ALERT_SUMMARY under a GROUP_ALERT_CHILDREN summary is silent -> LEAVE.
        val silentChild = gate.decide(
            basePost(
                key = "c1",
                groupKey = "g1",
                groupSummary = false,
                groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, silentChild.action)

        // Child with GROUP_ALERT_CHILDREN under that summary alerts normally -> SHOW.
        val alertChild = gate.decide(
            basePost(
                key = "c2",
                groupKey = "g1",
                groupSummary = false,
                groupAlertBehavior = MessageGate.GROUP_ALERT_CHILDREN,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, alertChild.action)

        // LIVE bypasses rule 2 silent flag.
        val live = gate.decide(
            basePost(
                key = "l1",
                kind = MessageGate.Kind.LIVE,
                flaggedSilent = true,
                liveAllowed = true,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, live.action)
    }

    @Test
    fun rule3GroupSummaryDecisions() {
        val gate = MessageGate()
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "sumR", kind = MessageGate.Kind.RESTYLE, groupSummary = true)).action,
        )
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "sumNoHold", groupSummary = true, canHold = false)).action,
        )

        val first = gate.decide(summaryPost(signature = "2 chats", at = 10_000L))
        assertEquals(MessageGate.Action.HOLD, first.action)
        assertTrue(first.scheduleFallback)

        // Same summary again -> HOLD without fallback.
        val dup = gate.decide(summaryPost(signature = "2 chats", at = 15_000L))
        assertEquals(MessageGate.Action.HOLD, dup.action)
        assertFalse(dup.scheduleFallback)

        // Active summary with onlyAlertOnce -> LEAVE.
        val alertOnce = gate.decide(summaryPost(signature = "3 chats", at = 16_000L).copy(onlyAlertOnce = true))
        assertEquals(MessageGate.Action.LEAVE, alertOnce.action)
    }

    /** A plain "2 chats" summary: no message time of its own, posted and handled at the same moment. */
    private fun summaryPost(
        signature: String,
        at: Long,
        key: String = "sum",
        groupKey: String = "g",
    ) = basePost(
        key = key,
        groupKey = groupKey,
        signature = signature,
        messageTime = 0L,
        messageCount = 0,
        whenTime = at,
        postTime = at,
        now = at,
        groupSummary = true,
    )

    private fun childPost(
        at: Long,
        key: String = "c1",
        groupKey: String = "g",
        signature: String = "Ali\u0000Selam",
        messageTime: Long = at,
        groupAlertBehavior: Int = MessageGate.GROUP_ALERT_ALL,
    ) = basePost(
        key = key,
        groupKey = groupKey,
        signature = signature,
        messageTime = messageTime,
        whenTime = messageTime,
        postTime = at,
        now = at,
        groupAlertBehavior = groupAlertBehavior,
    )

    /** What the hook does for a message: announce the child, decide, and report the island when shown. */
    private fun MessageGate.receive(post: MessageGate.Post): MessageGate.Action {
        noteChild(post.key, post.groupKey)
        val action = decide(post).action
        if (action == MessageGate.Action.SHOW) onShown(post.key, post.groupKey, post.now)
        return action
    }

    /** What the hook does for a summary. */
    private fun MessageGate.receiveSummary(post: MessageGate.Post): MessageGate.Decision {
        noteSummary(
            key = post.key,
            groupKey = post.groupKey,
            postTime = post.postTime,
            alerts = post.groupAlertBehavior != MessageGate.GROUP_ALERT_CHILDREN && !post.flaggedSilent,
            onlyAlertOnce = post.onlyAlertOnce,
            now = post.now,
        )
        return decide(post)
    }

    /** Telegram with two or more chats: the summary first, then every chat again, all of them muted. */
    private fun telegramChat(key: String, at: Long, messageTime: Long = at) = childPost(
        key = key,
        at = at,
        signature = "$key\u0000$messageTime",
        messageTime = messageTime,
        groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY,
    ).copy(onlyAlertOnce = true)

    @Test
    fun telegramShowsOnlyTheChatWithTheNewMessage() {
        val gate = MessageGate()
        gate.receiveSummary(summaryPost(signature = "2 messages in 2 chats", at = 100_000L))
        assertEquals(MessageGate.Action.SHOW, gate.receive(telegramChat("ali", at = 100_010L)))
        assertEquals(MessageGate.Action.SHOW, gate.receive(telegramChat("ayse", at = 100_020L)))

        // A minute and a half later Ayşe writes again; Ali's chat is only sent along.
        val summary = gate.receiveSummary(summaryPost(signature = "3 messages in 2 chats", at = 190_000L))
        assertEquals(MessageGate.Action.HOLD, summary.action)
        assertEquals(MessageGate.Action.LEAVE, gate.receive(telegramChat("ali", at = 190_010L, messageTime = 100_010L)))
        assertEquals(MessageGate.Action.SHOW, gate.receive(telegramChat("ayse", at = 190_020L)))
        assertFalse(gate.needsFallback("sum", "g", 190_000L))
    }

    @Test
    fun telegramMessageSentWithoutSoundStaysQuiet() {
        val gate = MessageGate()
        gate.receiveSummary(summaryPost(signature = "1", at = 100_000L))
        gate.receive(telegramChat("ali", at = 100_010L))

        // Telegram marks the summary "alert once" when the new message must not make a sound.
        val quiet = summaryPost(signature = "2", at = 160_000L).copy(onlyAlertOnce = true)
        assertEquals(MessageGate.Action.LEAVE, gate.receiveSummary(quiet).action)
        // System UI may ask twice about one post; the answer stays the same.
        gate.receiveSummary(quiet)
        val message = gate.decide(telegramChat("ali", at = 160_010L))
        assertEquals(MessageGate.Action.LEAVE, message.action)
        assertFalse(message.awaitSummary)

        // The next one is a normal message again.
        gate.receiveSummary(summaryPost(signature = "3", at = 220_000L))
        assertEquals(MessageGate.Action.SHOW, gate.receive(telegramChat("ali", at = 220_010L)))
    }

    @Test
    fun alertOnceSummaryAlertsAgainAfterItWasCleared() {
        val gate = MessageGate()
        val first = summaryPost(signature = "1", at = 100_000L).copy(onlyAlertOnce = true)
        gate.receiveSummary(first)
        // The same post reported a second time is not an update of itself.
        gate.receiveSummary(first)
        assertEquals(MessageGate.Action.SHOW, gate.receive(telegramChat("ali", at = 100_010L)))

        gate.onRemoved("sum")
        gate.receiveSummary(summaryPost(signature = "2", at = 160_000L).copy(onlyAlertOnce = true))
        assertEquals(MessageGate.Action.SHOW, gate.receive(telegramChat("ali", at = 160_010L)))
    }

    @Test
    fun whatsAppSendsTheMessageRightBeforeItsSummary() {
        // A normal message can alert on its own and does not wait for anything.
        val gate = MessageGate()
        assertEquals(MessageGate.Action.SHOW, gate.receive(childPost(at = 100_000L)))
        gate.receiveSummary(summaryPost(signature = "1", at = 100_002L))
        assertFalse(gate.needsFallback("sum", "g", 100_002L))

        // WhatsApp Web is open: message and summary are both silent, and the message comes first.
        val silent = childPost(
            at = 200_000L,
            signature = "Ali\u0000Yeni",
            groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY,
        )
        val message = gate.decide(silent)
        assertEquals(MessageGate.Action.LEAVE, message.action)
        assertTrue(message.awaitSummary)
        val summary = gate.receiveSummary(
            summaryPost(signature = "2", at = 200_002L)
                .copy(groupAlertBehavior = MessageGate.GROUP_ALERT_CHILDREN),
        )
        assertEquals(MessageGate.Action.LEAVE, summary.action)
        assertFalse(gate.isAnnounced("c1", "g", since = 200_000L))
        assertFalse("already told, later reposts are not new", gate.decide(silent.copy(now = 201_000L)).awaitSummary)
    }

    @Test
    fun mutedMessageBeforeAnAlertingSummaryIsShownWhenTheSummaryArrives() {
        val gate = MessageGate()
        val muted = childPost(at = 100_000L, groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY)
        gate.noteChild(muted.key, muted.groupKey)
        assertTrue(gate.decide(muted).awaitSummary)
        assertFalse("no summary yet", gate.isAnnounced("c1", "g", since = 100_000L))

        assertEquals(MessageGate.Action.HOLD, gate.receiveSummary(summaryPost(signature = "1", at = 100_040L)).action)
        assertTrue(gate.isAnnounced("c1", "g", since = 100_000L))
        assertTrue("the summary speaks for it if the island fails", gate.needsFallback("sum", "g", 100_040L))
        gate.onShown("c1", "g", 100_350L)
        assertFalse("one alert is enough", gate.needsFallback("sum", "g", 100_040L))

        // Read or dismissed while it was waiting.
        gate.onRemoved("c1")
        assertFalse(gate.isAnnounced("c1", "g", since = 100_000L))
    }

    @Test
    fun quietSummariesAreLeftToTheSystem() {
        val gate = MessageGate()
        val summary = summaryPost(signature = "2 chats", at = 10_000L)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(summary.copy(key = "s1", importance = 2)).action)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(summary.copy(key = "s2", dndBlocked = true)).action)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(summary.copy(key = "s3", kind = MessageGate.Kind.LIVE)).action)
        // System UI restarted and reports an old summary again.
        assertEquals(MessageGate.Action.LEAVE, gate.decide(summary.copy(key = "s4", now = 60_000L)).action)
    }

    @Test
    fun rule4RestyleShows() {
        val gate = MessageGate()
        assertEquals(MessageGate.Action.SHOW, gate.decide(basePost(kind = MessageGate.Kind.RESTYLE)).action)
    }

    /** The card of a message in the panel follows its notification, but an island is only for news. */
    private fun cardPost(text: String = "Selam", at: Long = 100_000L, sentAt: Long = at) = basePost(
        kind = MessageGate.Kind.RESTYLE,
        signature = "Ali\u0000$text",
        messageTime = sentAt,
        whenTime = sentAt,
        postTime = at,
        now = at + 300L,
    ).copy(opensForNews = true)

    @Test
    fun rule4CardOpensItsIslandForNewsOnly() {
        val gate = MessageGate()
        assertEquals(MessageGate.Decision(MessageGate.Action.SHOW, "restyle"), gate.decide(cardPost()))

        // WhatsApp adds the user's own answer to the notification.
        val answer = gate.decide(cardPost(text = "Geliyorum", at = 110_000L).copy(fromSelf = true))
        assertEquals(MessageGate.Action.SHOW, answer.action)
        assertTrue(answer.cardOnly)
        assertEquals("card_only_from_self", answer.reason)

        // Another chat got a message and the app sends this one along once more, much later.
        val again = gate.decide(cardPost(text = "Geliyorum", at = 900_000L, sentAt = 110_000L))
        assertTrue(again.cardOnly)
        assertEquals("card_only_not_new", again.reason)

        val news = gate.decide(cardPost(text = "Tamam", at = 905_000L))
        assertEquals(MessageGate.Decision(MessageGate.Action.SHOW, "restyle"), news)
    }

    @Test
    fun rule4OldMessagesOnlyGetTheirCardBackAfterARestart() {
        val old = MessageGate().decide(cardPost(at = 100_000L).copy(now = 400_000L))
        assertEquals(MessageGate.Action.SHOW, old.action)
        assertTrue(old.cardOnly)
        assertEquals("card_only_stale_post_time", old.reason)

        val gate = MessageGate()
        gate.remember(cardPost(text = "Duran", at = 390_000L))
        assertTrue(gate.decide(cardPost(text = "Duran", at = 401_000L, sentAt = 390_000L)).cardOnly)
    }

    @Test
    fun rule4QuietNotificationsDoNotBecomeCards() {
        val gate = MessageGate()
        val muted = cardPost().copy(importance = 2)
        assertEquals(MessageGate.Decision(MessageGate.Action.LEAVE, "low_importance"), gate.decide(muted))
        // Nothing changed about it: a second quiet message is left alone, too.
        assertEquals(MessageGate.Action.LEAVE, gate.decide(cardPost(text = "Iki", at = 105_000L).copy(importance = 2)).action)
        assertEquals(
            MessageGate.Decision(MessageGate.Action.LEAVE, "silent"),
            gate.decide(cardPost().copy(key = "k2", flaggedSilent = true)),
        )
        // The user picked this very channel.
        assertEquals(
            MessageGate.Decision(MessageGate.Action.SHOW, "restyle"),
            gate.decide(cardPost().copy(key = "k3", importance = 2, channelChosen = true)),
        )
    }

    @Test
    fun rule4ACardStaysACardWhenItsNextUpdateIsQuiet() {
        val gate = MessageGate()
        gate.decide(cardPost())
        val quiet = gate.decide(cardPost(text = "Iki", at = 105_000L).copy(importance = 2))
        assertEquals(MessageGate.Action.SHOW, quiet.action)
        assertTrue(quiet.cardOnly)
        assertEquals("card_only_low_importance", quiet.reason)
        val extended = gate.decide(cardPost(text = "Uc", at = 106_000L).copy(flaggedSilent = true))
        assertEquals("card_only_silent", extended.reason)

        // On the lock screen it turned into an ordinary notification again.
        gate.decide(cardPost(text = "Dort", at = 107_000L).copy(locked = true))
        assertEquals(MessageGate.Action.LEAVE, gate.decide(cardPost(text = "Bes", at = 108_000L).copy(importance = 2)).action)

        gate.decide(cardPost(text = "Alti", at = 109_000L))
        gate.onRemoved(cardPost().key, now = 110_000L)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(cardPost(text = "Yedi", at = 111_000L).copy(importance = 2)).action)
    }

    @Test
    fun rule4DoNotDisturbKeepsTheIslandOfACardClosed() {
        val gate = MessageGate()
        val blocked = gate.decide(cardPost().copy(dndBlocked = true))
        assertEquals("card_only_dnd_blocked", blocked.reason)
        assertTrue(blocked.cardOnly)
        val chosen = gate.decide(cardPost(text = "Iki", at = 105_000L).copy(dndBlocked = true, dndRuleChosen = true))
        assertFalse(chosen.cardOnly)
    }

    @Test
    fun rule4CardWaitsForTheSummaryThatAnnouncesIt() {
        val gate = MessageGate()
        val child = cardPost().copy(groupKey = "g", groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY)
        val first = gate.decide(child)
        assertEquals(MessageGate.Action.SHOW, first.action)
        assertTrue(first.cardOnly)
        assertTrue(first.awaitSummary)
        assertFalse(gate.isAnnounced(child.key, "g", since = child.now))
        gate.noteSummary("sum", "g", postTime = child.now + 5L, alerts = true, onlyAlertOnce = false, now = child.now + 10L)
        assertTrue(gate.isAnnounced(child.key, "g", since = child.now))
        // The same message with a picture now, or silent: the island that waits for the summary is still due.
        val withPhoto = child.copy(now = child.now + 100L, postTime = child.now + 100L, onlyAlertOnce = true)
        assertTrue(gate.decide(withPhoto).repeated)
        assertTrue(gate.decide(withPhoto.copy(flaggedSilent = true)).repeated)
        assertTrue(gate.isAnnounced(child.key, "g", since = child.now))
        val answer = cardPost(text = "Geliyorum", at = child.now + 200L).copy(fromSelf = true)
        assertFalse("your own reply ends the waiting", gate.decide(answer).repeated)

        // WhatsApp Web is open: the summary is silent as well.
        val next = cardPost(text = "Iki", at = 120_000L)
            .copy(groupKey = "g", groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY)
        gate.noteSummary("sum", "g", postTime = 119_990L, alerts = false, onlyAlertOnce = false, now = next.now - 20L)
        val silent = gate.decide(next)
        assertEquals("card_only_silent_in_group", silent.reason)
        assertFalse(silent.awaitSummary)
    }

    @Test
    fun rule4SummarySpeaksForCardsTooOldForAnIsland() {
        val gate = MessageGate()
        // After hours without a connection Telegram sends the summary and then all chats at once.
        val summary = summaryPost(signature = "2 chats", at = 1_000_000L)
        gate.noteChild(cardPost().key, "g")
        val held = gate.decide(summary.copy(groupKey = "g"))
        assertEquals(MessageGate.Action.HOLD, held.action)
        gate.noteSummary(summary.key, "g", postTime = 1_000_000L, alerts = true, onlyAlertOnce = false, now = summary.now)
        val old = gate.decide(
            cardPost(at = 1_000_100L, sentAt = 100_000L)
                .copy(groupKey = "g", groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY),
        )
        assertEquals("card_only_stale_message_time", old.reason)
        assertTrue(gate.needsFallback(summary.key, "g", heldAt = summary.now))
    }

    @Test
    fun rule4ResultOfAJobOpensItsIslandEvenOnAQuietChannel() {
        val gate = MessageGate()
        gate.onShown("dl", null, now = 99_000L, packageName = "com.app", isLive = true)
        gate.onShown("dl", null, now = 99_500L, packageName = "com.app", isLive = true, liveFinished = true)
        val result = cardPost(text = "Tamamlandi").copy(packageName = "com.app", importance = 2, terminalResult = true)
        assertEquals(MessageGate.Decision(MessageGate.Action.SHOW, "restyle", liveResult = true), gate.decide(result))
        assertTrue(gate.decide(result.copy(postTime = 101_000L, now = 101_300L)).cardOnly)
    }

    @Test
    fun rule4FinishedCardOfAJobOpensItsIslandOnce() {
        val gate = MessageGate()
        val done = "Is\u0000Tamamlandi"
        val job = basePost(key = "job", packageName = "com.app", kind = MessageGate.Kind.RESTYLE, messageTime = 0L, messageCount = 0)
        gate.decide(job.copy(signature = "Is\u0000Suruyor", now = 99_000L))
        gate.onShown("job", null, now = 99_000L, packageName = "com.app", isLive = true)
        val finished = job.copy(signature = done, contentSignature = done, liveFinished = true)
        assertEquals(MessageGate.Decision(MessageGate.Action.SHOW, "restyle"), gate.decide(finished))
        gate.onShown("job", null, now = 100_500L, packageName = "com.app", isLive = true, liveFinished = true)

        val again = finished.copy(liveFinished = false, opensForNews = true, terminalResult = true, now = 101_500L)
        val repeat = gate.decide(again)
        assertTrue(repeat.cardOnly)
        assertTrue(repeat.repeated)
        assertEquals("restyle", gate.decide(again.copy(signature = "Is\u0000Basarisiz", now = 102_000L)).reason)
    }

    @Test
    fun rule4OldResultStaysQuietWhileAnotherJobOfTheAppRuns() {
        val gate = MessageGate()
        gate.onShown("other", null, now = 99_000L, packageName = "com.app", isLive = true)
        val result = cardPost(text = "Tamamlandi", sentAt = 0L).copy(key = "old", packageName = "com.app", terminalResult = true)
        assertEquals("restyle", gate.decide(result).reason)
        val minutesLater = result.now + 10 * 60_000L
        gate.onShown("other", null, now = minutesLater, packageName = "com.app", isLive = true)
        assertEquals("card_only_not_new", gate.decide(result.copy(postTime = minutesLater, now = minutesLater + 100L)).reason)
    }

    @Test
    fun rule4IslandOfAJobFollowsEveryUpdate() {
        val gate = MessageGate()
        val job = basePost(kind = MessageGate.Kind.RESTYLE, signature = "p=10", onlyAlertOnce = true)
        repeat(3) { assertEquals(MessageGate.Decision(MessageGate.Action.SHOW, "restyle"), gate.decide(job)) }
    }

    @Test
    fun rule5LiveDecisionsThrottleAndFinish() {
        val gate = MessageGate()
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "live0", kind = MessageGate.Kind.LIVE, liveAllowed = false, channelChosen = false)).action,
        )
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "liveCh", kind = MessageGate.Kind.LIVE, liveAllowed = false, channelChosen = true)).action,
        )

        val first = gate.decide(
            basePost(key = "dl", kind = MessageGate.Kind.LIVE, signature = "20%", liveAllowed = true, now = 10_000L),
        )
        assertEquals(MessageGate.Action.SHOW, first.action)
        gate.onShown("dl", null, 10_000L)

        // Duplicate signature: the island already shows it, so the heads-up is held as well.
        val duplicate = basePost(key = "dl", kind = MessageGate.Kind.LIVE, signature = "20%", liveAllowed = true, now = 11_000L)
        assertEquals(MessageGate.Action.HOLD, gate.decide(duplicate).action)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(duplicate.copy(canHold = false)).action)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(duplicate.copy(now = 80_000L)).action)

        // Within 500ms and not finished -> no new island, no heads-up.
        assertEquals(
            MessageGate.Action.HOLD,
            gate.decide(basePost(key = "dl", kind = MessageGate.Kind.LIVE, signature = "40%", liveAllowed = true, now = 10_300L)).action,
        )

        // Within 500ms but liveFinished=true -> SHOW.
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "dl", kind = MessageGate.Kind.LIVE, signature = "done", liveAllowed = true, liveFinished = true, now = 10_350L)).action,
        )
        gate.onShown("dl", null, 10_350L)

        // After 500ms with new signature -> SHOW.
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "dl", kind = MessageGate.Kind.LIVE, signature = "next", liveAllowed = true, now = 11_000L)).action,
        )
    }

    private fun job(signature: String, now: Long) =
        basePost(key = "dl", kind = MessageGate.Kind.LIVE, signature = signature, liveAllowed = true, now = now)

    @Test
    fun anUpdateThatCameTooSoonIsAskedForAgain() {
        val gate = MessageGate()
        assertEquals(0L, gate.decide(job("20%", 10_000L)).retryAfterMs)
        gate.onShown("dl", null, 10_000L)

        val tooSoon = gate.decide(job("40%", 10_120L))
        assertEquals("live_throttled", tooSoon.reason)
        assertEquals(380L, tooSoon.retryAfterMs)
        assertFalse(tooSoon.outdated)

        // What the island already shows needs no second look.
        assertEquals(0L, gate.decide(job("20%", 10_200L)).retryAfterMs)

        val again = gate.decide(job("40%", 10_500L))
        assertEquals(MessageGate.Action.SHOW, again.action)
        assertEquals(0L, again.retryAfterMs)
    }

    @Test
    fun anIslandThatCannotFollowItsJobIsOutdated() {
        val gate = MessageGate()
        gate.decide(job("20%", 10_000L))
        gate.onShown("dl", null, 10_000L, packageName = "app", isLive = true)

        val refused = listOf(
            job("50%", 20_000L).copy(screenOn = false),
            job("50%", 20_000L).copy(locked = true),
            job("50%", 20_000L).copy(interruptive = true),
            job("50%", 20_000L).copy(islandAvailable = false),
            job("50%", 20_000L).copy(liveAllowed = false),
        )
        for (post in refused) {
            val decision = gate.decide(post)
            assertEquals(MessageGate.Action.LEAVE, decision.action)
            assertTrue(decision.reason, decision.outdated)
        }

        // The same state again: the island still tells the truth, even while the screen is off.
        assertFalse(gate.decide(job("20%", 21_000L).copy(screenOn = false)).outdated)
        // A message has no state that could pass.
        assertFalse(gate.decide(basePost(key = "chat", screenOn = false)).outdated)
    }

    @Test
    fun theNextUpdateBringsADroppedIslandBack() {
        val gate = MessageGate()
        gate.decide(job("20%", 10_000L))
        gate.onShown("dl", null, 10_000L, packageName = "app", isLive = true)
        assertEquals("live_duplicate", gate.decide(job("20%", 20_000L)).reason)

        gate.onIslandDropped("dl")
        assertTrue(gate.isActiveLive("dl"))
        assertEquals(MessageGate.Action.SHOW, gate.decide(job("20%", 21_000L)).action)
        gate.onIslandDropped("never seen")
    }

    @Test
    fun aJobThatStartsAgainAfterItsNotificationWasRemovedShowsAgain() {
        val gate = MessageGate()
        gate.decide(job("Uploading", 10_000L))
        gate.onShown("dl", null, 10_000L, packageName = "app", isLive = true)
        assertEquals("live_duplicate", gate.decide(job("Uploading", 12_000L)).reason)

        gate.onRemoved("dl", 13_000L)
        assertFalse(gate.isActiveLive("dl"))
        assertEquals(MessageGate.Action.SHOW, gate.decide(job("Uploading", 20_000L)).action)
    }

    @Test
    fun rule6SelfLowImportanceAndDnd() {
        val gate = MessageGate()
        assertEquals(MessageGate.Action.LEAVE, gate.decide(basePost(key = "self", fromSelf = true)).action)
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "low", importance = 2, channelChosen = false)).action,
        )
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "lowChosen", importance = 2, channelChosen = true)).action,
        )
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "unknownImp", importance = null)).action,
        )
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "dnd", dndBlocked = true, dndRuleChosen = false)).action,
        )
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "dndChosen", dndBlocked = true, dndRuleChosen = true)).action,
        )
    }

    @Test
    fun rule7SameTextNewTimeShowsAndDeletedMessageHolds() {
        val gate = MessageGate()
        val first = gate.decide(
            basePost(key = "chat", signature = "Ali\u0000OK", messageTime = 100_000L, postTime = 100_000L, now = 100_100L),
        )
        assertEquals(MessageGate.Action.SHOW, first.action)
        gate.onShown("chat", "g", 100_100L)

        // Same text, newer messageTime -> SHOW.
        val second = gate.decide(
            basePost(key = "chat", signature = "Ali\u0000OK", messageTime = 105_000L, postTime = 105_000L, now = 105_100L),
        )
        assertEquals(MessageGate.Action.SHOW, second.action)
        gate.onShown("chat", "g", 105_100L)

        // Deleted message reverts to older messageTime within 60s of island show -> HOLD.
        val deleted = gate.decide(
            basePost(key = "chat", signature = "Ali\u0000Earlier", messageTime = 100_000L, postTime = 106_000L, now = 106_100L),
        )
        assertEquals(MessageGate.Action.HOLD, deleted.action)
    }

    @Test
    fun rule7EditedMessageDoesNotOpenTheIslandButSecondMessageInTheSameSecondDoes() {
        val gate = MessageGate()
        val first = childPost(at = 100_000L, signature = "Ali\u0000Yarın gel")
        assertEquals(MessageGate.Action.SHOW, gate.receive(first))

        // Same time, same number of lines: the message was edited.
        val edited = first.copy(signature = "Ali\u0000Yarın gelme", postTime = 105_000L, now = 105_000L)
        assertEquals(MessageGate.Action.HOLD, gate.receive(edited))

        // Same time, one more line: a second message sent within the same second.
        val second = edited.copy(signature = "Ali\u0000Tamam", messageCount = 2, postTime = 106_000L, now = 106_000L)
        assertEquals(MessageGate.Action.SHOW, gate.receive(second))
    }

    @Test
    fun likeStampedWithTheTimeOfTheLikedMessageReachesTheIsland() {
        // Seen on a phone: Instagram posted "liked your message" 74 minutes after the message it is about.
        val liked = 1_000_000L
        val now = liked + 74 * 60_000L
        val like = basePost(
            key = "ig",
            signature = "Ali\u0000Liked your message",
            messageTime = liked,
            messageCount = 2,
            whenTime = liked,
            postTime = now,
            now = now,
        ).copy(lines = listOf(1, 2))
        assertEquals(MessageGate.Action.SHOW, MessageGate().decide(like).action)

        // The same like in a chat whose later message had an island a moment ago.
        val gate = MessageGate()
        val message = like.copy(
            signature = "Ali\u0000Good night",
            messageTime = now - 20_000L,
            whenTime = now - 20_000L,
            postTime = now - 20_000L,
            now = now - 20_000L,
            lines = listOf(1, 3),
        )
        assertEquals(MessageGate.Action.SHOW, gate.receive(message))
        assertEquals(MessageGate.Action.SHOW, gate.receive(like))
        // Sent again unchanged it is no news.
        assertNotEquals(MessageGate.Action.SHOW, gate.receive(like.copy(postTime = now + 5_000L, now = now + 5_000L)))
    }

    @Test
    fun earlierLineLeftAfterADeletionIsNoNews() {
        val gate = MessageGate()
        val first = basePost(key = "chat", signature = "Ali\u0000One").copy(lines = listOf(1))
        assertEquals(MessageGate.Action.SHOW, gate.receive(first))
        val second = first.copy(
            signature = "Ali\u0000Two",
            messageTime = 105_000L,
            messageCount = 2,
            postTime = 105_000L,
            now = 105_100L,
            lines = listOf(1, 2),
        )
        assertEquals(MessageGate.Action.SHOW, gate.receive(second))
        val deleted = first.copy(postTime = 106_000L, now = 106_100L)
        assertEquals(MessageGate.Action.HOLD, gate.receive(deleted))
    }

    @Test
    fun whatWasOnScreenWhenSystemUiStartedIsNoNews() {
        val gate = MessageGate()
        val chat = basePost(key = "chat", signature = "Ali\u0000Hi").copy(lines = listOf(1))
        gate.remember(chat.copy(now = 160_000L))
        // Another chat of the app got a message, so it sends this one again.
        assertEquals("not_new", gate.decide(chat.copy(postTime = 170_000L, now = 170_100L)).reason)
        val reply = chat.copy(
            signature = "Ali\u0000Are you there?",
            messageTime = 180_000L,
            messageCount = 2,
            postTime = 180_000L,
            now = 180_100L,
            lines = listOf(1, 2),
        )
        assertEquals(MessageGate.Action.SHOW, gate.receive(reply))
        // Reconnecting later does not overwrite what is known by then.
        gate.remember(chat.copy(now = 181_000L))
        assertNotEquals(MessageGate.Action.SHOW, gate.decide(reply.copy(postTime = 182_000L, now = 182_100L)).action)
    }

    @Test
    fun summaryOnScreenWhenSystemUiStartedStaysQuiet() {
        val gate = MessageGate()
        gate.remember(summaryPost(signature = "2 chats", at = 100_000L))
        val again = summaryPost(signature = "2 chats", at = 200_000L).copy(onlyAlertOnce = true)
        assertEquals("summary_only_alert_once", gate.decide(again).reason)
    }

    @Test
    fun rule7OnlyAlertOnceAndOnRemovedBehavior() {
        val gate = MessageGate()
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "ao", signature = "A\u00001", messageTime = 100_000L, now = 100_100L)).action,
        )
        gate.onShown("ao", "g", 100_100L)

        // Equal messageTime, different signature, onlyAlertOnce=true while active -> not new (HOLD).
        assertEquals(
            MessageGate.Action.HOLD,
            gate.decide(
                basePost(
                    key = "ao",
                    signature = "A\u00002",
                    messageTime = 100_000L,
                    onlyAlertOnce = true,
                    postTime = 101_000L,
                    now = 101_100L,
                ),
            ).action,
        )

        // Same scenario after onRemoved (inactive) -> SHOW.
        gate.onRemoved("ao")
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(
                basePost(
                    key = "ao",
                    signature = "A\u00003",
                    messageTime = 100_000L,
                    onlyAlertOnce = true,
                    postTime = 102_000L,
                    now = 102_100L,
                ),
            ).action,
        )
    }

    @Test
    fun rule7HourlyReminderWithSameTextShows() {
        val gate = MessageGate()
        val hour1 = 1_000_000L
        val first = gate.decide(
            basePost(key = "rem", signature = "Water\u0000Drink", messageTime = 0L, whenTime = hour1, postTime = hour1, now = hour1 + 100L),
        )
        assertEquals(MessageGate.Action.SHOW, first.action)
        gate.onShown("rem", null, hour1 + 100L)

        val hour2 = hour1 + 3_600_000L
        val second = gate.decide(
            basePost(key = "rem", signature = "Water\u0000Drink", messageTime = 0L, whenTime = hour2, postTime = hour2, now = hour2 + 100L),
        )
        assertEquals(MessageGate.Action.SHOW, second.action)
    }

    @Test
    fun rule7MessageReceivedWhileLockedDoesNotPopOnUnlockRepost() {
        val gate = MessageGate()
        val lockedDecision = gate.decide(
            basePost(key = "lk", signature = "Ali\u0000Hi", messageTime = 100_000L, postTime = 100_000L, now = 100_100L, locked = true),
        )
        assertEquals(MessageGate.Action.LEAVE, lockedDecision.action)

        // Unlocked 5 seconds later, app re-posts the same message.
        val unlockedRepost = gate.decide(
            basePost(key = "lk", signature = "Ali\u0000Hi", messageTime = 100_000L, postTime = 105_000L, now = 105_100L, locked = false),
        )
        assertEquals(MessageGate.Action.LEAVE, unlockedRepost.action)
    }

    @Test
    fun canHoldFalseNeverReturnsHold() {
        val gate = MessageGate()
        assertNotEquals(
            MessageGate.Action.HOLD,
            gate.decide(basePost(key = "sum", groupSummary = true, canHold = false)).action,
        )

        assertEquals(MessageGate.Action.SHOW, gate.decide(basePost(key = "m1", canHold = false)).action)
        gate.onShown("m1", "g", 100_500L)
        val repost = gate.decide(basePost(key = "m1", canHold = false, now = 102_000L, postTime = 102_000L))
        assertEquals(MessageGate.Action.LEAVE, repost.action)
    }

    @Test
    fun rule8FreshnessAndFutureTimestamps() {
        val gate = MessageGate()
        // postTime older than 8s -> LEAVE.
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(basePost(key = "oldPost", postTime = 100_000L, now = 108_001L)).action,
        )
        // Mail and messages delivered a few minutes late are still news.
        val fiveMinutesLate = 100_000L + 5 * 60_000L
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "late", messageTime = 100_000L, postTime = fiveMinutesLate, now = fiveMinutesLate)).action,
        )
        // An app that says "do not alert again" about a message older than 10 minutes means an old one.
        val tooLate = 100_000L + MessageGate.STALE_MESSAGE_MS + 1L
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(
                basePost(key = "oldMsg", messageTime = 100_000L, onlyAlertOnce = true, postTime = tooLate, now = tooLate),
            ).action,
        )
        // whenTime is used when the notification has no message time.
        assertEquals(
            MessageGate.Action.LEAVE,
            gate.decide(
                basePost(
                    key = "oldWhen",
                    messageTime = 0L,
                    whenTime = 100_000L,
                    onlyAlertOnce = true,
                    postTime = tooLate,
                    now = tooLate,
                ),
            ).action,
        )
        // One that alerts on its own pops up in HyperOS until it is a day old, so it gets the island as well.
        val day = 100_000L + MessageGate.STALE_WHEN_MS
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "lateMail", messageTime = 0L, postTime = day - 1L, now = day - 1L)).action,
        )
        assertEquals("stale_when", gate.decide(basePost(key = "dayOld", postTime = day, now = day)).reason)
        // Future messageTime is treated as fresh -> SHOW.
        assertEquals(
            MessageGate.Action.SHOW,
            gate.decide(basePost(key = "future", messageTime = 200_000L, postTime = 100_000L, now = 100_100L)).action,
        )
    }

    @Test
    fun appThatOnlySendsSummariesStillReachesTheIsland() {
        val gate = MessageGate()
        val held = gate.decide(summaryPost(signature = "2 new messages", at = 10_000L))
        assertEquals(MessageGate.Action.HOLD, held.action)
        assertTrue(held.scheduleFallback)
        assertTrue(gate.needsFallback("sum", "g", 10_000L))

        // Gone before the fallback runs.
        gate.onRemoved("sum")
        assertFalse(gate.needsFallback("sum", "g", 10_000L))
    }

    @Test
    fun summaryIsNotShownNextToItsOwnMessage() {
        val summaryFirst = MessageGate()
        summaryFirst.decide(summaryPost(signature = "1 message", at = 10_000L))
        assertEquals(MessageGate.Action.SHOW, summaryFirst.receive(childPost(at = 10_050L)))
        assertFalse(summaryFirst.needsFallback("sum", "g", 10_000L))

        val messageFirst = MessageGate()
        assertEquals(MessageGate.Action.SHOW, messageFirst.receive(childPost(at = 10_000L)))
        messageFirst.decide(summaryPost(signature = "1 message", at = 10_050L))
        assertFalse(messageFirst.needsFallback("sum", "g", 10_050L))
    }

    @Test
    fun readingOneChatDoesNotBringUpTheSummary() {
        val gate = MessageGate()
        gate.receive(childPost(key = "ali", at = 10_000L))
        gate.receive(childPost(key = "ayse", at = 10_010L))
        gate.decide(summaryPost(signature = "2 chats", at = 10_020L))

        // A minute later Ali's chat is read: his notification goes away and the summary is sent again.
        gate.onRemoved("ali")
        val updated = gate.decide(summaryPost(signature = "1 chat", at = 70_000L))
        assertEquals("no heads-up for reading a chat", MessageGate.Action.HOLD, updated.action)
        assertFalse(gate.needsFallback("sum", "g", 70_000L))
    }

    @Test
    fun summarySentRightBeforeTheLastChatGoesAwayStaysQuiet() {
        val gate = MessageGate()
        gate.receive(childPost(key = "ali", at = 10_000L))
        gate.decide(summaryPost(signature = "1 chat", at = 70_000L))
        gate.onRemoved("ali")
        assertFalse(gate.needsFallback("sum", "g", 70_000L))
    }

    @Test
    fun ownReplyFromTheShadeStaysQuiet() {
        val gate = MessageGate()
        gate.receive(childPost(at = 10_000L))
        val reply = childPost(at = 70_000L, signature = "Ali\u0000Tamam").copy(fromSelf = true)
        assertEquals(MessageGate.Action.LEAVE, gate.receive(reply))
        gate.decide(summaryPost(signature = "1 chat", at = 70_010L))
        assertFalse(gate.needsFallback("sum", "g", 70_010L))
    }

    @Test
    fun messageInAnotherChannelDoesNotBringUpTheSummary() {
        // The user did not choose the channel, so only noteChild is called for it.
        val gate = MessageGate()
        gate.noteChild("other", "g")
        gate.decide(summaryPost(signature = "1 chat", at = 10_000L))
        assertFalse(gate.needsFallback("sum", "g", 10_000L))
    }

    @Test
    fun messageKeptOffTheIslandIsStillAnnouncedByItsSummary() {
        // A keyword rule or an unchosen channel keeps the message off the island, and it cannot alert alone.
        val summaryFirst = MessageGate()
        summaryFirst.decide(summaryPost(signature = "2 chats", at = 10_000L))
        summaryFirst.noteChild("c1", "g")
        summaryFirst.noteUnshown("g", MessageGate.GROUP_ALERT_SUMMARY, 10_050L)
        assertTrue(summaryFirst.needsFallback("sum", "g", 10_000L))

        // Another message of the group reached the island: one alert is enough.
        summaryFirst.receive(childPost(key = "c2", at = 10_060L))
        assertFalse(summaryFirst.needsFallback("sum", "g", 10_000L))

        // It can alert on its own, so HyperOS shows its heads-up and the summary stays quiet.
        val alerting = MessageGate()
        alerting.noteChild("c1", "g")
        alerting.noteUnshown("g", MessageGate.GROUP_ALERT_ALL, 10_000L)
        alerting.decide(summaryPost(signature = "2 chats", at = 10_050L))
        assertFalse(alerting.needsFallback("sum", "g", 10_050L))
    }

    @Test
    fun oldMessagesDeliveredInBulkAreAnnouncedOnceThroughTheSummary() {
        // Telegram after an hour offline: the summary makes the sound, its messages cannot alert alone.
        val now = 4_000_000L
        val hourOld = now - 3_600_000L
        fun oldChild(key: String) = childPost(
            key = key,
            at = now,
            messageTime = hourOld,
            groupAlertBehavior = MessageGate.GROUP_ALERT_SUMMARY,
        )

        val summaryFirst = MessageGate()
        summaryFirst.decide(summaryPost(signature = "5 messages in 2 chats", at = now))
        assertEquals(MessageGate.Action.LEAVE, summaryFirst.receive(oldChild("ali")))
        assertEquals(MessageGate.Action.LEAVE, summaryFirst.receive(oldChild("ayse")))
        assertTrue(summaryFirst.needsFallback("sum", "g", now))

        val messagesFirst = MessageGate()
        messagesFirst.receive(oldChild("ali"))
        messagesFirst.decide(summaryPost(signature = "3 messages in 1 chat", at = now + 20L))
        assertTrue(messagesFirst.needsFallback("sum", "g", now + 20L))

        // A message that can alert on its own gets its own island.
        val alerting = MessageGate()
        alerting.receive(oldChild("ali").copy(groupAlertBehavior = MessageGate.GROUP_ALERT_ALL))
        alerting.decide(summaryPost(signature = "3 messages in 1 chat", at = now + 20L))
        assertFalse(alerting.needsFallback("sum", "g", now + 20L))
    }

    @Test
    fun memoryBoundsAreEnforced() {
        val gate = MessageGate()
        for (i in 0 until 320) {
            gate.decide(
                basePost(
                    key = "key-$i",
                    groupKey = "group-$i",
                    groupSummary = true,
                    now = 100_000L + i,
                ),
            )
            gate.noteChild("child-$i", "group-$i")
        }
        assertTrue("records=${gate.recordCount()}", gate.recordCount() <= MessageGate.MAX_RECORDS)
        assertTrue("groups=${gate.groupCount()}", gate.groupCount() <= MessageGate.MAX_GROUPS)
    }

    @Test
    fun systemUiRemoteInputRebuildDoesNotTriggerIslandOrSummaryFallback() {
        val gate = MessageGate()
        gate.receive(childPost(at = 10_000L, signature = "Ali\u0000Neredesin?"))

        // System UI rebuilds the notification with remoteInputSpinner / hideSmartReplies right after reply.
        val rebuilt = childPost(
            at = 15_000L,
            signature = "Ali\u0000Neredesin?",
        ).copy(remoteInputRebuilt = true)
        val decision = gate.decide(rebuilt)
        assertEquals(MessageGate.Action.LEAVE, decision.action)
        assertEquals("remote_input_rebuilt", decision.reason)

        // App also refreshes the notification with our own sent message (fromSelf=true).
        val appEcho = childPost(
            at = 15_500L,
            signature = "Ali\u0000Geliyorum",
        ).copy(fromSelf = true)
        assertEquals(MessageGate.Action.LEAVE, gate.decide(appEcho).action)

        // Matching group summary does not trigger a fallback island.
        val sum = gate.decide(summaryPost(signature = "1 chat", at = 15_600L).copy(remoteInputRebuilt = true))
        assertEquals(MessageGate.Action.HOLD, sum.action)
        assertFalse(sum.scheduleFallback)
    }

    @Test
    fun aChatThatOnlyNamesItsOwnUserIsReceived() {
        fun check(
            names: List<String?> = listOf("Gemini"),
            allFromSelf: Boolean = true,
            identity: Boolean = false,
            answered: Boolean = false,
            canReply: Boolean = false,
            quiet: Boolean = false,
        ) = NotificationReader.isNameOnlySelfChat(names, allFromSelf, identity, answered, canReply, quiet)

        assertTrue(check())
        // Somebody else is in the chat, or the app says who wrote it: the last line is our own reply.
        assertFalse(check(names = listOf("Ali", "Ben"), allFromSelf = false))
        assertFalse(check(identity = true))
        // Our reply comes back.
        assertFalse(check(answered = true))
        assertFalse(check(canReply = true))
        assertFalse(check(quiet = true))
        // No sender at all means the user of the phone.
        assertFalse(check(names = listOf(null)))
        assertFalse(check(names = listOf("Gemini", " ")))
        assertFalse(check(names = emptyList()))
    }

    @Test
    fun isSenderSelfRecognizesKeyUriAndDisplayNameMatches() {
        assertTrue(
            NotificationReader.isSenderSelf(
                senderKey = "u-self",
                senderUri = null,
                senderName = "Ben",
                selfKey = "u-self",
                selfUri = null,
                selfName = "Ben",
                selfDisplayName = null,
            ),
        )
        assertFalse(
            NotificationReader.isSenderSelf(
                senderKey = "u-other",
                senderUri = null,
                senderName = "Ben",
                selfKey = "u-self",
                selfUri = null,
                selfName = "Ben",
                selfDisplayName = null,
            ),
        )
        // Same display name, but only the sender has a key -> different person, must not be dropped.
        assertFalse(
            NotificationReader.isSenderSelf(
                senderKey = "u-sender",
                senderUri = null,
                senderName = "Ali",
                selfKey = null,
                selfUri = null,
                selfName = "Ali",
                selfDisplayName = "Ali",
            ),
        )
        // Same display name, but only self has a key -> different person.
        assertFalse(
            NotificationReader.isSenderSelf(
                senderKey = null,
                senderUri = null,
                senderName = "Ali",
                selfKey = "u-self",
                selfUri = null,
                selfName = "Ali",
                selfDisplayName = "Ali",
            ),
        )
        // Same display name, only one side has a URI -> different person.
        assertFalse(
            NotificationReader.isSenderSelf(
                senderKey = null,
                senderUri = "tel:+905551112233",
                senderName = "Ali",
                selfKey = null,
                selfUri = null,
                selfName = "Ali",
                selfDisplayName = "Ali",
            ),
        )
        // Name comparison applies only when neither side has a key or URI.
        assertTrue(
            NotificationReader.isSenderSelf(
                senderKey = null,
                senderUri = null,
                senderName = "You",
                selfKey = null,
                selfUri = null,
                selfName = "You",
                selfDisplayName = "You",
            ),
        )
        assertFalse(
            NotificationReader.isSenderSelf(
                senderKey = null,
                senderUri = null,
                senderName = "Ayşe",
                selfKey = null,
                selfUri = null,
                selfName = "You",
                selfDisplayName = "You",
            ),
        )
    }

    @Test
    fun islandUnavailableLeavesAndRecordsSoLaterRepostIsNotNew() {
        val gate = MessageGate()
        val seenWhileUnavailable = gate.decide(
            basePost(
                key = "chat1",
                signature = "Ali\u0000Merhaba",
                messageTime = 100_000L,
                postTime = 100_000L,
                now = 100_100L,
                islandAvailable = false,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, seenWhileUnavailable.action)
        assertEquals("island_unavailable", seenWhileUnavailable.reason)
        assertFalse(seenWhileUnavailable.scheduleFallback)
        assertFalse(seenWhileUnavailable.awaitSummary)

        // Later the island becomes available and the app reposts the same old message -> still LEAVE.
        val repost = gate.decide(
            basePost(
                key = "chat1",
                signature = "Ali\u0000Merhaba",
                messageTime = 100_000L,
                postTime = 105_000L,
                now = 105_100L,
                islandAvailable = true,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, repost.action)

        // A genuinely newer message after island becomes available -> SHOW.
        val fresh = gate.decide(
            basePost(
                key = "chat1",
                signature = "Ali\u0000Yeni",
                messageTime = 106_000L,
                postTime = 106_000L,
                now = 106_100L,
                islandAvailable = true,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, fresh.action)
    }

    @Test
    fun islandUnavailableNeverHoldsSummaryOrRestyleOrLive() {
        val gate = MessageGate()
        val summary = gate.decide(summaryPost(signature = "2 chats", at = 10_000L).copy(islandAvailable = false))
        assertEquals(MessageGate.Action.LEAVE, summary.action)
        assertFalse(summary.scheduleFallback)
        assertFalse(summary.awaitSummary)

        val restyle = gate.decide(
            basePost(key = "r1", kind = MessageGate.Kind.RESTYLE).copy(islandAvailable = false),
        )
        assertEquals(MessageGate.Action.LEAVE, restyle.action)

        val live = gate.decide(
            basePost(key = "l1", kind = MessageGate.Kind.LIVE, liveAllowed = true).copy(islandAvailable = false),
        )
        assertEquals(MessageGate.Action.LEAVE, live.action)
    }

    @Test
    fun terminalLiveResultShowsOnceEvenWhenLowImportanceOrSilent() {
        val gate = MessageGate()
        val pkg = "com.android.providers.downloads"
        val liveKey = "0|$pkg|1089|1:com.android.chrome|1000"
        val resultKey = "0|$pkg|1089|3:com.android.chrome:success|1000"

        // 1. Live download island is shown.
        val liveDec = gate.decide(
            basePost(
                key = liveKey,
                packageName = pkg,
                kind = MessageGate.Kind.LIVE,
                signature = "dosya.apk\u0000p=40\u0000f=false",
                postTime = 100_000L,
                now = 100_100L,
                importance = 2,
                flaggedSilent = true,
                liveAllowed = true,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, liveDec.action)
        gate.onShown(liveKey, null, 100_100L, packageName = pkg, isLive = true)

        // 2. Live notification removed, result arrives 3 seconds later on low-importance silent channel.
        gate.onRemoved(liveKey, now = 102_000L)
        val resultPost = basePost(
            key = resultKey,
            packageName = pkg,
            kind = MessageGate.Kind.MESSAGE,
            signature = "dosya.apk\u0000İndirme tamamlandı",
            postTime = 105_000L,
            now = 105_000L,
            importance = 2,
            flaggedSilent = true,
            terminalResult = true,
        )
        val res1 = gate.decide(resultPost)
        assertEquals(MessageGate.Action.SHOW, res1.action)
        assertEquals("live_result_show", res1.reason)
        assertTrue(res1.liveResult)
        gate.onShown(resultKey, null, 105_000L, packageName = pkg, isLive = false)

        // 3. Same result again while still in shade must not show a second time (HOLD when recent + canHold).
        val resDup = gate.decide(resultPost.copy(postTime = 106_000L, now = 106_000L))
        assertEquals(MessageGate.Action.HOLD, resDup.action)
        assertEquals("live_result_duplicate", resDup.reason)
        assertFalse(resDup.liveResult)

        // 4. Even if removed and reposted with same content, still duplicate without a new live job.
        gate.onRemoved(resultKey, now = 106_500L)
        val resDup2 = gate.decide(resultPost.copy(postTime = 107_000L, now = 107_000L))
        assertEquals(MessageGate.Action.LEAVE, resDup2.action)
        assertEquals("live_result_duplicate", resDup2.reason)
        assertFalse(resDup2.liveResult)
    }

    @Test
    fun terminalLiveResultShowsWhileAnotherLiveJobIsStillActiveAndRespects10sWindow() {
        val gate = MessageGate()
        val pkg = "com.android.providers.downloads"
        val liveKey1 = "0|$pkg|1089|1:appA|1000"
        val liveKey2 = "0|$pkg|1089|1:appB|1000"
        val failKey = "0|$pkg|1089|3:appA:failed|1000"

        gate.decide(
            basePost(key = liveKey1, packageName = pkg, kind = MessageGate.Kind.LIVE, liveAllowed = true, now = 10_000L),
        )
        gate.onShown(liveKey1, null, 10_000L, packageName = pkg, isLive = true)
        gate.decide(
            basePost(key = liveKey2, packageName = pkg, kind = MessageGate.Kind.LIVE, liveAllowed = true, now = 10_500L),
        )
        gate.onShown(liveKey2, null, 10_500L, packageName = pkg, isLive = true)

        // Job 1 fails while job 2 is still active -> SHOW.
        gate.onRemoved(liveKey1, now = 15_000L)
        val failDec = gate.decide(
            basePost(
                key = failKey,
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "a.bin\u0000İndirme başarısız",
                postTime = 15_100L,
                now = 15_100L,
                importance = 2,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, failDec.action)

        // Job 2 ends at 20_000L. At 31_000L (>10s later), a low-importance completion does not show.
        gate.onRemoved(liveKey2, now = 20_000L)
        val tooLate = gate.decide(
            basePost(
                key = "0|$pkg|1089|3:appB:success|1000",
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "b.bin\u0000İndirme tamamlandı",
                postTime = 31_000L,
                now = 31_000L,
                importance = 2,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, tooLate.action)
        assertEquals("low_importance", tooLate.reason)
    }

    @Test
    fun terminalLiveResultBlockedWhenNeverShownOrLockedOrScreenOff() {
        val gate = MessageGate()
        val pkg = "com.android.providers.downloads"
        val resultKey = "0|$pkg|1089|3:app:success|1000"

        // No live island was ever shown for this package.
        val neverShown = gate.decide(
            basePost(
                key = resultKey,
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "dosya.apk\u0000İndirme tamamlandı",
                postTime = 100_000L,
                now = 100_100L,
                importance = 2,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, neverShown.action)
        assertEquals("low_importance", neverShown.reason)

        // Now show a live island, then verify locked and screenOff still block the result.
        val liveKey = "0|$pkg|1089|1:app|1000"
        gate.decide(basePost(key = liveKey, packageName = pkg, kind = MessageGate.Kind.LIVE, liveAllowed = true, now = 110_000L))
        gate.onShown(liveKey, null, 110_000L, packageName = pkg, isLive = true)

        val locked = gate.decide(
            basePost(
                key = resultKey,
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "dosya.apk\u0000İndirme tamamlandı",
                postTime = 111_000L,
                now = 111_100L,
                importance = 2,
                locked = true,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, locked.action)
        assertEquals("locked", locked.reason)

        val screenOff = gate.decide(
            basePost(
                key = resultKey,
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "dosya.apk\u0000İndirme tamamlandı",
                postTime = 112_000L,
                now = 112_100L,
                importance = 2,
                screenOn = false,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, screenOff.action)
        assertEquals("screen_off", screenOff.reason)
    }

    @Test
    fun isJobResultRejectsChatsAndSummariesAndAcceptsDownloadResults() {
        assertFalse(
            MessageGate.isJobResult(
                isChat = true,
                isGroupSummary = false,
                kind = MessageGate.Kind.MESSAGE,
                title = "Ali",
                body = "maç bitti",
            ),
        )
        assertFalse(
            MessageGate.isJobResult(
                isChat = true,
                isGroupSummary = false,
                kind = MessageGate.Kind.MESSAGE,
                title = "Ali",
                body = "Tamamlandı",
            ),
        )
        assertFalse(
            MessageGate.isJobResult(
                isChat = false,
                isGroupSummary = true,
                kind = MessageGate.Kind.MESSAGE,
                title = "İndirilenler",
                body = "İndirme tamamlandı",
            ),
        )
        assertTrue(
            MessageGate.isJobResult(
                isChat = false,
                isGroupSummary = false,
                kind = MessageGate.Kind.MESSAGE,
                title = "dosya.apk",
                body = "İndirme tamamlandı",
            ),
        )
        assertTrue(
            MessageGate.isJobResult(
                isChat = false,
                isGroupSummary = false,
                kind = MessageGate.Kind.MESSAGE,
                title = "dosya.apk",
                body = "İndirme başarısız",
            ),
        )

        // Regular message decision never sets liveResult = true.
        val gate = MessageGate()
        val regular = gate.decide(basePost(key = "chat_normal", signature = "Ali\u0000maç bitti"))
        assertEquals(MessageGate.Action.SHOW, regular.action)
        assertFalse(regular.liveResult)
    }

    @Test
    fun staleResultInShadeNeverReshowsDuringNewDownloadOrAfterUnlock() {
        val gate = MessageGate()
        val pkg = "com.android.providers.downloads"
        val live1 = "0|$pkg|1089|1:appA|1000"
        val result1 = "0|$pkg|1089|3:appA:success|1000"
        val live2 = "0|$pkg|1089|1:appB|1000"
        val result2 = "0|$pkg|1089|3:appB:success|1000"

        // (a) First download finishes and its result stays in the shade.
        gate.decide(basePost(key = live1, packageName = pkg, kind = MessageGate.Kind.LIVE, liveAllowed = true, now = 10_000L))
        gate.onShown(live1, null, 10_000L, packageName = pkg, isLive = true)
        gate.onRemoved(live1, now = 12_000L)
        val firstResult = basePost(
            key = result1,
            packageName = pkg,
            kind = MessageGate.Kind.MESSAGE,
            signature = "a.apk\u0000İndirme tamamlandı",
            postTime = 12_100L,
            now = 12_100L,
            importance = 2,
            terminalResult = true,
        )
        val shown = gate.decide(firstResult)
        assertEquals(MessageGate.Action.SHOW, shown.action)
        assertTrue(shown.liveResult)
        gate.onShown(result1, null, 12_100L, packageName = pkg, isLive = false)

        // A new download starts (updates lastLiveShownAt) and DownloadNotifier reposts result1 5 times.
        gate.decide(basePost(key = live2, packageName = pkg, kind = MessageGate.Kind.LIVE, liveAllowed = true, now = 20_000L))
        gate.onShown(live2, null, 20_000L, packageName = pkg, isLive = true)
        for (i in 1..5) {
            val t = 20_000L + i * 1_000L
            val dup = gate.decide(firstResult.copy(postTime = t, now = t))
            assertNotEquals("Repost #$i must never SHOW", MessageGate.Action.SHOW, dup.action)
            assertEquals("live_result_duplicate", dup.reason)
            assertFalse(dup.liveResult)
        }

        // (c) Same key with updated text ("2 dosya indirildi") -> SHOW.
        val updatedSameKey = gate.decide(
            firstResult.copy(
                signature = "2 dosya indirildi\u0000İndirme tamamlandı",
                postTime = 26_000L,
                now = 26_000L,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, updatedSameKey.action)
        assertTrue(updatedSameKey.liveResult)

        // (d) Different key with new result -> SHOW.
        val otherKey = gate.decide(
            basePost(
                key = result2,
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "b.apk\u0000İndirme tamamlandı",
                postTime = 27_000L,
                now = 27_000L,
                importance = 2,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, otherKey.action)
        assertTrue(otherKey.liveResult)

        // (b) Result arrives while locked (never shown), then reposted unchanged after unlock while live2 is active -> LEAVE.
        val lockedKey = "0|$pkg|1089|3:appC:success|1000"
        val lockedPost = basePost(
            key = lockedKey,
            packageName = pkg,
            kind = MessageGate.Kind.MESSAGE,
            signature = "c.apk\u0000İndirme tamamlandı",
            postTime = 30_000L,
            now = 30_000L,
            locked = true,
            importance = 2,
            terminalResult = true,
        )
        assertEquals(MessageGate.Action.LEAVE, gate.decide(lockedPost).action)
        val afterUnlock = gate.decide(lockedPost.copy(locked = false, postTime = 32_000L, now = 32_000L))
        assertEquals(MessageGate.Action.LEAVE, afterUnlock.action)
        assertEquals("live_result_duplicate", afterUnlock.reason)
        assertFalse(afterUnlock.liveResult)
    }

    @Test
    fun activeLiveKeysStillClearedAfterRecordEviction() {
        val gate = MessageGate()
        val pkg = "com.android.providers.downloads"
        val liveKey = "0|$pkg|1089|1:appA|1000"

        gate.decide(basePost(key = liveKey, packageName = pkg, kind = MessageGate.Kind.LIVE, liveAllowed = true, now = 10_000L))
        gate.onShown(liveKey, null, 10_000L, packageName = pkg, isLive = true)

        // Push 300 unrelated records so liveKey is evicted from the 256-entry records map.
        for (i in 1..300) {
            val t = 11_000L + i * 10L
            gate.decide(basePost(key = "other_$i", signature = "u\u0000m$i", postTime = t, now = t))
        }

        // Remove the live notification; activeLiveKeys must be cleared despite record eviction.
        gate.onRemoved(liveKey, now = 20_000L)

        // After >10s, a low-importance completion must NOT be shown.
        val late = gate.decide(
            basePost(
                key = "0|$pkg|1089|3:appA:success|1000",
                packageName = pkg,
                kind = MessageGate.Kind.MESSAGE,
                signature = "late.apk\u0000İndirme tamamlandı",
                postTime = 31_000L,
                now = 31_000L,
                importance = 2,
                terminalResult = true,
            ),
        )
        assertEquals(MessageGate.Action.LEAVE, late.action)
        assertEquals("low_importance", late.reason)
    }

    @Test
    fun wallClockJumpBackwardDoesNotBlockNewMessageLiveUpdateOrSummaryFallback() {
        val gate = MessageGate()
        val wall0 = 1_700_000_000_000L
        val mono0 = 500_000L

        // Initial message and live job at wall0 / mono0.
        val msg1 = basePost(
            key = "chat_clock",
            signature = "Ali\u0000İlk",
            messageTime = 0L,
            whenTime = wall0,
            postTime = wall0,
            now = wall0,
        ).copy(mono = mono0)
        assertEquals(MessageGate.Action.SHOW, gate.decide(msg1).action)
        gate.onShown("chat_clock", null, now = wall0, mono = mono0)

        val live1 = basePost(
            key = "live_clock",
            packageName = "com.example.nav",
            kind = MessageGate.Kind.LIVE,
            signature = "Rota\u0000500m\u0000p=-1\u0000f=false",
            messageTime = 0L,
            whenTime = wall0,
            postTime = wall0,
            now = wall0,
            liveAllowed = true,
        ).copy(mono = mono0)
        assertEquals(MessageGate.Action.SHOW, gate.decide(live1).action)
        gate.onShown("live_clock", null, now = wall0, packageName = "com.example.nav", isLive = true, mono = mono0)

        // Hold a summary at wall0 / mono0.
        val summary = summaryPost(signature = "1 mesaj", at = wall0).copy(mono = mono0)
        val sumDec = gate.decide(summary)
        assertEquals(MessageGate.Action.HOLD, sumDec.action)
        assertTrue(sumDec.scheduleFallback)

        // Wall clock jumps backward by 1 hour while monotonic clock advances by 2 seconds.
        val wallBack = wall0 - 3_600_000L
        val monoNext = mono0 + 2_000L

        // 1) New message after backward wall clock jump still shows.
        val msg2 = basePost(
            key = "chat_clock",
            signature = "Ali\u0000İkinci",
            messageTime = 0L,
            whenTime = wallBack,
            postTime = wallBack,
            now = wallBack,
        ).copy(mono = monoNext)
        assertEquals(MessageGate.Action.SHOW, gate.decide(msg2).action)

        // 2) Live job update is not blocked by backward wall clock.
        val live2 = live1.copy(
            signature = "Rota\u0000300m\u0000p=-1\u0000f=false",
            whenTime = wallBack,
            postTime = wallBack,
            now = wallBack,
            mono = monoNext,
        )
        assertEquals(MessageGate.Action.SHOW, gate.decide(live2).action)

        // 3) Held summary fallback still fires using monotonic timestamps.
        assertTrue(gate.needsFallback(summary.key, summary.groupKey, heldAt = mono0))

        // 4) Notification stamped in the future relative to wallBack is not considered stale.
        val futureStamped = basePost(
            key = "chat_future",
            signature = "Ege\u0000Gelecek",
            messageTime = 0L,
            postTime = wall0,
            whenTime = wall0,
            now = wallBack,
        ).copy(mono = monoNext)
        assertEquals(MessageGate.Action.SHOW, gate.decide(futureStamped).action)
    }

    @Test
    fun wallClockJumpForwardDoesNotReshowSameMessage() {
        val gate = MessageGate()
        val wall0 = 1_700_000_000_000L
        val mono0 = 500_000L

        val first = basePost(
            key = "chat_fwd",
            signature = "Ali\u0000Aynı mesaj",
            messageTime = 0L,
            whenTime = wall0,
            postTime = wall0,
            now = wall0,
        ).copy(mono = mono0)
        assertEquals(MessageGate.Action.SHOW, gate.decide(first).action)
        gate.onShown("chat_fwd", null, now = wall0, mono = mono0)

        // Wall clock jumps forward by 1 hour, while only 5 seconds passed monotonically.
        val wallForward = wall0 + 3_600_000L
        val monoNext = mono0 + 5_000L
        val repost = first.copy(
            whenTime = wallForward,
            postTime = wallForward,
            now = wallForward,
            mono = monoNext,
        )
        val decision = gate.decide(repost)
        assertEquals(MessageGate.Action.HOLD, decision.action)
        assertEquals("not_new_recent_island", decision.reason)
    }

    @Test
    fun progresslessOngoingFinishShowsOnceAndDoesNotRepeatAsPlainMessage() {
        val gate = MessageGate()
        val pkg = "com.example.recorder"
        val key = "0|$pkg|510|null|1000"

        // Ongoing progressless live job starts.
        val start = basePost(
            key = key,
            packageName = pkg,
            kind = MessageGate.Kind.LIVE,
            signature = "Ses kaydı\u0000Kayıt sürüyor\u0000p=-1\u0000f=false",
            postTime = 10_000L,
            now = 10_000L,
            liveAllowed = true,
        ).copy(contentSignature = "Ses kaydı\u0000Kayıt sürüyor")
        assertEquals(MessageGate.Action.SHOW, gate.decide(start).action)
        gate.onShown(key, null, now = 10_000L, packageName = pkg, isLive = true)
        assertTrue(gate.isActiveLive(key))

        // Same key finishes (ongoing cleared) -> liveFinished=true shows once in the live slot.
        val finish = basePost(
            key = key,
            packageName = pkg,
            kind = MessageGate.Kind.LIVE,
            signature = "Ses kaydı\u0000Kayıt tamamlandı\u0000p=-1\u0000f=true",
            postTime = 12_000L,
            now = 12_000L,
            liveAllowed = true,
            liveFinished = true,
        ).copy(contentSignature = "Ses kaydı\u0000Kayıt tamamlandı")
        assertEquals(MessageGate.Action.SHOW, gate.decide(finish).action)
        gate.onShown(key, null, now = 12_000L, packageName = pkg, isLive = true, liveFinished = true)
        assertFalse(gate.isActiveLive(key))

        // Same finished notification reposted as plain MESSAGE must NOT show a second time.
        val repostPlain = basePost(
            key = key,
            packageName = pkg,
            kind = MessageGate.Kind.MESSAGE,
            signature = "Ses kaydı\u0000Kayıt tamamlandı",
            postTime = 14_000L,
            now = 14_000L,
            importance = 2,
            terminalResult = true,
        )
        val dup = gate.decide(repostPlain)
        assertNotEquals(MessageGate.Action.SHOW, dup.action)
    }

    @Test
    fun isJobResultRejectsRemoteInputAndNonJobCategories() {
        assertFalse(
            MessageGate.isJobResult(
                isChat = false,
                isGroupSummary = false,
                kind = MessageGate.Kind.MESSAGE,
                title = "Bildirim",
                body = "İndirme tamamlandı",
                hasRemoteInput = true,
                category = null,
            ),
        )
        for (cat in listOf("msg", "email", "social", "event", "reminder", "promo", "recommendation", "call", "alarm")) {
            assertFalse(
                "Category $cat must not be treated as a job result",
                MessageGate.isJobResult(
                    isChat = false,
                    isGroupSummary = false,
                    kind = MessageGate.Kind.MESSAGE,
                    title = "Bildirim",
                    body = "Tamamlandı",
                    hasRemoteInput = false,
                    category = cat,
                ),
            )
        }
        assertTrue(
            MessageGate.isJobResult(
                isChat = false,
                isGroupSummary = false,
                kind = MessageGate.Kind.MESSAGE,
                title = "dosya.apk",
                body = "İndirme tamamlandı",
                hasRemoteInput = false,
                category = "progress",
            ),
        )
    }

    @Test
    fun completedDownloadAfterShownLiveIslandMarksLiveResultForBothCardModes() {
        for (opensForNews in listOf(false, true)) {
            val gate = MessageGate()
            val pkg = "org.mozilla.firefox"
            val progressKey = "0|$pkg|530|null|1000"
            val resultKey = "0|$pkg|531|null|1000"

            // Step 1: Progress island is shown for the package.
            val progress = basePost(
                key = progressKey,
                packageName = pkg,
                kind = if (opensForNews) MessageGate.Kind.RESTYLE else MessageGate.Kind.LIVE,
                signature = "dosya.zip\u000040%\u0000p=40\u0000f=false",
                postTime = 10_000L,
                now = 10_000L,
                liveAllowed = true,
            ).copy(opensForNews = opensForNews)
            assertEquals(MessageGate.Action.SHOW, gate.decide(progress).action)
            gate.onShown(progressKey, null, now = 10_000L, packageName = pkg, isLive = true)

            // Step 2: Progress notification is cancelled and a separate "Download completed" notification arrives.
            gate.onRemoved(progressKey, now = 12_000L)
            val result = basePost(
                key = resultKey,
                packageName = pkg,
                kind = if (opensForNews) MessageGate.Kind.RESTYLE else MessageGate.Kind.MESSAGE,
                signature = "dosya.zip\u0000Download completed",
                postTime = 12_500L,
                now = 12_500L,
                importance = 3,
                terminalResult = true,
            ).copy(opensForNews = opensForNews)
            val decision = gate.decide(result)
            assertEquals("opensForNews=$opensForNews", MessageGate.Action.SHOW, decision.action)
            assertTrue("opensForNews=$opensForNews must mark liveResult=true", decision.liveResult)
        }
    }

    @Test
    fun standaloneDownloadResultWithoutPriorLiveIslandDoesNotMarkLiveResult() {
        for (opensForNews in listOf(false, true)) {
            val gate = MessageGate()
            val pkg = "org.mozilla.firefox"
            val result = basePost(
                key = "0|$pkg|532|null|1000",
                packageName = pkg,
                kind = if (opensForNews) MessageGate.Kind.RESTYLE else MessageGate.Kind.MESSAGE,
                signature = "tek.zip\u0000Download completed",
                postTime = 20_000L,
                now = 20_000L,
                importance = 3,
                terminalResult = true,
            ).copy(opensForNews = opensForNews)
            val decision = gate.decide(result)
            assertEquals("opensForNews=$opensForNews", MessageGate.Action.SHOW, decision.action)
            assertFalse("opensForNews=$opensForNews without prior live island must keep liveResult=false", decision.liveResult)
        }
    }

    @Test
    fun messageModeNotNewDecisionsMarkRepeatedWhileGenuineSecondOkStaysNotRepeated() {
        val gate = MessageGate()
        val first = basePost(
            key = "0|com.example.msg|1|null|1000",
            packageName = "com.example.msg",
            kind = MessageGate.Kind.MESSAGE,
            signature = "Ali\u0000ok",
            messageTime = 0L,
            postTime = 100_000L,
            now = 100_100L,
        )
        val firstDec = gate.decide(first)
        assertEquals(MessageGate.Action.SHOW, firstDec.action)
        assertFalse(firstDec.repeated)
        gate.onShown(first.key, first.groupKey, now = 100_100L)

        // Repost 5s later with same signature -> HOLD not_new_recent_island with repeated=true.
        val repeatHold = gate.decide(first.copy(postTime = 105_000L, now = 105_100L))
        assertEquals(MessageGate.Action.HOLD, repeatHold.action)
        assertEquals("not_new_recent_island", repeatHold.reason)
        assertTrue(repeatHold.repeated)

        // Repost with canHold=false -> LEAVE not_new with repeated=true.
        val repeatLeave = gate.decide(first.copy(postTime = 106_000L, now = 106_100L, canHold = false))
        assertEquals(MessageGate.Action.LEAVE, repeatLeave.action)
        assertEquals("not_new", repeatLeave.reason)
        assertTrue(repeatLeave.repeated)

        // Genuine second "ok" after the 60s dedup window -> SHOW with repeated=false.
        val genuineSecondAfterWindow = gate.decide(
            first.copy(
                postTime = 170_000L,
                now = 170_100L,
            ),
        )
        assertEquals(MessageGate.Action.SHOW, genuineSecondAfterWindow.action)
        assertFalse(genuineSecondAfterWindow.repeated)

        // Genuine second "ok" with messageTime advancing -> SHOW with repeated=false.
        val timedFirst = first.copy(key = "0|com.example.msg|2|null|1000", messageTime = 100_000L)
        assertEquals(MessageGate.Action.SHOW, gate.decide(timedFirst).action)
        gate.onShown(timedFirst.key, timedFirst.groupKey, now = 100_100L)
        assertTrue(gate.decide(timedFirst.copy(postTime = 105_000L, now = 105_100L)).repeated)
        val timedSecond = gate.decide(timedFirst.copy(messageTime = 110_000L, postTime = 110_000L, now = 110_100L))
        assertEquals(MessageGate.Action.SHOW, timedSecond.action)
        assertFalse(timedSecond.repeated)
    }
}
