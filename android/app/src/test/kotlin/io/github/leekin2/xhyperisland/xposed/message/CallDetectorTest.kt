package io.github.leekin2.xhyperisland.xposed.message

import android.app.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallDetectorTest {

    private val now = 1_767_000_000_000L

    private fun baseCallStyleInput(
        packageName: String = "com.whatsapp",
        callType: Int? = CallDetector.CALL_TYPE_ONGOING,
        hasFullScreenIntent: Boolean = false,
        hasAnswerIntent: Boolean = false,
        hasDeclineIntent: Boolean = false,
        hasHangUpIntent: Boolean = true,
        isGroupSummary: Boolean = false,
        isOngoing: Boolean = true,
        isForegroundService: Boolean = true,
        hasOwnFocusParam: Boolean = false,
        isPromotedOngoing: Boolean = false,
        usesChronometer: Boolean = true,
        whenTime: Long = now - 25_000L,
        callPersonName: String? = "Ayşe",
        title: String? = "Ayşe",
        text: String? = "Ongoing voice call",
        subText: String? = null,
        actions: List<CallDetector.CallActionInput> = listOf(
            CallDetector.CallActionInput(index = 0, title = "Hang up", hasRemoteInput = false, isHangUpMatch = true),
        ),
        defaultDialerPackage: String? = "com.google.android.dialer",
    ) = CallDetector.CallInput(
        packageName = packageName,
        notificationId = 23,
        category = Notification.CATEGORY_CALL,
        template = "android.app.Notification\$CallStyle",
        callType = callType,
        hasFullScreenIntent = hasFullScreenIntent,
        hasAnswerIntent = hasAnswerIntent,
        hasDeclineIntent = hasDeclineIntent,
        hasHangUpIntent = hasHangUpIntent,
        isGroupSummary = isGroupSummary,
        isOngoing = isOngoing,
        isForegroundService = isForegroundService,
        hasOwnFocusParam = hasOwnFocusParam,
        isPromotedOngoing = isPromotedOngoing,
        usesChronometer = usesChronometer,
        whenTime = whenTime,
        nowWallClock = now,
        callPersonName = callPersonName,
        title = title,
        text = text,
        subText = subText,
        actions = actions,
        defaultDialerPackage = defaultDialerPackage,
        fallbackOngoingStatus = "Aramada",
    )

    @Test
    fun incomingScreeningAndFullScreenCallsStayInterruptive() {
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(callType = CallDetector.CALL_TYPE_INCOMING)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(callType = CallDetector.CALL_TYPE_SCREENING)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(hasFullScreenIntent = true)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(hasAnswerIntent = true)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(hasDeclineIntent = true)),
        )
    }

    @Test
    fun whatsappOngoingCallWithChronometerUsesAppWhenAndHangUp() {
        val startedAt = now - 42_000L
        val verdict = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = startedAt),
        ) as CallDetector.CallVerdict.Ongoing

        assertEquals("Ayşe", verdict.caller)
        assertEquals("Ongoing voice call", verdict.statusText)
        assertEquals(startedAt, verdict.timerWhen)
        assertEquals(now, verdict.timerSystemCurrent)
        assertTrue(verdict.hangUpFromExtra)
        assertEquals(0, verdict.hangUpActionIndex)
        assertNull(verdict.muteActionIndex)
        assertFalse(verdict.isTelegram)
    }

    @Test
    fun outgoingCallWithoutChronometerNeverInventsTimer() {
        val verdict = CallDetector.classify(
            baseCallStyleInput(
                usesChronometer = false,
                whenTime = now - 5_000L,
                text = "Çalıyor...",
            ),
        ) as CallDetector.CallVerdict.Ongoing

        assertEquals("Ayşe", verdict.caller)
        assertEquals("Çalıyor...", verdict.statusText)
        assertNull(verdict.timerWhen)
        assertNull(verdict.timerSystemCurrent)
    }

    @Test
    fun callStyleWithZeroStaleSecondsOrFutureWhenNeverInventsTimer() {
        val zeroWhen = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = 0L, text = "Bağlanıyor"),
        ) as CallDetector.CallVerdict.Ongoing
        assertNull(zeroWhen.timerWhen)
        assertEquals("Bağlanıyor", zeroWhen.statusText)

        val secondsInsteadOfMillis = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = 1_767_000_000L, text = "Bağlanıyor"),
        ) as CallDetector.CallVerdict.Ongoing
        assertNull(secondsInsteadOfMillis.timerWhen)

        val elapsedRealtimeLike = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = 450_000L, text = "Bağlanıyor"),
        ) as CallDetector.CallVerdict.Ongoing
        assertNull(elapsedRealtimeLike.timerWhen)

        val olderThan24h = CallDetector.classify(
            baseCallStyleInput(
                usesChronometer = true,
                whenTime = now - CallDetector.MAX_PAST_AGE_MS - 60_000L,
                text = "Bağlanıyor",
            ),
        ) as CallDetector.CallVerdict.Ongoing
        assertNull(olderThan24h.timerWhen)

        val farFuture = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = now + 2 * 60_000L, text = "Bağlanıyor"),
        ) as CallDetector.CallVerdict.Ongoing
        assertNull(farFuture.timerWhen)

        val withinBoundsPast = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = now - 23 * 60 * 60_000L),
        ) as CallDetector.CallVerdict.Ongoing
        assertEquals(now - 23 * 60 * 60_000L, withinBoundsPast.timerWhen)

        val withinBoundsFuture = CallDetector.classify(
            baseCallStyleInput(usesChronometer = true, whenTime = now + 30_000L),
        ) as CallDetector.CallVerdict.Ongoing
        assertEquals(now + 30_000L, withinBoundsFuture.timerWhen)
    }

    @Test
    fun callStyleWithoutHangUpExtraProducesNoHangUpAndNoAmbiguousMute() {
        val verdict = CallDetector.classify(
            baseCallStyleInput(
                hasHangUpIntent = false,
                actions = listOf(
                    CallDetector.CallActionInput(
                        index = 0,
                        title = "Speaker",
                        hasRemoteInput = false,
                        isHangUpMatch = false,
                        intentAction = "com.example.SPEAKER",
                    ),
                ),
            ),
        ) as CallDetector.CallVerdict.Ongoing

        assertFalse(verdict.hangUpFromExtra)
        assertNull(verdict.hangUpActionIndex)
        assertNull(verdict.muteActionIndex)
    }

    @Test
    fun callStyleRecognizesVerifiedMuteActionOnly() {
        val verdict = CallDetector.classify(
            baseCallStyleInput(
                actions = listOf(
                    CallDetector.CallActionInput(
                        index = 0,
                        title = "Hang up",
                        hasRemoteInput = false,
                        isHangUpMatch = true,
                        intentAction = "com.whatsapp.calling.hangup_call",
                    ),
                    CallDetector.CallActionInput(
                        index = 1,
                        title = "Mute",
                        hasRemoteInput = false,
                        isHangUpMatch = false,
                        intentAction = "com.whatsapp.calling.toggle_mic",
                    ),
                ),
            ),
        ) as CallDetector.CallVerdict.Ongoing

        assertEquals(0, verdict.hangUpActionIndex)
        assertEquals(1, verdict.muteActionIndex)
    }

    @Test
    fun telegramOngoingCallRequiresVerifiedEndCallAndNeverInventsTimer() {
        val tgInput = CallDetector.CallInput(
            packageName = CallDetector.TELEGRAM_PACKAGE,
            notificationId = CallDetector.TELEGRAM_ONGOING_CALL_ID,
            category = null,
            template = null,
            callType = null,
            hasFullScreenIntent = false,
            hasAnswerIntent = false,
            hasDeclineIntent = false,
            hasHangUpIntent = false,
            isGroupSummary = false,
            isOngoing = true,
            isForegroundService = true,
            hasOwnFocusParam = false,
            isPromotedOngoing = false,
            usesChronometer = false,
            whenTime = 0L,
            nowWallClock = now,
            callPersonName = null,
            title = "Telegram call",
            text = "Deniz",
            subText = null,
            actions = listOf(
                CallDetector.CallActionInput(index = 0, title = "End call", hasRemoteInput = false),
            ),
            telegramEndCallProbe = CallDetector.ActionIntentProbe.Resolved("org.telegram.messenger.END_CALL"),
            fallbackOngoingStatus = "Aramada",
        )

        val verdict = CallDetector.classify(tgInput) as CallDetector.CallVerdict.Ongoing
        assertEquals("Deniz", verdict.caller)
        assertEquals("Aramada", verdict.statusText)
        assertNull(verdict.timerWhen)
        assertNull(verdict.timerSystemCurrent)
        assertFalse(verdict.hangUpFromExtra)
        assertEquals(0, verdict.hangUpActionIndex)
        assertNull(verdict.muteActionIndex)
        assertTrue(verdict.isTelegram)
    }

    @Test
    fun telegramUnverifiedProbeReturnsUnverifiedAndBlocksIsland() {
        val tgInput = CallDetector.CallInput(
            packageName = CallDetector.TELEGRAM_PACKAGE,
            notificationId = CallDetector.TELEGRAM_ONGOING_CALL_ID,
            category = null,
            template = null,
            callType = null,
            hasFullScreenIntent = false,
            hasAnswerIntent = false,
            hasDeclineIntent = false,
            hasHangUpIntent = false,
            isGroupSummary = false,
            isOngoing = true,
            isForegroundService = true,
            hasOwnFocusParam = false,
            isPromotedOngoing = false,
            usesChronometer = false,
            whenTime = 0L,
            nowWallClock = now,
            callPersonName = null,
            title = "Telegram call",
            text = "Deniz",
            subText = null,
            actions = listOf(
                CallDetector.CallActionInput(index = 0, title = "End call", hasRemoteInput = false),
            ),
            telegramEndCallProbe = CallDetector.ActionIntentProbe.Unverified,
            fallbackOngoingStatus = "Aramada",
        )

        assertEquals(CallDetector.CallVerdict.UnverifiedTelegram, CallDetector.classify(tgInput))
    }

    @Test
    fun telegramPlaceholderOrMismatchedActionIsNotCall() {
        val placeholder = CallDetector.CallInput(
            packageName = CallDetector.TELEGRAM_PACKAGE,
            notificationId = CallDetector.TELEGRAM_ONGOING_CALL_ID,
            category = null,
            template = null,
            callType = null,
            hasFullScreenIntent = false,
            hasAnswerIntent = false,
            hasDeclineIntent = false,
            hasHangUpIntent = false,
            isGroupSummary = false,
            isOngoing = true,
            isForegroundService = true,
            hasOwnFocusParam = false,
            isPromotedOngoing = false,
            usesChronometer = false,
            whenTime = 0L,
            nowWallClock = now,
            callPersonName = null,
            title = "Telegram call",
            text = "",
            subText = null,
            actions = emptyList(),
            telegramEndCallProbe = null,
            fallbackOngoingStatus = "Aramada",
        )
        assertEquals(CallDetector.CallVerdict.TelegramPlaceholder, CallDetector.classify(placeholder))

        val textOnlyPlaceholder = placeholder.copy(text = "Connecting...", actions = emptyList())
        assertEquals(CallDetector.CallVerdict.TelegramPlaceholder, CallDetector.classify(textOnlyPlaceholder))

        val twoButtonVariant = placeholder.copy(
            text = "Deniz",
            actions = listOf(
                CallDetector.CallActionInput(index = 0, title = "End", hasRemoteInput = false),
                CallDetector.CallActionInput(index = 1, title = "Speaker", hasRemoteInput = false),
            ),
        )
        assertEquals(CallDetector.CallVerdict.TelegramPlaceholder, CallDetector.classify(twoButtonVariant))

        val wrongAction = placeholder.copy(
            text = "Deniz",
            actions = listOf(CallDetector.CallActionInput(index = 0, title = "Open", hasRemoteInput = false)),
            telegramEndCallProbe = CallDetector.ActionIntentProbe.Resolved("org.telegram.messenger.OPEN"),
        )
        assertEquals(CallDetector.CallVerdict.TelegramPlaceholder, CallDetector.classify(wrongAction))
    }

    @Test
    fun systemDialersPromotedAndOwnFocusAreExcluded() {
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(packageName = "com.android.incallui")),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(packageName = "com.os.callservice")),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(
                baseCallStyleInput(packageName = "com.custom.dialer", defaultDialerPackage = "com.custom.dialer"),
            ),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(isPromotedOngoing = true)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(hasOwnFocusParam = true)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(isGroupSummary = true)),
        )
        assertEquals(
            CallDetector.CallVerdict.IncomingOrInterruptive,
            CallDetector.classify(baseCallStyleInput(isOngoing = false, isForegroundService = false)),
        )
    }
}
