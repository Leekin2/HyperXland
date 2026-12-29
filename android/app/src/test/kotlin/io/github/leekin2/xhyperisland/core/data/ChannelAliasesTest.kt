package io.github.leekin2.xhyperisland.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelAliasesTest {

    private val whatsApp = "com.whatsapp"
    private val telegram = "org.telegram.messenger"
    private val signal = "org.thoughtcrime.securesms"

    @Test
    fun whatsAppCountsUpWhenTheSoundChanges() {
        assertEquals(
            "individual_chat_defaults_3",
            ChannelAliases.match(
                whatsApp,
                "individual_chat_defaults_4",
                listOf("individual_chat_defaults_3", "group_chat_defaults_1"),
            ),
        )
        assertEquals(
            "other_notifications@1",
            ChannelAliases.match("com.whatsapp.w4b", "other_notifications@2", listOf("other_notifications@1")),
        )
        // A chat with its own sound is not the default channel.
        assertNull(
            ChannelAliases.match(
                whatsApp,
                "905321234567@s.whatsapp.net",
                listOf("905329876543@s.whatsapp.net", "individual_chat_defaults_3"),
            ),
        )
    }

    @Test
    fun telegramEndsWithARandomNumber() {
        val saved = listOf(
            "0channel_private_1a2b3_-81985529216486896",
            "0channel_groups_1a2b3_7711223344556677",
            "0channel_123456789_5566778899001122",
        )
        // Same channel, new random part; the sound part may change as well.
        assertEquals(saved[0], ChannelAliases.match(telegram, "0channel_private_1a2b3_4455667788990011", saved))
        assertEquals(saved[0], ChannelAliases.match(telegram, "0channel_private_ff00e_4455667788990011", saved))
        assertEquals(saved[1], ChannelAliases.match("com.exteragram.messenger", "0channel_groups_ff00e_-12345678", saved))
        assertEquals(saved[2], ChannelAliases.match(telegram, "0channel_123456789_-998877665544", saved))
        // Another account, another kind, another chat, the quiet in-app variant.
        assertNull(ChannelAliases.match(telegram, "1channel_private_1a2b3_4455667788990011", saved))
        assertNull(ChannelAliases.match(telegram, "0channel_channels_1a2b3_4455667788990011", saved))
        assertNull(ChannelAliases.match(telegram, "0channel_987654321_4455667788990011", saved))
        assertNull(ChannelAliases.match(telegram, "0channel_private_ia_1a2b3_4455667788990011", saved))
    }

    @Test
    fun signalVersionsAndCreationTimes() {
        assertEquals("messages_1", ChannelAliases.match(signal, "messages_2", listOf("messages_1", "calls_v3")))
        assertEquals(
            "contact_12_1703650000000",
            ChannelAliases.match(signal, "contact_12_1735686000000", listOf("contact_12_1703650000000")),
        )
        assertNull(
            ChannelAliases.match(signal, "contact_13_1735686000000", listOf("contact_12_1703650000000")),
        )
        assertEquals(
            "alerts-1703650000000",
            ChannelAliases.match("com.example.app", "alerts-1735686000000", listOf("alerts-1703650000000")),
        )
    }

    @Test
    fun xiaomiSmsWritesTheTimeRightBehindTheName() {
        val sms = "com.android.mms"
        val saved = listOf("Channel_Msg_Default1703650000000", "Mms_Default")
        assertEquals(saved[0], ChannelAliases.match(sms, "Channel_Msg_Default1735686000000", saved))
        assertEquals(saved[0], ChannelAliases.match(sms, "Channel_Msg_Default", saved))
        // One channel per SIM card: they must not be mixed up.
        val perSim = listOf("Channel_Msg_Slot11703650000000", "Channel_Msg_Slot21703650000000")
        assertEquals(perSim[0], ChannelAliases.match(sms, "Channel_Msg_Slot11735686000000", perSim))
        assertEquals(perSim[1], ChannelAliases.match(sms, "Channel_Msg_Slot21735686000000", perSim))
        assertNull(ChannelAliases.match(sms, "Channel_Msg_Default1735686000000", perSim))
        // Without a separator this is only known for the SMS app.
        assertNull(ChannelAliases.match("com.example.app", "Channel_Msg_Default1735686000000", saved))
    }

    @Test
    fun otherNumbersMayBeDifferentConversations() {
        assertNull(ChannelAliases.match("com.example.app", "channel_2", listOf("channel_1")))
        assertNull(ChannelAliases.match("com.example.app", "chat_987654", listOf("chat_123456")))
        assertNull(ChannelAliases.match("com.example.app", "dm_123456789012345678", listOf("dm_876543210987654321")))
        assertNull(ChannelAliases.match("com.example.app", "messages_2", listOf("messages_1")))
    }

    @Test
    fun exactIdWinsAndTwoCandidatesAreNoAnswer() {
        val saved = listOf("individual_chat_defaults_3", "individual_chat_defaults_4")
        assertEquals("individual_chat_defaults_4", ChannelAliases.match(whatsApp, "individual_chat_defaults_4", saved))
        assertNull(ChannelAliases.match(whatsApp, "individual_chat_defaults_5", saved))
        assertNull(ChannelAliases.match(whatsApp, "", saved))
        assertNull(ChannelAliases.match(whatsApp, "individual_chat_defaults_5", emptyList()))
    }
}
