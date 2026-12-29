package io.github.leekin2.xhyperisland.xposed.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageTextTest {

    private val labels: (MediaKind) -> String = { kind ->
        when (kind) {
            MediaKind.PHOTO -> "📷 Photo"
            MediaKind.VIDEO -> "🎥 Video"
            MediaKind.VOICE -> "🎤 Voice message"
            MediaKind.FILE -> "📎 File"
        }
    }

    private fun chatName(input: NotificationText) = MessageText.chatName(input, MessageText.resolve(input, labels)!!)

    @Test
    fun chatKeepsItsNameWhateverItsNotificationIsCalled() {
        fun telegram(conversation: String) = NotificationText(
            packageName = "org.telegram.messenger",
            conversationTitle = conversation,
            isGroup = true,
            chat = listOf(ChatLine(sender = "Ege", text = "Selam", time = 1L)),
        )
        assertEquals("Aile", chatName(telegram("Aile")))
        assertEquals("Aile", chatName(telegram("Aile (3 yeni mesaj)")))
        assertEquals("Veliler (4. sınıf)", chatName(telegram("Veliler (4. sınıf)")))

        val asked = NotificationText(
            packageName = "chat.app",
            chat = listOf(ChatLine(sender = "Ayşe", text = "Nerdesin", time = 1L)),
        )
        val answered = asked.copy(chat = asked.chat + ChatLine(sender = "Ben", text = "Yoldayım", time = 2L, fromSelf = true))
        assertEquals("Ayşe", chatName(asked))
        assertEquals("your own reply does not make it another chat", "Ayşe", chatName(answered))
        assertEquals("Ayşe", chatName(NotificationText(packageName = "old.app", title = "Ayşe", text = "Nerdesin")))
    }

    @Test
    fun gmailNeverPicksAccountSubTextOverMessageBody() {
        val result = MessageText.resolve(
            NotificationText(
                packageName = "com.google.android.gm",
                appLabel = "Gmail",
                title = "Alice",
                text = "Meeting moved to 14:00",
                bigText = "Meeting moved to 14:00\nSee attached slides.",
                subText = "alice.work@gmail.com",
            ),
            labels,
        )
        assertNotNull(result)
        assertEquals("Alice", result!!.title)
        assertEquals("Meeting moved to 14:00", result.body)
        assertFalse(result.isChat)
    }

    @Test
    fun gmailInboxSummaryPicksLastLineOverSubText() {
        val result = MessageText.resolve(
            NotificationText(
                packageName = "com.google.android.gm",
                appLabel = "Gmail",
                title = "2 new messages",
                lines = listOf("Bob: Hello", "Carol: Invoice ready", "   "),
                subText = "user@gmail.com",
            ),
            labels,
        )
        assertNotNull(result)
        assertEquals("2 new messages", result!!.title)
        assertEquals("Carol: Invoice ready", result.body)
    }

    @Test
    fun whatsAppDirectChatUsesSenderAndLastMessage() {
        val result = MessageText.resolve(
            NotificationText(
                packageName = "com.whatsapp",
                title = "Ayse (2 messages)",
                chat = listOf(
                    ChatLine(sender = "Ayse", text = "Earlier", time = 1000L),
                    ChatLine(sender = "Ayse", text = "On my way", time = 2000L),
                ),
            ),
            labels,
        )
        assertNotNull(result)
        assertEquals("Ayse", result!!.title)
        assertEquals("On my way", result.body)
        assertEquals("Ayse", result.sender)
        assertFalse(result.isGroup)
        assertTrue(result.isChat)
        assertEquals(2000L, result.time)
    }

    @Test
    fun whatsAppGroupStripsCountersAcrossScripts() {
        val cases = listOf(
            "com.whatsapp" to "Aile (3 mesaj)" to "Aile",
            "com.whatsapp" to "Family (3 messages)" to "Family",
            "com.whatsapp" to "Семья (3 новых сообщения)" to "Семья",
            "com.whatsapp" to "العائلة (٣ رسائل)" to "العائلة",
            "com.whatsapp.w4b" to "家庭 (3 条消息)" to "家庭",
            "com.whatsapp" to "家庭（3条消息）" to "家庭",
            "com.whatsapp" to "משפחה (\u200F12 הודעות)" to "משפחה",
        )
        for ((pkgAndTitle, expected) in cases) {
            val (pkg, groupTitle) = pkgAndTitle
            val result = MessageText.resolve(
                NotificationText(
                    packageName = pkg,
                    conversationTitle = groupTitle,
                    isGroup = true,
                    chat = listOf(ChatLine(sender = "Ali", text = "Selam", time = 5000L)),
                ),
                labels,
            )
            assertNotNull(result)
            assertEquals("Failed for $groupTitle", expected, result!!.title)
            assertEquals("Ali: Selam", result.body)
            assertTrue(result.isGroup)
        }
    }

    @Test
    fun directChatWithCounterIsNotAGroupInAnyLanguageOrApp() {
        val counters = listOf(
            "com.whatsapp" to "Ayse (رسالتان)",
            "com.whatsapp" to "Ayse (메시지 3개)",
            "com.viber.voip" to "Ayse (2 new messages)",
        )
        for ((pkg, conversation) in counters) {
            val input = NotificationText(
                packageName = pkg,
                conversationTitle = conversation,
                chat = listOf(ChatLine(sender = "Ayse", text = "On my way", time = 2000L)),
            )
            assertFalse(conversation, MessageText.isGroupChat(input))
            val result = MessageText.resolve(input, labels)
            assertEquals("Ayse", result!!.title)
            assertEquals("On my way", result.body)
        }
        assertTrue(
            MessageText.isGroupChat(
                NotificationText(
                    packageName = "com.instagram.android",
                    conversationTitle = "Kuzenler",
                    chat = listOf(ChatLine(sender = "Ayse", text = "Selam")),
                ),
            ),
        )
    }

    @Test
    fun namesWithParenthesesAndOtherPackagesAreUnchanged() {
        val names = listOf(
            "Tatil (2024)",
            "Lise (2005 mezunları)",
            "Veliler (4. sınıf)",
            "Okul (3B)",
            "Etkinlik (1 Mayıs)",
            "Kuzenler ()",
            "(3 mesaj)",
        )
        for (name in names) {
            val result = MessageText.resolve(
                NotificationText(
                    packageName = "com.whatsapp",
                    conversationTitle = name,
                    isGroup = true,
                    chat = listOf(ChatLine(sender = "Ali", text = "Foto")),
                ),
                labels,
            )
            assertNotNull(result)
            assertEquals(name, result!!.title)
        }

        val otherPkg = MessageText.resolve(
            NotificationText(
                packageName = "org.telegram.messenger",
                conversationTitle = "Aile (3 mesaj)",
                isGroup = true,
                chat = listOf(ChatLine(sender = "Ali", text = "Selam")),
            ),
            labels,
        )
        assertNotNull(otherPkg)
        assertEquals("Aile (3 mesaj)", otherPkg!!.title)
    }

    @Test
    fun mediaWithoutTextUsesMimeOrPictureLabel() {
        val photo = MessageText.resolve(
            NotificationText(
                packageName = "com.whatsapp",
                chat = listOf(ChatLine(sender = "Ali", text = "", mimeType = "image/jpeg")),
            ),
            labels,
        )
        assertEquals("📷 Photo", photo!!.body)

        val voice = MessageText.resolve(
            NotificationText(
                packageName = "org.telegram.messenger",
                chat = listOf(ChatLine(sender = "Ali", text = null, mimeType = "audio/ogg")),
            ),
            labels,
        )
        assertEquals("🎤 Voice message", voice!!.body)

        val pictureFlag = MessageText.resolve(
            NotificationText(
                packageName = "com.instagram.android",
                title = "Mert",
                hasPicture = true,
            ),
            labels,
        )
        assertEquals("📷 Photo", pictureFlag!!.body)
    }

    @Test
    fun selfReplyPreservesFromSelfFlag() {
        val result = MessageText.resolve(
            NotificationText(
                packageName = "com.whatsapp",
                title = "Ayse",
                chat = listOf(ChatLine(sender = "You", text = "Tamam", time = 3000L, fromSelf = true)),
            ),
            labels,
        )
        assertNotNull(result)
        assertTrue(result!!.fromSelf)
    }

    @Test
    fun cleanPreservesZwjEmojiAndPersianZwnjWhileStrippingMarksAndBreaks() {
        val familyEmoji = "\u200E👨\u200D👩\u200D👧\u200D👦\u200F"
        assertEquals("👨\u200D👩\u200D👧\u200D👦", MessageText.clean(familyEmoji))

        val persian = "\u200Fمی\u200Cخواهم\u200B بروم\u200E"
        assertEquals("می\u200Cخواهم بروم", MessageText.clean(persian))

        val lineBreaks = "Line 1\r\nLine 2\u2028Line 3\u00A0\u2029Line 4"
        assertEquals("Line 1 Line 2 Line 3 Line 4", MessageText.clean(lineBreaks))
    }

    @Test
    fun invisibleOnlyTextCleansToEmptyAndEmptyNotificationReturnsNull() {
        assertEquals("", MessageText.clean("\u200B\u2060\uFEFF\u200E\u200F\u061C\u202A\u2066   "))
        assertEquals("", MessageText.clean("\u200C\u200D"))

        val empty = MessageText.resolve(
            NotificationText(
                packageName = "com.example.app",
                title = "\u200B  ",
                text = "\u200E\u200F",
            ),
            labels,
        )
        assertNull(empty)

        // The app name alone is not worth an island.
        for (title in listOf(null, "", "Example")) {
            assertNull(
                MessageText.resolve(
                    NotificationText(packageName = "com.example.app", appLabel = "Example", title = title),
                    labels,
                ),
            )
        }
    }

    @Test
    fun untitledNotificationFallsBackToAppLabel() {
        val result = MessageText.resolve(
            NotificationText(
                packageName = "org.thoughtcrime.securesms",
                appLabel = "Signal",
                text = "New message",
            ),
            labels,
        )
        assertNotNull(result)
        assertEquals("Signal", result!!.title)
        assertEquals("New message", result.body)
    }

    @Test
    fun clipNeverSplitsSurrogatePairs() {
        val emojis = "📷🎉🚀🔥"
        for (max in 1..emojis.length + 2) {
            val clipped = MessageText.clip(emojis, max)
            assertTrue("length ${clipped.length} > $max", clipped.length <= max)
            for (i in clipped.indices) {
                val c = clipped[i]
                if (Character.isHighSurrogate(c)) {
                    assertTrue(
                        "Unpaired high surrogate at $i for max=$max",
                        i + 1 < clipped.length && Character.isLowSurrogate(clipped[i + 1]),
                    )
                }
                if (Character.isLowSurrogate(c)) {
                    assertTrue(
                        "Unpaired low surrogate at $i for max=$max",
                        i > 0 && Character.isHighSurrogate(clipped[i - 1]),
                    )
                }
            }
        }
    }

    @Test
    fun signatureIgnoresBidiMarksButKeepsJoiners() {
        val a = MessageContent("Ali", "Hello\u200E world", "Ali", false, true, false, 1L)
        val b = MessageContent("Ali", "Hello world", "Ali", false, true, false, 1L)
        assertEquals(MessageText.signature(a), MessageText.signature(b))

        val withZwnj = MessageContent("Ali", "می\u200Cخواهم", "Ali", false, true, false, 1L)
        val withoutZwnj = MessageContent("Ali", "میخواهم", "Ali", false, true, false, 1L)
        assertNotEquals(MessageText.signature(withZwnj), MessageText.signature(withoutZwnj))
    }

    @Test
    fun weChatStripsLeadingMessageCounterOnlyForWeChat() {
        val plain = MessageText.resolve(
            NotificationText(
                packageName = "com.tencent.mm",
                title = "张三",
                text = "[3条]你好",
            ),
            labels,
        )
        assertEquals("你好", plain!!.body)

        val spaced = MessageText.resolve(
            NotificationText(
                packageName = "com.tencent.mm",
                title = "家庭群",
                text = "[12条] 李四: 到了",
            ),
            labels,
        )
        assertEquals("李四: 到了", spaced!!.body)

        val chatStyle = MessageText.resolve(
            NotificationText(
                packageName = "com.tencent.mm",
                conversationTitle = "家庭群",
                isGroup = true,
                chat = listOf(ChatLine(sender = "李四", text = "[2条]马上来", time = 1000L)),
            ),
            labels,
        )
        assertEquals("李四: 马上来", chatStyle!!.body)

        // Counter-only or malformed text stays intact.
        val counterOnly = MessageText.resolve(
            NotificationText(
                packageName = "com.tencent.mm",
                title = "张三",
                text = "[3条]",
            ),
            labels,
        )
        assertEquals("[3条]", counterOnly!!.body)

        // Other apps keep "[N条]" untouched.
        val otherApp = MessageText.resolve(
            NotificationText(
                packageName = "org.telegram.messenger",
                title = "张三",
                text = "[3条]你好",
            ),
            labels,
        )
        assertEquals("[3条]你好", otherApp!!.body)
    }

    @Test
    fun lineKeysTellTheSameWordsAtAnotherTimeApart() {
        val like = ChatLine(sender = "Ali", text = "Liked your message", time = 1_000L)
        assertEquals(MessageText.lineKeys(listOf(like)), MessageText.lineKeys(listOf(like.copy())))
        assertEquals(2, MessageText.lineKeys(listOf(like, like.copy(time = 2_000L))).toSet().size)
    }

    private fun sms(text: String, counter: String?) = MessageText.resolve(
        NotificationText(packageName = "com.android.mms", appLabel = "Messages", title = "Ada", text = text, counter = counter),
        labels,
    )!!

    @Test
    fun smsCounterGoesInEveryLanguage() {
        val written = mapOf(
            "4 messages | " to "4 messages | See you",
            "4 mesaj |" to "4 mesaj |See you",
            "4件のメッセージ | " to "4件のメッセージ | See you",
            "4 رسائل| " to "4 رسائل| See you",
            "[4条]" to "[4条]See you",
        )
        written.forEach { (counter, text) -> assertEquals("See you", sms(text, counter).body) }
    }

    @Test
    fun smsWithNumberOfItsOwnStaysWhole() {
        assertEquals("100 TL | new offer", sms("100 TL | new offer", "100 messages | ").body)
        assertEquals("4 messages |", sms("4 messages | ", "4 messages | ").body)
        assertEquals("482913 is your code", sms("482913 is your code", null).body)
    }

    @Test
    fun secondEqualSmsIsStillNews() {
        val first = MessageText.signature(sms("OK", null))
        val second = MessageText.signature(sms("2 messages | OK", "2 messages | "))
        val third = MessageText.signature(sms("3 messages | OK", "3 messages | "))
        assertEquals(3, setOf(first, second, third).size)
        assertEquals("OK", sms("3 messages | OK", "3 messages | ").body)
    }

    @Test
    fun leadingCountNeedsSeveralMessages() {
        assertEquals(4, MessageText.leadingCount("4 mesaj |Selam"))
        assertEquals(12, MessageText.leadingCount("[12条]你好"))
        assertNull(MessageText.leadingCount("1 new"))
        assertNull(MessageText.leadingCount("482913 is your code"))
        assertNull(MessageText.leadingCount("Selam 4"))
        assertNull(MessageText.leadingCount(null))
    }

    @Test
    fun longMessagesUpTo1000CharsPassWithoutClipping() {
        val msg600 = "x".repeat(600)
        val resolved = MessageText.resolve(
            NotificationText(packageName = "com.whatsapp", title = "Ali", text = msg600),
            labels,
        )
        assertNotNull(resolved)
        assertEquals(600, resolved!!.body.length)
        assertEquals(msg600, resolved.body)

        val msg1500 = "y".repeat(1500)
        val clipped = MessageText.resolve(
            NotificationText(packageName = "com.whatsapp", title = "Ali", text = msg1500),
            labels,
        )
        assertNotNull(clipped)
        assertEquals(MessageText.MAX_TEXT_LENGTH, clipped!!.body.length)
        assertTrue(clipped.body.endsWith("…"))
    }
}
