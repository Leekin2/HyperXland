package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.GenericProgressHook
import io.github.leekin2.xhyperisland.xposed.reply.ChatIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentMessageHistoryTest {

    private fun mediaLabel(kind: MediaKind): String = when (kind) {
        MediaKind.PHOTO -> "Fotoğraf"
        MediaKind.VIDEO -> "Video"
        MediaKind.VOICE -> "Sesli mesaj"
        MediaKind.FILE -> "Dosya"
    }

    @Test
    fun messagingStyleTakesOnlyUnreadMessagesAfterLastSelfMessage() {
        val history = RecentMessageHistory()
        val input = NotificationText(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            title = "Ali",
            chat = listOf(
                ChatLine(sender = "Ali", text = "Eski 1", time = 100L, fromSelf = false),
                ChatLine(sender = "Ben", text = "Tamam", time = 200L, fromSelf = true),
                ChatLine(sender = "Ali", text = "Yeni 1", time = 300L, fromSelf = false),
                ChatLine(sender = "Ali", text = "Yeni 2", time = 400L, fromSelf = false),
                ChatLine(sender = "Ali", text = "Yeni 3", time = 500L, fromSelf = false),
                ChatLine(sender = "Ali", text = "Yeni 4", time = 600L, fromSelf = false),
            ),
        )
        val content = MessageText.resolve(input, ::mediaLabel)!!
        val snap = history.record(
            key = "0|com.whatsapp|101|null|1000",
            packageName = "com.whatsapp",
            identity = ChatIdentity("chat_ali", "Ali"),
            input = input,
            content = content,
            mediaLabel = ::mediaLabel,
        )

        assertEquals(listOf("Yeni 2", "Yeni 3", "Yeni 4"), snap.cardLines)
        assertEquals(listOf("Yeni 1", "Yeni 2", "Yeni 3", "Yeni 4"), snap.boxLines)
    }

    @Test
    fun messagingStyleEditRepeatAndDeleteStayExact() {
        val history = RecentMessageHistory()
        val key = "0|com.whatsapp|101|null|1000"
        val id = ChatIdentity("chat_ali", "Ali")

        fun post(lines: List<ChatLine>): RecentMessageHistory.Snapshot {
            val input = NotificationText(
                packageName = "com.whatsapp",
                appLabel = "WhatsApp",
                title = "Ali",
                chat = lines,
            )
            val content = MessageText.resolve(input, ::mediaLabel)!!
            return history.record(key, "com.whatsapp", id, input, content, ::mediaLabel)
        }

        val s1 = post(listOf(ChatLine("Ali", "Selam", time = 100L), ChatLine("Ali", "Naber", time = 200L)))
        assertEquals(listOf("Selam", "Naber"), s1.cardLines)

        // Repeat of exact same list produces no duplicate line.
        val sRepeat = post(listOf(ChatLine("Ali", "Selam", time = 100L), ChatLine("Ali", "Naber", time = 200L)))
        assertEquals(listOf("Selam", "Naber"), sRepeat.cardLines)

        // Edit replaces text in place rather than adding a third line.
        val sEdit = post(listOf(ChatLine("Ali", "Selam", time = 100L), ChatLine("Ali", "Nasılsın?", time = 200L)))
        assertEquals(listOf("Selam", "Nasılsın?"), sEdit.cardLines)

        // Deleted message disappears from the list.
        val sDelete = post(listOf(ChatLine("Ali", "Selam", time = 100L)))
        assertEquals(listOf("Selam"), sDelete.cardLines)

        // Reply from self clears unread lines.
        val sSelf = post(
            listOf(
                ChatLine("Ali", "Selam", time = 100L),
                ChatLine("Ben", "İyiyim", time = 300L, fromSelf = true),
            ),
        )
        assertTrue(sSelf.cardLines.isEmpty())
        assertTrue(sSelf.boxLines.isEmpty())
    }

    @Test
    fun singleLineBufferAccumulatesDeduplicatesEditsAndShrinksOnDelete() {
        val history = RecentMessageHistory()
        val key = "0|com.tencent.mm|401|null|1000"
        val id = ChatIdentity(null, "Ece")

        fun post(rawText: String, time: Long): RecentMessageHistory.Snapshot {
            val input = NotificationText(
                packageName = "com.tencent.mm",
                appLabel = "WeChat",
                title = "Ece",
                text = rawText,
            )
            val content = MessageText.resolve(input, ::mediaLabel)!!.copy(time = time)
            return history.record(key, "com.tencent.mm", id, input, content, ::mediaLabel)
        }

        assertEquals(listOf("Bir"), post("Bir", 100L).boxLines)
        // Repeat of same message does not duplicate.
        assertEquals(listOf("Bir"), post("Bir", 100L).boxLines)
        assertEquals(listOf("Bir", "İki"), post("[2条]İki", 200L).boxLines)
        // Edit with same non-zero timestamp updates in place.
        assertEquals(listOf("Bir", "İki (düzenlendi)"), post("[2条]İki (düzenlendi)", 200L).boxLines)
        assertEquals(listOf("Bir", "İki (düzenlendi)", "Üç"), post("[3条]Üç", 300L).boxLines)
        assertEquals(listOf("Bir", "İki (düzenlendi)", "Üç", "Dört"), post("[4条]Dört", 400L).boxLines)
        val five = post("[5条]Beş", 500L)
        assertEquals(listOf("Üç", "Dört", "Beş"), five.cardLines)
        assertEquals(listOf("Bir", "İki (düzenlendi)", "Üç", "Dört", "Beş"), five.boxLines)

        // 6th message drops the oldest (caps at 5 for box, 3 for card).
        val six = post("[6条]Altı", 600L)
        assertEquals(listOf("Dört", "Beş", "Altı"), six.cardLines)
        assertEquals(listOf("İki (düzenlendi)", "Üç", "Dört", "Beş", "Altı"), six.boxLines)

        // Counter drop (message recalled/deleted) shrinks list instead of growing.
        val shrunk = post("[2条]Beş", 650L)
        assertEquals(2, shrunk.boxLines.size)

        // Explicit removal clears the buffer.
        history.remove(key)
        assertEquals(0, history.size())
    }

    @Test
    fun singleNotificationSharedByTwoChatsNeverMixesMessages() {
        val history = RecentMessageHistory()
        val sharedKey = "0|com.tencent.mm|401|null|1000"

        val inputA1 = NotificationText("com.tencent.mm", "WeChat", title = "Deniz", text = "Deniz 1")
        val cA1 = MessageText.resolve(inputA1, ::mediaLabel)!!
        history.record(sharedKey, "com.tencent.mm", ChatIdentity(null, "Deniz"), inputA1, cA1, ::mediaLabel)

        val inputA2 = NotificationText("com.tencent.mm", "WeChat", title = "Deniz", text = "[2条]Deniz 2")
        val cA2 = MessageText.resolve(inputA2, ::mediaLabel)!!
        val snapA = history.record(sharedKey, "com.tencent.mm", ChatIdentity(null, "Deniz"), inputA2, cA2, ::mediaLabel)
        assertEquals(listOf("Deniz 1", "Deniz 2"), snapA.boxLines)

        // Another person takes over the same notification key -> must start clean, never show Deniz's lines.
        val inputB = NotificationText("com.tencent.mm", "WeChat", title = "Kuzey", text = "Kuzey 1")
        val cB = MessageText.resolve(inputB, ::mediaLabel)!!
        val snapB = history.record(sharedKey, "com.tencent.mm", ChatIdentity(null, "Kuzey"), inputB, cB, ::mediaLabel)
        assertEquals(listOf("Kuzey 1"), snapB.boxLines)
        assertEquals(listOf("Kuzey 1"), snapB.cardLines)
    }

    @Test
    fun ambiguousChatIdentityFallsBackToLatestMessageOnly() {
        val history = RecentMessageHistory()
        val key = "0|com.example.chat|1|null|1000"

        val m1 = NotificationText("com.example.chat", "Sohbet", title = "Sohbet", text = "İlk mesaj")
        val c1 = MessageText.resolve(m1, ::mediaLabel)!!
        val s1 = history.record(key, "com.example.chat", ChatIdentity(null, "Sohbet"), m1, c1, ::mediaLabel)
        assertEquals(listOf("İlk mesaj"), s1.boxLines)

        val m2 = NotificationText("com.example.chat", "Sohbet", title = "Sohbet", text = "İkinci mesaj")
        val c2 = MessageText.resolve(m2, ::mediaLabel)!!
        val s2 = history.record(key, "com.example.chat", ChatIdentity(null, "Sohbet"), m2, c2, ::mediaLabel)
        assertEquals(listOf("İkinci mesaj"), s2.boxLines)
        assertEquals(0, history.size())
    }

    @Test
    fun groupChatShowsSenderOnceForConsecutiveMessagesAndPreservesEmojiAndHtmlEscaping() {
        val history = RecentMessageHistory()
        val input = NotificationText(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            title = "Aile",
            conversationTitle = "Aile",
            isGroup = true,
            chat = listOf(
                ChatLine(sender = "Ali", text = "Selam <3 & 🎉", time = 1L),
                ChatLine(sender = "Ali", text = "Nasılsın?", time = 2L),
                ChatLine(sender = "Veli", text = "Geliyorum 👨‍👩‍👧‍👦", time = 3L),
                ChatLine(sender = "Veli", text = "5 dk", time = 4L),
            ),
        )
        val content = MessageText.resolve(input, ::mediaLabel)!!
        val snap = history.record(
            key = "0|com.whatsapp|120|null|1000",
            packageName = "com.whatsapp",
            identity = ChatIdentity("grp_aile", "Aile"),
            input = input,
            content = content,
            mediaLabel = ::mediaLabel,
        )

        assertEquals(
            listOf("Ali: Selam <3 & 🎉", "Nasılsın?", "Veli: Geliyorum 👨‍👩‍👧‍👦", "5 dk"),
            snap.boxLines,
        )
        // Card keeps newest 3 lines: Ali's name reappears on the first shown line because older line was dropped.
        assertEquals(
            listOf("Ali: Nasılsın?", "Veli: Geliyorum 👨‍👩‍👧‍👦", "5 dk"),
            snap.cardLines,
        )
        assertEquals(
            "Ali: Selam &lt;3 &amp; 🎉<br>Nasılsın?<br>Veli: Geliyorum 👨‍👩‍👧‍👦<br>5 dk",
            RecentMessageHistory.formatCardHtml(snap.boxLines),
        )
    }

    @Test
    fun stickerAndPhotoMediaEntriesKeepMediaLabelAlongsideText() {
        val history = RecentMessageHistory()
        val input = NotificationText(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            title = "Ece",
            chat = listOf(
                ChatLine(sender = "Ece", text = "Buna bak 😂", time = 1L),
                ChatLine(sender = "Ece", text = "", mimeType = "image/webp", time = 2L),
            ),
        )
        val content = MessageText.resolve(input, ::mediaLabel)!!
        val snap = history.record(
            key = "0|com.whatsapp|125|null|1000",
            packageName = "com.whatsapp",
            identity = ChatIdentity("ece", "Ece"),
            input = input,
            content = content,
            mediaLabel = ::mediaLabel,
        )
        assertEquals(listOf("Buna bak 😂", "Fotoğraf"), snap.cardLines)
    }

    @Test
    fun otpCodesNeverEnterBufferAndAreStrippedFromMessagingStyleHistory() {
        val history = RecentMessageHistory()
        val key = "0|com.android.mms|501|null|1000"
        val id = ChatIdentity(null, "Banka")

        // Y-4 single-line: 1st message has OTP -> never stored; 2nd normal message sees only itself.
        val otpInput = NotificationText("com.android.mms", "Mesajlar", title = "Banka", text = "Giriş kodunuz: 482910")
        val otpContent = MessageText.resolve(otpInput, ::mediaLabel)!!
        val sOtp = history.record(key, "com.android.mms", id, otpInput, otpContent, ::mediaLabel, isChat = true)
        assertTrue(sOtp.cardLines.isEmpty())
        assertTrue(sOtp.boxLines.isEmpty())
        assertEquals(0, history.size())

        val nextInput = NotificationText("com.android.mms", "Mesajlar", title = "Banka", text = "Hesabınıza yeni cihazdan giriş yapıldı")
        val nextContent = MessageText.resolve(nextInput, ::mediaLabel)!!
        val sNext = history.record(key, "com.android.mms", id, nextInput, nextContent, ::mediaLabel, isChat = true)
        assertEquals(listOf("Hesabınıza yeni cihazdan giriş yapıldı"), sNext.cardLines)
        assertEquals(listOf("Hesabınıza yeni cihazdan giriş yapıldı"), sNext.boxLines)
        assertTrue(sNext.boxLines.none { it.contains("482910") })

        // Y-4 MessagingStyle: older OTP line inside EXTRA_MESSAGES is stripped out.
        val msgInput = NotificationText(
            packageName = "com.whatsapp",
            appLabel = "WhatsApp",
            title = "Banka",
            chat = listOf(
                ChatLine(sender = "Banka", text = "Doğrulama kodunuz: 739104", time = 100L),
                ChatLine(sender = "Banka", text = "İşleminiz tamamlandı", time = 200L),
                ChatLine(sender = "Banka", text = "Makbuz hazır", time = 300L),
            ),
        )
        val msgContent = MessageText.resolve(msgInput, ::mediaLabel)!!
        val sMsg = history.record(
            key = "0|com.whatsapp|502|null|1000",
            packageName = "com.whatsapp",
            identity = ChatIdentity("banka", "Banka"),
            input = msgInput,
            content = msgContent,
            mediaLabel = ::mediaLabel,
            isChat = true,
        )
        assertEquals(listOf("İşleminiz tamamlandı", "Makbuz hazır"), sMsg.cardLines)
        assertEquals(listOf("İşleminiz tamamlandı", "Makbuz hazır"), sMsg.boxLines)
    }

    @Test
    fun extraCardLinesConstantIsRemovedFromHistoryContract() {
        // Y-5: Ensure EXTRA_CARD_LINES is no longer declared on RecentMessageHistory.
        val fields = RecentMessageHistory.Companion::class.java.declaredFields.map { it.name } +
            RecentMessageHistory::class.java.declaredFields.map { it.name }
        assertFalse("EXTRA_CARD_LINES must be completely removed", fields.any { it == "EXTRA_CARD_LINES" })
    }

    @Test
    fun softDeleteOnAppCancelPreservesBufferWithinTwoSecondsAndExpiresByTimestamp() {
        val history = RecentMessageHistory()
        val key = "0|com.tencent.mm|601|null|1000"
        val id = ChatIdentity(null, "Deniz")

        fun post(text: String, mono: Long, wall: Long, who: String = "Deniz"): RecentMessageHistory.Snapshot {
            val input = NotificationText("com.tencent.mm", "WeChat", title = who, text = text)
            val content = MessageText.resolve(input, ::mediaLabel)!!
            return history.record(
                key = key,
                packageName = "com.tencent.mm",
                identity = ChatIdentity(null, who),
                input = input,
                content = content,
                mediaLabel = ::mediaLabel,
                isChat = true,
                postTime = wall,
                nowMonoMs = mono,
            )
        }

        // Message 1 posted -> app cancels -> Message 2 arrives 400ms later -> buffer preserved.
        assertEquals(listOf("Bir"), post("Bir", mono = 1_000L, wall = 10_000L).boxLines)
        history.softRemove(key, nowMonoMs = 1_100L)
        assertEquals(listOf("Bir", "İki"), post("İki", mono = 1_500L, wall = 10_500L).boxLines)

        // App cancels -> 2500ms passes WITHOUT expire timer firing -> timestamp check drops old lines!
        history.softRemove(key, nowMonoMs = 2_000L)
        assertEquals(listOf("Üç"), post("Üç", mono = 4_500L, wall = 13_500L).boxLines)

        // App cancels -> different chat reposts within 2s -> never inherits previous chat's lines.
        history.softRemove(key, nowMonoMs = 5_000L)
        assertEquals(listOf("Selam"), post("Selam", mono = 5_300L, wall = 14_300L, who = "Kuzey").boxLines)

        // Immediate remove (user cancel / click / reply) clears right away even 100ms later.
        history.remove(key)
        assertEquals(0, history.size())
        assertEquals(listOf("Yeni"), post("Yeni", mono = 5_400L, wall = 14_500L, who = "Kuzey").boxLines)
    }

    @Test
    fun ordinaryLeadingNumbersAreNotCountersAndSameTextSeparatesByPostTimeAndGate() {
        val history = RecentMessageHistory()
        val key = "0|com.example.msg|701|null|1000"
        val id = ChatIdentity("ali_chat", "Ali")

        fun post(text: String, postTime: Long, gateRepeated: Boolean = false): RecentMessageHistory.Snapshot {
            val input = NotificationText("com.example.msg", "Messenger", title = "Ali", text = text)
            val content = MessageText.resolve(input, ::mediaLabel)!!
            return history.record(
                key = key,
                packageName = "com.example.msg",
                identity = id,
                input = input,
                content = content,
                mediaLabel = ::mediaLabel,
                isChat = true,
                postTime = postTime,
                gateRepeated = gateRepeated,
            )
        }

        // O-5: Leading numbers in ordinary text ("5 dakika", "2 ekmek") must NOT trigger shrinking.
        assertEquals(listOf("5 dakika içinde geliyorum"), post("5 dakika içinde geliyorum", 10_000L).boxLines)
        assertEquals(
            listOf("5 dakika içinde geliyorum", "2 ekmek al"),
            post("2 ekmek al", 15_000L).boxLines,
        )
        assertEquals(
            listOf("5 dakika içinde geliyorum", "2 ekmek al", "10 lira"),
            post("10 lira", 20_000L).boxLines,
        )
        assertEquals(
            listOf("5 dakika içinde geliyorum", "2 ekmek al", "10 lira", "2 kişi"),
            post("2 kişi", 25_000L).boxLines,
        )

        // O-5: Consecutive identical text ("ok", "ok") 10s apart adds a second line,
        // while reposting the same notification (gateRepeated=true or same postTime) does not.
        history.clear()
        assertEquals(listOf("ok"), post("ok", 100_000L).boxLines)
        assertEquals(listOf("ok"), post("ok", 100_000L, gateRepeated = false).boxLines)
        assertEquals(listOf("ok"), post("ok", 110_000L, gateRepeated = true).boxLines)
        assertEquals(listOf("ok", "ok"), post("ok", 110_000L, gateRepeated = false).boxLines)
    }

    @Test
    fun messagingStyleFiltersByLastReadTimestampWithoutTenMinuteCutoff() {
        val history = RecentMessageHistory()
        val key = "0|org.telegram.messenger|801|null|1000"
        val id = ChatIdentity("tg_ali", "Ali")
        val threeHoursMs = 3L * 60L * 60L * 1000L

        // O-6: Unread message from 3 hours ago MUST stay visible when chat was never read/cleared.
        val unreadOld = NotificationText(
            packageName = "org.telegram.messenger",
            appLabel = "Telegram",
            title = "Ali",
            chat = listOf(
                ChatLine("Ali", "3 saat önceki okunmamış", time = 1_000_000L),
                ChatLine("Ali", "Şimdi gelen", time = 1_000_000L + threeHoursMs),
            ),
        )
        val snapUnread = history.record(
            key = key,
            packageName = "org.telegram.messenger",
            identity = id,
            input = unreadOld,
            content = MessageText.resolve(unreadOld, ::mediaLabel)!!,
            mediaLabel = ::mediaLabel,
            isChat = true,
            nowMonoMs = 10_000L,
        )
        assertEquals(listOf("3 saat önceki okunmamış", "Şimdi gelen"), snapUnread.cardLines)

        // User opens/clicks notification -> records newest seen message time (1_000_000 + threeHoursMs), never wall clock.
        val readAtMsgTime = 1_000_000L + threeHoursMs
        history.remove(key)

        // App later sends old context messages + 1 new message -> only lines strictly after readAtMsgTime show.
        val afterRead = NotificationText(
            packageName = "org.telegram.messenger",
            appLabel = "Telegram",
            title = "Ali",
            chat = listOf(
                ChatLine("Ali", "3 saat önceki okunmamış", time = 1_000_000L),
                ChatLine("Ali", "Şimdi gelen", time = readAtMsgTime),
                ChatLine("Ali", "Okuduktan sonraki yeni", time = readAtMsgTime + 1_000L),
            ),
        )
        val snapAfterRead = history.record(
            key = key,
            packageName = "org.telegram.messenger",
            identity = id,
            input = afterRead,
            content = MessageText.resolve(afterRead, ::mediaLabel)!!,
            mediaLabel = ::mediaLabel,
            isChat = true,
            nowMonoMs = 25_000L,
        )
        assertEquals(listOf("Okuduktan sonraki yeni"), snapAfterRead.cardLines)
        assertEquals(listOf("Okuduktan sonraki yeni"), snapAfterRead.boxLines)

        // Y-2 clock skew: if a brand new message arrives with server time <= readAtMsgTime,
        // the newest non-self non-OTP line MUST STILL be kept (never return empty).
        val skewedNew = NotificationText(
            packageName = "org.telegram.messenger",
            appLabel = "Telegram",
            title = "Ali",
            chat = listOf(
                ChatLine("Ali", "Eski bağlam", time = 1_000_000L),
                ChatLine("Ali", "Saat geride yeni mesaj", time = readAtMsgTime - 500L),
            ),
        )
        val snapSkewed = history.record(
            key = key,
            packageName = "org.telegram.messenger",
            identity = id,
            input = skewedNew,
            content = MessageText.resolve(skewedNew, ::mediaLabel)!!,
            mediaLabel = ::mediaLabel,
            isChat = true,
            nowMonoMs = 30_000L,
        )
        assertEquals(listOf("Saat geride yeni mesaj"), snapSkewed.cardLines)
        assertEquals(listOf("Saat geride yeni mesaj"), snapSkewed.boxLines)
    }

    @Test
    fun readMarkIsolationAcrossSharedKeyShortcutIdsAndExpiredSoftRemoval() {
        val history = RecentMessageHistory()
        val sharedKey = "0|com.example.shared|1|null|1000"

        // Y-2: Chat A (shortcutId="A") dismissed after msg time=5000 must NEVER suppress Chat B (shortcutId="B") on same key.
        val chatA = NotificationText(
            packageName = "com.example.shared",
            appLabel = "Chat",
            title = "Ayşe",
            chat = listOf(ChatLine("Ayşe", "Ayşe 1", time = 5_000L)),
        )
        history.record(sharedKey, "com.example.shared", ChatIdentity("A", "Ayşe"), chatA, MessageText.resolve(chatA, ::mediaLabel)!!, ::mediaLabel, nowMonoMs = 1_000L)
        history.remove(sharedKey)

        val chatB = NotificationText(
            packageName = "com.example.shared",
            appLabel = "Chat",
            title = "Ali",
            chat = listOf(
                ChatLine("Ali", "Ali eski okunmamış", time = 3_000L),
                ChatLine("Ali", "Ali yeni", time = 4_000L),
            ),
        )
        val snapB = history.record(sharedKey, "com.example.shared", ChatIdentity("B", "Ali"), chatB, MessageText.resolve(chatB, ::mediaLabel)!!, ::mediaLabel, nowMonoMs = 2_000L)
        assertEquals(listOf("Ali eski okunmamış", "Ali yeni"), snapB.cardLines)

        // Y-2: Expired SoftRemoval of Chat B (>2s later, timer didn't fire yet) when Chat C arrives on same key
        // MUST attribute the read mark to Chat B (from SoftRemoval), NEVER to incoming Chat C!
        history.softRemove(sharedKey, nowMonoMs = 2_500L)
        val chatC = NotificationText(
            packageName = "com.example.shared",
            appLabel = "Chat",
            title = "Veli",
            chat = listOf(
                ChatLine("Veli", "Veli 1", time = 2_000L),
                ChatLine("Veli", "Veli 2", time = 3_500L),
            ),
        )
        val snapC = history.record(sharedKey, "com.example.shared", ChatIdentity("C", "Veli"), chatC, MessageText.resolve(chatC, ::mediaLabel)!!, ::mediaLabel, nowMonoMs = 6_000L)
        assertEquals(listOf("Veli 1", "Veli 2"), snapC.cardLines)

        // Confirm Chat B WAS marked read at time=4000 by its expired softRemove.
        val chatBAgain = NotificationText(
            packageName = "com.example.shared",
            appLabel = "Chat",
            title = "Ali",
            chat = listOf(
                ChatLine("Ali", "Ali eski okunmamış", time = 3_000L),
                ChatLine("Ali", "Ali yeni", time = 4_000L),
                ChatLine("Ali", "Ali en yeni", time = 6_000L),
            ),
        )
        val snapBAgain = history.record(sharedKey, "com.example.shared", ChatIdentity("B", "Ali"), chatBAgain, MessageText.resolve(chatBAgain, ::mediaLabel)!!, ::mediaLabel, nowMonoMs = 7_000L)
        assertEquals(listOf("Ali en yeni"), snapBAgain.cardLines)

        // Y-2: Without shortcutId, key-based read mark applies ONLY when same chat identity matches.
        val noShortKey = "0|com.example.noshort|1|null|1000"
        val nsA = NotificationText("com.example.noshort", "Chat", title = "Ece", chat = listOf(ChatLine("Ece", "Ece 1", time = 9_000L)))
        history.record(noShortKey, "com.example.noshort", ChatIdentity(null, "Ece"), nsA, MessageText.resolve(nsA, ::mediaLabel)!!, ::mediaLabel, nowMonoMs = 8_000L)
        history.remove(noShortKey)

        val nsB = NotificationText(
            "com.example.noshort",
            "Chat",
            title = "Can",
            chat = listOf(ChatLine("Can", "Can 1", time = 7_000L), ChatLine("Can", "Can 2", time = 8_000L)),
        )
        val snapNsB = history.record(noShortKey, "com.example.noshort", ChatIdentity(null, "Can"), nsB, MessageText.resolve(nsB, ::mediaLabel)!!, ::mediaLabel, nowMonoMs = 9_000L)
        assertEquals(listOf("Can 1", "Can 2"), snapNsB.cardLines)
    }

    @Test
    fun genericTitlesNonChatsAndMismatchedShortcutIdsDoNotAccumulateOrMerge() {
        val history = RecentMessageHistory()
        val key = "0|com.example.generic|901|null|1000"

        // O-7: Generic titles ("Yeni mesaj", "2 new messages") never accumulate in single-line buffer.
        for (genericTitle in listOf("Yeni mesaj", "2 new messages", "New message", "3 mesaj")) {
            val m1 = NotificationText("com.example.generic", "App", title = genericTitle, text = "Ayşe mesajı")
            val m2 = NotificationText("com.example.generic", "App", title = genericTitle, text = "Ali mesajı")
            history.record(key, "com.example.generic", ChatIdentity(null, genericTitle), m1, MessageText.resolve(m1, ::mediaLabel)!!, ::mediaLabel, isChat = true)
            val s2 = history.record(key, "com.example.generic", ChatIdentity(null, genericTitle), m2, MessageText.resolve(m2, ::mediaLabel)!!, ::mediaLabel, isChat = true)
            assertEquals("Generic title $genericTitle must not accumulate", listOf("Ali mesajı"), s2.boxLines)
            assertEquals(0, history.size())
        }

        // O-7: Non-chat app without shortcutId does not accumulate.
        val nc1 = NotificationText("com.example.news", "Haber", title = "Son Dakika", text = "Haber 1")
        val nc2 = NotificationText("com.example.news", "Haber", title = "Son Dakika", text = "Haber 2")
        history.record("news_key", "com.example.news", ChatIdentity(null, "Son Dakika"), nc1, MessageText.resolve(nc1, ::mediaLabel)!!, ::mediaLabel, isChat = false)
        val sNc2 = history.record("news_key", "com.example.news", ChatIdentity(null, "Son Dakika"), nc2, MessageText.resolve(nc2, ::mediaLabel)!!, ::mediaLabel, isChat = false)
        assertEquals(listOf("Haber 2"), sNc2.boxLines)

        // O-7: One side has shortcutId and the other does not -> never merged in history.
        val sc1 = NotificationText("com.tencent.mm", "WeChat", title = "Ali", text = "İlk")
        val sc2 = NotificationText("com.tencent.mm", "WeChat", title = "Ali", text = "İkinci")
        history.record("sc_key", "com.tencent.mm", ChatIdentity("ali_1", "Ali"), sc1, MessageText.resolve(sc1, ::mediaLabel)!!, ::mediaLabel, isChat = true)
        val sSc2 = history.record("sc_key", "com.tencent.mm", ChatIdentity(null, "Ali"), sc2, MessageText.resolve(sc2, ::mediaLabel)!!, ::mediaLabel, isChat = true)
        assertEquals(listOf("İkinci"), sSc2.boxLines)
    }

    @Test
    fun multiLineCardRendererGuardAllowsOnlyIconTextRenderersWithoutFocusCustomization() {
        // O-8
        assertTrue(GenericProgressHook.isMultiLineCardSupported("image_text_with_buttons_4", null))
        assertTrue(GenericProgressHook.isMultiLineCardSupported("image_text_with_buttons_4_wrap", ""))
        assertTrue(GenericProgressHook.isMultiLineCardSupported("image_text_with_right_text_button", null))
        assertFalse(GenericProgressHook.isMultiLineCardSupported("base_text_with_progress", null))
        assertFalse(GenericProgressHook.isMultiLineCardSupported("image_text_with_progress", null))
        assertFalse(GenericProgressHook.isMultiLineCardSupported("image_text_with_buttons_4", """{"focusContent":"x"}"""))
    }
}
