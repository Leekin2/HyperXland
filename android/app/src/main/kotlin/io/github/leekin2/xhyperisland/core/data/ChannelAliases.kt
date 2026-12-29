package io.github.leekin2.xhyperisland.core.data

/**
 * Some apps delete a notification channel and create it again under a new id, for example when its
 * sound is changed. This maps the new id back to the one the user's settings are saved under.
 *
 * Only known naming schemes are handled: "chat_123" and "chat_456" may just as well be two different
 * conversations, and showing the wrong one is worse than losing a setting.
 */
object ChannelAliases {

    private val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val SIGNAL = setOf("org.thoughtcrime.securesms", "im.molly.app")
    private const val XIAOMI_SMS = "com.android.mms"

    /** individual_chat_defaults_3, other_notifications@1 */
    private val COUNTER = Regex("""[_@]\d+$""")

    /** messages_2 */
    private val SIGNAL_MESSAGES = Regex("""^(messages)_\d+$""")

    /**
     * Telegram and its forks, whatever their package is called: 0channel_private_ab12c_-81985529216486896.
     * The five characters are derived from the sound; a chat of its own keeps its number.
     */
    private val TELEGRAM_DEFAULT = Regex("""^(\d+channel_[a-z]+(?:_ia)?)(?:_[0-9A-Fa-f]{5})?_-?\d{6,}$""")
    private val TELEGRAM_CHAT = Regex("""^(\d+channel_-?\d+)_-?\d{6,}$""")

    /** Creation time in milliseconds, as in contact_12_1703650000000. */
    private val CREATED_AT = Regex("""^(.+)[_-]1[4-9]\d{11}$""")

    /** Xiaomi's SMS app writes the time right behind the name: Channel_Msg_Default1703650000000. */
    private val SMS_CREATED_AT = Regex("""^(Channel_Msg_(?:Default|Slot\d))1[4-9]\d{11}$""")

    fun base(pkg: String, channelId: String): String {
        if (pkg in WHATSAPP) return COUNTER.replace(channelId, "").ifEmpty { channelId }
        val schemes = when (pkg) {
            in SIGNAL -> listOf(SIGNAL_MESSAGES, CREATED_AT)
            XIAOMI_SMS -> listOf(SMS_CREATED_AT)
            else -> GENERAL
        }
        return schemes.firstNotNullOfOrNull { it.find(channelId) }?.groupValues?.get(1) ?: channelId
    }

    private val GENERAL = listOf(TELEGRAM_DEFAULT, TELEGRAM_CHAT, CREATED_AT)

    /** The saved id that belongs to [channelId], or null when there is none or more than one. */
    fun match(pkg: String, channelId: String, saved: Collection<String>): String? {
        if (channelId.isEmpty()) return null
        if (channelId in saved) return channelId
        val base = base(pkg, channelId)
        return saved.filter { base(pkg, it) == base }.distinct().singleOrNull()
    }
}
