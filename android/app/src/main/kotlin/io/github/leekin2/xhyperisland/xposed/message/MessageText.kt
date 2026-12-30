package io.github.leekin2.xhyperisland.xposed.message

data class ChatLine(
    val sender: String? = null,
    val text: String? = null,
    val mimeType: String? = null,
    val time: Long = 0L,
    val fromSelf: Boolean = false,
)

data class NotificationText(
    val packageName: String,
    val appLabel: String? = null,
    val title: String? = null,
    val bigTitle: String? = null,
    val conversationTitle: String? = null,
    val isGroup: Boolean = false,
    val text: String? = null,
    val bigText: String? = null,
    val lines: List<String> = emptyList(),
    val infoText: String? = null,
    val ticker: String? = null,
    val subText: String? = null,
    val summaryText: String? = null,
    val shortCriticalText: String? = null,
    val chat: List<ChatLine> = emptyList(),
    val hasPicture: Boolean = false,
    /** What the app writes before its text when several messages are unread, as in "4 messages | ". */
    val counter: String? = null,
)

data class MessageContent(
    val title: String,
    val body: String,
    val sender: String,
    val isGroup: Boolean,
    val isChat: Boolean,
    val fromSelf: Boolean,
    val time: Long,
    /** Not shown. It tells a second "OK" from the first one being sent again. */
    val counter: String = "",
)

enum class MediaKind {
    PHOTO,
    VIDEO,
    VOICE,
    FILE,
}

object MessageText {

    const val MAX_TEXT_LENGTH = 1000

