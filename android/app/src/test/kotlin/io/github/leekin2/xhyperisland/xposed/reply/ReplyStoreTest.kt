package io.github.leekin2.xhyperisland.xposed.reply

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyStoreTest {

    @Test
    fun upsertRefreshesIntentAndMessageWhilePreservingDraft() {
        val store = ReplyStore<String, String, String>()
        store.upsert(
            key = "k1",
            packageName = "com.whatsapp",
            chatTitle = "Aile",
            sender = "Ayşe",
            lastMessage = "İlk mesaj",
            isGroup = true,
            replyHint = "Yanıtla",
            replyAction = "intent_v1",
            contentIntent = "open_v1",
            avatar = "avatar_v1",
        )
        store.saveDraft(store.get("k1")!!.chat, "Yoldayım")

        // Silent update replaces pending intent and latest message without losing the unsent draft.
        val updated = store.upsert(
            key = "k1",
            packageName = "com.whatsapp",
            chatTitle = "Aile",
            sender = "Ali",
            lastMessage = "İkinci mesaj",
            isGroup = true,
            replyHint = null,
            replyAction = "intent_v2",
            contentIntent = "open_v2",
            avatar = null,
        )
        assertEquals("intent_v2", updated.replyAction)
        assertEquals("open_v2", updated.contentIntent)
        assertEquals("İkinci mesaj", updated.lastMessage)
        assertEquals("Ali", updated.sender)
        assertEquals("Yoldayım", updated.draft)
        assertEquals("Yanıtla", updated.replyHint)
        assertEquals("avatar_v1", updated.avatar)

        store.clearDraft(store.get("k1")!!.chat)
        assertEquals("", store.get("k1")!!.draft)
    }

    @Test
    fun removedNotificationDropsUnlessBoxIsOpenThenDropsOnClose() {
        val store = ReplyStore<String, String, String>()
        store.upsert("k1", "com.whatsapp", "Ali", "Ali", "Selam", false, replyAction = "pi1")
        store.upsert("k2", "com.whatsapp", "Ayşe", "Ayşe", "Merhaba", false, replyAction = "pi2")

        // Closed entry is dropped immediately.
        store.remove("k2")
        assertNull(store.get("k2"))

        // Open entry stays alive until the box closes or switches away.
        store.setOpen(store.get("k1")!!.chat)
        assertTrue(store.isOpen("k1"))
        store.remove("k1")
        assertNotNull(store.get("k1"))
        assertTrue(store.get("k1")!!.removedWhileOpen)

        store.setOpen(null)
        assertFalse(store.isOpen("k1"))
        assertNull(store.get("k1"))
    }

    @Test
    fun switchingOpenChatDropsPreviouslyRemovedChat() {
        val store = ReplyStore<String, String, String>()
        store.upsert("k1", "com.whatsapp", "Ali", "Ali", "1", false, replyAction = "pi1")
        store.upsert("k2", "com.whatsapp", "Ayşe", "Ayşe", "2", false, replyAction = "pi2")

        store.setOpen(store.get("k1")!!.chat)
        store.remove("k1")
        assertNotNull(store.get("k1"))

        store.setOpen(store.get("k2")!!.chat)
        assertNull(store.get("k1"))
        assertTrue(store.isOpen("k2"))
    }

    @Test
    fun enforcesMaxCapacityAndNeverEvictsActiveOpenChat() {
        val store = ReplyStore<String, String, String>(maxEntries = 50)
        store.upsert("k0", "com.whatsapp", "Chat 0", "S0", "M0", false, replyAction = "pi0")
        store.setOpen(store.get("k0")!!.chat)

        for (i in 1..60) {
            store.upsert("k$i", "com.whatsapp", "Chat $i", "S$i", "M$i", false, replyAction = "pi$i")
        }

        assertEquals(50, store.size())
        assertNotNull("Active open chat must not be evicted", store.get("k0"))
        assertNull("Oldest inactive chat should be evicted", store.get("k1"))
        assertNotNull("Newest chat should remain", store.get("k60"))
    }

    @Test
    fun openChatPreservesPreviousReplyActionWhenUpdateHasNone() {
        val store = ReplyStore<String, String, String>()
        store.upsert("k1", "com.whatsapp", "Ali", "Ali", "Selam", false, replyAction = "pi1")
        store.setOpen(store.get("k1")!!.chat)

        // Update without a reply action while the box is open keeps the working action intact.
        val updatedWhileOpen = store.upsert(
            key = "k1",
            packageName = "com.whatsapp",
            chatTitle = "Ali",
            sender = "Ali",
            lastMessage = "Yeni mesaj",
            isGroup = false,
            replyAction = null,
        )
        assertEquals("pi1", updatedWhileOpen.replyAction)
        assertEquals("Yeni mesaj", updatedWhileOpen.lastMessage)

        // Update with a fresh reply action still replaces it while open.
        val refreshedWhileOpen = store.upsert(
            key = "k1",
            packageName = "com.whatsapp",
            chatTitle = "Ali",
            sender = "Ali",
            lastMessage = "Son mesaj",
            isGroup = false,
            replyAction = "pi2",
        )
        assertEquals("pi2", refreshedWhileOpen.replyAction)

        // Once closed, an update without a reply action clears it.
        store.setOpen(null)
        val updatedWhileClosed = store.upsert(
            key = "k1",
            packageName = "com.whatsapp",
            chatTitle = "Ali",
            sender = "Ali",
            lastMessage = "Yanıtsız",
            isGroup = false,
            replyAction = null,
        )
        assertNull(updatedWhileClosed.replyAction)
    }

    @Test
    fun storesAndPreservesNotificationUserProfileAcrossUpdates() {
        val store = ReplyStore<String, String, String>()
        val first = store.upsert(
            key = "dual_chat",
            packageName = "com.whatsapp",
            chatTitle = "İş",
            sender = "Deniz",
            lastMessage = "Merhaba",
            isGroup = false,
            user = "user-999",
        )
        assertEquals("user-999", first.user)

        val updated = store.upsert(
            key = "dual_chat",
            packageName = "com.whatsapp",
            chatTitle = "İş",
            sender = "Deniz",
            lastMessage = "Güncellendi",
            isGroup = false,
            user = null,
        )
        assertEquals("user-999", updated.user)
    }

    /** One notification for all chats, as some messengers use it. */
    private fun ReplyStore<String, String, String>.shared(chat: String, button: String?, avatar: String? = null) = upsert(
        key = "shared",
        packageName = "chat.app",
        chatTitle = chat,
        sender = chat,
        lastMessage = "Merhaba",
        isGroup = false,
        replyAction = button,
        contentIntent = "open_$button",
        avatar = avatar,
    )

    @Test
    fun anotherChatInTheSameNotificationInheritsNothing() {
        val store = ReplyStore<String, String, String>()
        val ayse = store.shared("Ayşe", "a", avatar = "photo of Ayşe")
        store.saveDraft(ayse.chat, "Geliyorum")

        val ali = store.shared("Ali", "b")
        assertTrue(ali.chat != ayse.chat)
        assertEquals("", ali.draft)
        assertNull(ali.avatar)
        assertNull("nobody writes to Ayşe any more", store.chat(ayse.chat))
    }

    @Test
    fun openChatKeepsItsOwnButtonWhenItsNotificationGoesToAnotherChat() {
        val store = ReplyStore<String, String, String>()
        val ayse = store.shared("Ayşe", "a")
        store.setOpen(ayse.chat)
        store.shared("Ali", "b")

        assertFalse("a message from Ali is news", store.isOpen("shared"))
        assertEquals("a", store.chat(ayse.chat)!!.replyAction)
        store.saveDraft(ayse.chat, "Geliyorum")
        assertEquals("", store.get("shared")!!.draft)

        store.setOpen(null)
        assertNull(store.chat(ayse.chat))
        assertEquals("Ali", store.get("shared")!!.chatTitle)
    }

    @Test
    fun openChatLosesAButtonThatBelongsToAnotherChatNow() {
        val store = ReplyStore<String, String, String>(isSameButton = { a, b -> a.first() == b.first() })
        val ayse = store.shared("Ayşe", "x1")
        store.setOpen(ayse.chat)
        store.shared("Ali", "x2")
        assertNull(store.chat(ayse.chat)!!.replyAction)
    }

    @Test
    fun openChatGetsItsNotificationBack() {
        val store = ReplyStore<String, String, String>()
        val ayse = store.shared("Ayşe", "a1")
        store.setOpen(ayse.chat)
        store.shared("Ali", "b")
        store.saveDraft(ayse.chat, "Geliyorum")

        val again = store.shared("Ayşe", "a2")
        assertEquals(ayse.chat, again.chat)
        assertTrue(store.isOpen("shared"))
        assertEquals("a2", store.chat(ayse.chat)!!.replyAction)
        assertEquals("Geliyorum", again.draft)
    }

    @Test
    fun shortcutTellsChatsApartBetterThanTheirNames() {
        val ali = ChatIdentity("ali", "Ali")
        assertEquals(true, ali.isSameChatAs(ChatIdentity("ali", "Ali (2)")))
        assertEquals("two people with the same name", false, ali.isSameChatAs(ChatIdentity("ali_2", "Ali")))
        assertEquals(true, ali.isSameChatAs(ChatIdentity(null, "Ali")))
        assertEquals(false, ali.isSameChatAs(ChatIdentity(null, "Ayşe")))
        assertNull("a notification without text", ali.isSameChatAs(ChatIdentity(null, "")))
    }
}