    private val WHATSAPP_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
    )

    internal const val WECHAT_PACKAGE = "com.tencent.mm"

    /** Larger numbers in a group name are more likely a year, as in "Lise (2005 mezunları)". */
    private const val MAX_COUNTER_DIGITS = 3

    fun clean(value: CharSequence?): String {
        if (value == null || value.isEmpty()) return ""
        val sb = StringBuilder(value.length)
        var pendingSpace = false
        for (i in 0 until value.length) {
            val c = value[i]
            if (c == '\u200B' || c == '\u2060' || c == '\uFEFF') continue
            if (isWhitespaceOrBreak(c)) {
                if (sb.isNotEmpty()) pendingSpace = true
                continue
            }
            if (pendingSpace) {
                sb.append(' ')
                pendingSpace = false
            }
            sb.append(c)
        }
        var start = 0
        var end = sb.length
        while (start < end && (sb[start] == ' ' || isEdgeBidiMark(sb[start]))) {
            start++
        }
        while (end > start && (sb[end - 1] == ' ' || isEdgeBidiMark(sb[end - 1]))) {
            end--
        }
        if (start >= end) return ""
        val result = sb.substring(start, end)
        return if (hasVisibleChar(result)) result else ""
    }

    fun mediaKindFor(mimeType: String?): MediaKind? {
        val normalized = mimeType?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return null
        return when {
            normalized.startsWith("image/") -> MediaKind.PHOTO
            normalized.startsWith("video/") -> MediaKind.VIDEO
            normalized.startsWith("audio/") -> MediaKind.VOICE
            else -> MediaKind.FILE
        }
    }

    /**
     * Whether the last message belongs to a group chat. Apps do not always set the group flag, so a
     * conversation name that differs from the sender counts too. A sender followed by a counter,
     * such as "Ali (2 messages)", is still a direct chat in every language.
     */
    fun isGroupChat(input: NotificationText): Boolean {
        if (input.chat.isEmpty() || input.isGroup) return input.isGroup
        val sender = clean(input.chat.last().sender)
        val conversation = heading(input, input.conversationTitle)
        if (sender.isEmpty() || conversation.isEmpty() || conversation == sender) return false
        return !(conversation.startsWith("$sender (") && conversation.endsWith(")"))
    }

    /** Returns null when the notification says nothing beyond the name of its app. */
    fun resolve(
        input: NotificationText,
        mediaLabel: (MediaKind) -> String,
    ): MessageContent? {
        val appLabel = clean(input.appLabel)
        val rawTitle = heading(input, input.title)
        val bigTitle = heading(input, input.bigTitle)
        val convTitle = heading(input, input.conversationTitle)
        val plainText = messageBody(input, input.text)

        if (input.chat.isNotEmpty()) {
            val last = input.chat.last()
            val sender = clean(last.sender)
            val isGroup = isGroupChat(input)

            var msgBody = messageBody(input, last.text)
            if (msgBody.isEmpty()) {
                msgBody = mediaKindFor(last.mimeType)?.let { clean(mediaLabel(it)) }.orEmpty()
            }
            if (msgBody.isEmpty() && input.hasPicture) {
                msgBody = clean(mediaLabel(MediaKind.PHOTO))
            }
            if (msgBody.isEmpty()) {
                msgBody = plainText
            }

            val title: String
            val body: String
            if (isGroup) {
                title = convTitle
                    .ifEmpty { rawTitle }
                    .ifEmpty { bigTitle }
                    .ifEmpty { appLabel }
                body = if (sender.isNotEmpty() && msgBody.isNotEmpty() && sender != title) {
                    "$sender: $msgBody"
                } else {
                    msgBody
                }
            } else {
                title = sender
                    .ifEmpty { rawTitle }
                    .ifEmpty { convTitle }
                    .ifEmpty { bigTitle }
                    .ifEmpty { appLabel }
                body = msgBody
            }

            if (body.isEmpty() && (title.isEmpty() || title == appLabel)) return null
            return MessageContent(
                title = clip(title, MAX_TEXT_LENGTH),
                body = clip(body, MAX_TEXT_LENGTH),
                sender = sender,
                isGroup = isGroup,
                isChat = true,
                fromSelf = last.fromSelf,
                time = last.time,
            )
        }

        val title = rawTitle
            .ifEmpty { bigTitle }
            .ifEmpty { convTitle }
            .ifEmpty { appLabel }

        val lastLine = input.lines.asReversed()
            .firstNotNullOfOrNull { messageBody(input, it).takeIf(String::isNotEmpty) }
            .orEmpty()
        val photoLabel = if (input.hasPicture) clean(mediaLabel(MediaKind.PHOTO)) else ""

        val candidates = listOf(
            plainText,
            messageBody(input, input.bigText),
            lastLine,
            messageBody(input, input.infoText),
            messageBody(input, input.ticker),
            photoLabel,
            messageBody(input, input.subText),
        )
        val body = candidates.firstOrNull { candidate ->
            candidate.isNotEmpty() && (title.isEmpty() || candidate != title)
        }.orEmpty()

        if (body.isEmpty() && (title.isEmpty() || title == appLabel)) return null
        return MessageContent(
            title = clip(title, MAX_TEXT_LENGTH),
            body = clip(body, MAX_TEXT_LENGTH),
            sender = "",
            isGroup = input.isGroup,
            isChat = false,
            fromSelf = false,
            time = 0L,
            counter = clean(input.counter),
        )
    }

    /**
     * What a chat is called in every notification it sends. The shown title is not enough: Telegram adds the
     * number of new messages to the name of a group, and after your own reply the last line carries your name.
     */
    fun chatName(input: NotificationText, content: MessageContent): String {
        val partner = if (content.isGroup) null else input.chat.lastOrNull { !it.fromSelf }?.sender
        return stripWhatsAppCounter(clean(partner).ifEmpty { content.title })
    }

    /** Tells chat lines apart without keeping their text. */
    fun lineKeys(chat: List<ChatLine>): List<Int> =
        chat.map { listOf(it.sender, it.text, it.mimeType, it.time).hashCode() }

    fun signature(content: MessageContent): String {
        val text = "${stripFormatExceptJoiners(content.title)}\u0000${stripFormatExceptJoiners(content.body)}"
        return if (content.counter.isEmpty()) text else "$text\u0000${content.counter}"
    }

    fun clip(value: String, max: Int): String {
        if (max <= 0) return ""
        if (value.length <= max) return value
        var cut = (max - 1).coerceAtLeast(0)
        if (cut > 0 && Character.isHighSurrogate(value[cut - 1])) {
            cut--
        }
        while (cut > 0 && value[cut - 1] == '\u200D') {
            cut--
        }
        return value.substring(0, cut) + "…"
    }

    private fun heading(input: NotificationText, raw: CharSequence?): String {
        val cleaned = clean(raw)
        return if (input.packageName in WHATSAPP_PACKAGES) stripWhatsAppCounter(cleaned) else cleaned
    }

    private fun messageBody(input: NotificationText, raw: CharSequence?): String {
        val cleaned = clean(raw)
        return if (input.packageName == WECHAT_PACKAGE) stripWeChatCounter(cleaned) else stripCounter(cleaned, input.counter)
    }

    private fun stripCounter(value: String, counter: String?): String {
        val prefix = clean(counter)
        if (prefix.isEmpty() || !value.startsWith(prefix)) return value
        return clean(value.substring(prefix.length)).ifEmpty { value }
    }

    /** The number a text starts with, also as "[4", or null when it is not a count of several messages. */
    fun leadingCount(value: String?): Int? {
        val text = clean(value).removePrefix("[")
        val digits = text.takeWhile { it in '0'..'9' }
        if (digits.length !in 1..MAX_COUNTER_DIGITS) return null
        return digits.toInt().takeIf { it > 1 }
    }

    /**
     * Parses WeChat's explicit unread counter prefix `"[N条]..."` (where N >= 2 and real text follows).
     * Returns null for ordinary numbers at the start of a message.
     */
    fun weChatLeadingCount(value: String?): Int? {
        val text = clean(value)
        if (text.length < 4 || text[0] != '[') return null
        var i = 1
        while (i < text.length && Character.isDigit(text[i]) && i - 1 <= MAX_COUNTER_DIGITS) {
            i++
        }
        val digits = i - 1
        if (digits !in 1..MAX_COUNTER_DIGITS) return null
        if (i + 1 >= text.length || text[i] != '\u6761' || text[i + 1] != ']') return null
        if (clean(text.substring(i + 2)).isEmpty()) return null
        return text.substring(1, i).toIntOrNull()?.takeIf { it > 1 }
    }

    /**
     * WeChat prefixes unread counts to notification text, e.g. "[3条]你好".
     * Only applied to `com.tencent.mm` and only when real text follows the prefix.
     */
    private fun stripWeChatCounter(value: String): String {
        if (value.length < 4 || value[0] != '[') return value
        var i = 1
        while (i < value.length && Character.isDigit(value[i]) && i - 1 <= MAX_COUNTER_DIGITS) {
            i++
        }
        val digits = i - 1
        if (digits !in 1..MAX_COUNTER_DIGITS) return value
        if (i + 1 >= value.length || value[i] != '\u6761' || value[i + 1] != ']') return value
        val rest = clean(value.substring(i + 2))
        return rest.ifEmpty { value }
    }

    /**
     * WhatsApp appends the number of unread messages to the chat name: "Aile (3 mesaj)", "家庭（3条消息）".
     * Names that merely contain parentheses stay whole: "Veliler (4. sınıf)", "Okul (3B)", "Tatil (2024)".
     *
     * Parsed by hand so that the phone and the unit tests cannot differ in regular expression support.
     */
    private fun stripWhatsAppCounter(value: String): String {
        if (value.isEmpty() || value.last() != ')' && value.last() != '\uFF09') return value
        val open = maxOf(value.lastIndexOf('('), value.lastIndexOf('\uFF08'))
        if (open <= 0) return value

        var i = open + 1
        while (isSpaceOrBidiMark(value[i])) i++
        val firstDigit = i
        var count = 0
        while (Character.isDigit(value[i]) && i - firstDigit <= MAX_COUNTER_DIGITS) {
            count = count * 10 + Character.digit(value[i], 10)
            i++
        }
        if (i - firstDigit !in 1..MAX_COUNTER_DIGITS || count < 2) return value

        val afterDigits = i
        while (isSpaceOrBidiMark(value[i])) i++
        val word = value.codePointAt(i)
        val isCounter = Character.isLetter(word) && (i > afterDigits || isWrittenWithoutSpaces(word))
        if (!isCounter) return value
        return clean(value.substring(0, open)).ifEmpty { value }
    }

    private fun isSpaceOrBidiMark(c: Char): Boolean = c == ' ' || isEdgeBidiMark(c)

    private fun isWrittenWithoutSpaces(codePoint: Int): Boolean = when (Character.UnicodeScript.of(codePoint)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        -> true
        else -> false
    }

    private fun isWhitespaceOrBreak(c: Char): Boolean {
        return Character.isWhitespace(c) || Character.isSpaceChar(c)
    }

    private fun isEdgeBidiMark(c: Char): Boolean {
        return c == '\u200E' ||
            c == '\u200F' ||
            c == '\u061C' ||
            c in '\u202A'..'\u202E' ||
            c in '\u2066'..'\u2069'
    }

    private fun hasVisibleChar(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 0x00A0 || cp == 0x2028 || cp == 0x2029 || Character.isWhitespace(cp)) {
                continue
            }
            val type = Character.getType(cp)
            if (type == Character.FORMAT.toInt() || type == Character.CONTROL.toInt()) {
                continue
            }
            return true
        }
        return false
    }

    private fun stripFormatExceptJoiners(text: String): String {
        if (text.isEmpty()) return ""
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            if (cp == 0x200C || cp == 0x200D || Character.getType(cp) != Character.FORMAT.toInt()) {
                sb.append(text, i, i + count)
            }
            i += count
        }
        return sb.toString()
    }
}
