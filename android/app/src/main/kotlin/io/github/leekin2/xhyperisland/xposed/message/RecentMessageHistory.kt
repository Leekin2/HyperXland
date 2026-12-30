package io.github.leekin2.xhyperisland.xposed.message

import io.github.leekin2.xhyperisland.xposed.reply.ChatIdentity
import java.util.Locale

/**
 * Bounded, strictly in-memory store of recent unread message lines per chat notification.
 *
 * - Never persisted to disk and never logged.
 * - Prefers the notification's own [NotificationText.chat] (MessagingStyle) lines after the user's
 *   last sent message (`fromSelf == true`) and after the last observed read/dismiss message
 *   timestamp (the newest message `time` seen on the dismissed notification, never phone wall
 *   clock), falling back to keeping the newest non-self non-OTP line if filtering empties the list.
 * - Never stores or returns lines containing verification/OTP codes (regardless of `pref_copy_code`).
 * - Falls back to a small per-chat buffer for single-line chat apps (such as WeChat) only when the
 *   chat has a reliable [ChatIdentity]; if identity is ambiguous or generic, returns only the latest
 *   message.
 * - Supports a short soft-delete window on `REASON_APP_CANCEL` so apps that cancel-and-repost on
 *   each message do not lose their buffer, carrying the dismissed chat's own identity and enforcing
 *   the monotonic timestamp window on subsequent posts.
 */
class RecentMessageHistory(
    private val maxChats: Int = MAX_CHATS,
    private val maxLinesPerChat: Int = MAX_STORED_LINES,
) {
    data class Entry(
        val sender: String,
        val text: String,
        val time: Long = 0L,
        val counterHint: Int? = null,
        val postTime: Long = 0L,
    )

    data class Snapshot(
        val cardLines: List<String>,
        val boxLines: List<String>,
    )

    private data class Bucket(
        val packageName: String,
        val identity: ChatIdentity,
        val lines: ArrayList<Entry>,
        var lastCounterHint: Int? = null,
        var softRemovedAtMonoMs: Long = 0L,
    )

    private data class KnownChat(
        val packageName: String,
        val identity: ChatIdentity,
        val maxMessageTime: Long = 0L,
    )

    private data class SoftRemoval(
        val monoMs: Long,
        val packageName: String?,
        val identity: ChatIdentity?,
        val maxMessageTime: Long,
    )

    private data class KeyReadMark(
        val packageName: String,
        val identity: ChatIdentity,
        val maxMessageTime: Long,
    )

    private val buckets = object : LinkedHashMap<String, Bucket>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bucket>?): Boolean =
            size > maxChats
    }

    private val pendingSoftRemovals = object : LinkedHashMap<String, SoftRemoval>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SoftRemoval>?): Boolean =
            size > maxChats * 2
    }

    private val knownChats = object : LinkedHashMap<String, KnownChat>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KnownChat>?): Boolean =
            size > maxChats * 2
    }

    /** Used strictly when a chat has no `shortcutId`, always verified by `(packageName, identity)`. */
    private val lastReadByKey = object : LinkedHashMap<String, KeyReadMark>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KeyReadMark>?): Boolean =
            size > maxChats * 2
    }

    /** Authoritative read mark when a chat has a non-blank `shortcutId`. */
    private val lastReadByShortcut = object : LinkedHashMap<String, Long>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > maxChats * 2
    }

    @Synchronized
    fun record(
        key: String,
        packageName: String,
        identity: ChatIdentity,
        input: NotificationText,
        content: MessageContent,
        mediaLabel: (MediaKind) -> String,
        isChat: Boolean = true,
        postTime: Long = 0L,
        gateRepeated: Boolean = false,
        nowMonoMs: Long = 0L,
    ): Snapshot {
        // 1. Resolve any pending soft-delete BEFORE overwriting knownChats[key] so an expired
        // soft-delete of Chat A marks Chat A (never the newly arriving Chat B) as read.
        val pending = pendingSoftRemovals[key]
        if (pending != null) {
            val withinWindow = nowMonoMs > 0L && pending.monoMs > 0L &&
                (nowMonoMs - pending.monoMs) in 0L..SOFT_DELETE_WINDOW_MS
            pendingSoftRemovals.remove(key)
            if (withinWindow) {
                buckets[key]?.let { bucket ->
                    if (bucket.packageName == packageName && isSameChatForHistory(bucket.identity, identity)) {
                        bucket.softRemovedAtMonoMs = 0L
                    } else {
                        buckets.remove(key)
                    }
                }
            } else {
                buckets.remove(key)
                if (pending.maxMessageTime > 0L) {
                    markReadLocked(key, pending.packageName, pending.identity, pending.maxMessageTime)
                }
            }
        }

        // 2. Track the newest message-owned timestamp seen on this notification (never wall clock).
        val observedMaxTime = maxObservedMessageTime(input, content)
        val prevKnown = knownChats[key]
        val mergedMaxTime = if (
            prevKnown != null &&
            prevKnown.packageName == packageName &&
            isSameChatForHistory(prevKnown.identity, identity)
        ) {
            maxOf(prevKnown.maxMessageTime, observedMaxTime)
        } else {
            observedMaxTime
        }
        knownChats[key] = KnownChat(
            packageName = packageName,
            identity = identity,
            maxMessageTime = mergedMaxTime,
        )

        if (content.fromSelf) {
            pendingSoftRemovals.remove(key)
            buckets.remove(key)
            if (mergedMaxTime > 0L) {
                markReadLocked(key, packageName, identity, mergedMaxTime)
            }
            return Snapshot(emptyList(), emptyList())
        }

        val currentContainsCode = isOtpLine(content.title, content.sender, content.body)
        if (currentContainsCode) {
            // Never record OTP lines into the history buffer; leave the current code message's own display untouched.
            if (input.chat.isNotEmpty()) {
                buckets.remove(key)
            }
            return Snapshot(emptyList(), emptyList())
        }

        val cleanAppLabel = MessageText.clean(input.appLabel)
        val hasReliableIdentity = hasReliableChatIdentity(identity, cleanAppLabel, isChat)

        val entries: List<Entry> = when {
            input.chat.isNotEmpty() -> {
                val readCutoff = lastReadCutoffLocked(key, packageName, identity)
                val unread = extractUnreadMessagingLines(input, content.title, readCutoff, mediaLabel)
                buckets.remove(key)
                unread
            }
            !hasReliableIdentity -> {
                buckets.remove(key)
                singleEntry(content, input, postTime)
            }
            else -> updateSingleLineBuffer(
                key = key,
                packageName = packageName,
                identity = identity,
                input = input,
                content = content,
                postTime = postTime,
                gateRepeated = gateRepeated,
                nowMonoMs = nowMonoMs,
            )
        }

        val cardLines = formatLines(
            entries = entries,
            isGroup = content.isGroup,
            chatTitle = content.title,
            maxLines = CARD_MAX_LINES,
            maxCharsPerLine = CARD_LINE_MAX_CHARS,
        )
        val boxLines = formatLines(
            entries = entries,
            isGroup = content.isGroup,
            chatTitle = content.title,
            maxLines = BOX_MAX_LINES,
            maxCharsPerLine = BOX_LINE_MAX_CHARS,
        )
        return Snapshot(cardLines = cardLines, boxLines = boxLines)
    }

    /**
     * Soft-removes [key] (used for `REASON_APP_CANCEL` / `REASON_APP_CANCEL_ALL`): preserves the
     * buffer for up to [SOFT_DELETE_WINDOW_MS] if the same chat immediately reposts, otherwise
     * drops the buffer and records the dismissed chat's newest seen message timestamp.
     */
    @Synchronized
    fun softRemove(key: String, nowMonoMs: Long) {
        if (nowMonoMs <= 0L) {
            remove(key)
            return
        }
        val known = knownChats[key]
        val bucket = buckets[key]
        val pkg = known?.packageName ?: bucket?.packageName
        val id = known?.identity ?: bucket?.identity
        val maxTime = maxOf(
            known?.maxMessageTime ?: 0L,
            bucket?.lines?.maxOfOrNull { it.time } ?: 0L,
        )
        pendingSoftRemovals[key] = SoftRemoval(
            monoMs = nowMonoMs,
            packageName = pkg,
            identity = id,
            maxMessageTime = maxTime,
        )
        bucket?.softRemovedAtMonoMs = nowMonoMs
    }

    /** Timer cleanup companion to [softRemove]; no-op if a matching repost already refreshed the key. */
    @Synchronized
    fun expireSoftRemoval(key: String, tokenMonoMs: Long) {
        val pending = pendingSoftRemovals[key]
        if (pending != null && pending.monoMs == tokenMonoMs) {
            pendingSoftRemovals.remove(key)
            if (pending.maxMessageTime > 0L) {
                markReadLocked(key, pending.packageName, pending.identity, pending.maxMessageTime)
            }
        }
        val bucket = buckets[key]
        if (bucket != null && bucket.softRemovedAtMonoMs == tokenMonoMs) {
            buckets.remove(key)
        }
    }

    /**
     * Immediately clears [key] (user cancel, click, or reply sent) and records the dismissed
     * notification's newest seen message timestamp (never wall clock; no mark if none was seen).
     */
    @Synchronized
    fun remove(key: String) {
        pendingSoftRemovals.remove(key)
        val removedBucket = buckets.remove(key)
        val known = knownChats[key]
        val pkg = known?.packageName ?: removedBucket?.packageName
        val id = known?.identity ?: removedBucket?.identity
        val maxTime = maxOf(
            known?.maxMessageTime ?: 0L,
            removedBucket?.lines?.maxOfOrNull { it.time } ?: 0L,
        )
        if (maxTime > 0L) {
            markReadLocked(key, pkg, id, maxTime)
        }
    }

    @Synchronized
    fun clear() {
        buckets.clear()
        pendingSoftRemovals.clear()
        knownChats.clear()
        lastReadByKey.clear()
        lastReadByShortcut.clear()
    }

    @Synchronized
    fun size(): Int = buckets.size

    private fun maxObservedMessageTime(input: NotificationText, content: MessageContent): Long {
        var maxTime = content.time.coerceAtLeast(0L)
        for (line in input.chat) {
            if (line.time > maxTime) maxTime = line.time
        }
        return maxTime
    }

    private fun markReadLocked(
        key: String,
        packageName: String?,
        identity: ChatIdentity?,
        messageTime: Long,
    ) {
        if (messageTime <= 0L || packageName.isNullOrBlank() || identity == null) return
        val shortKey = shortcutKey(packageName, identity)
        if (shortKey != null) {
            // When shortcutId exists, store strictly under shortcutId so shared keys never leak across chats.
            val prev = lastReadByShortcut[shortKey] ?: 0L
            if (messageTime > prev) lastReadByShortcut[shortKey] = messageTime
            return
        }
        val prevMark = lastReadByKey[key]
        val nextTime = if (
            prevMark != null &&
            prevMark.packageName == packageName &&
            isSameChatForHistory(prevMark.identity, identity)
        ) {
            maxOf(prevMark.maxMessageTime, messageTime)
        } else {
            messageTime
        }
        lastReadByKey[key] = KeyReadMark(
            packageName = packageName,
            identity = identity,
            maxMessageTime = nextTime,
        )
    }

    private fun lastReadCutoffLocked(key: String, packageName: String, identity: ChatIdentity): Long {
        val shortKey = shortcutKey(packageName, identity)
        if (shortKey != null) {
            // Strict isolation: when shortcutId is present, ignore key-scoped marks completely.
            return lastReadByShortcut[shortKey] ?: 0L
        }
        val mark = lastReadByKey[key] ?: return 0L
        return if (mark.packageName == packageName && isSameChatForHistory(mark.identity, identity)) {
            mark.maxMessageTime
        } else {
            0L
        }
    }

    private fun shortcutKey(packageName: String?, identity: ChatIdentity?): String? {
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return null
        val shortcut = identity?.shortcutId?.takeIf { it.isNotBlank() } ?: return null
        return "$pkg\u0000$shortcut"
    }

    private fun extractUnreadMessagingLines(
        input: NotificationText,
        chatTitle: String,
        readCutoffMessageTime: Long,
        mediaLabel: (MediaKind) -> String,
    ): List<Entry> {
        val chat = input.chat
        val lastSelfIndex = chat.indexOfLast { it.fromSelf }
        val slice = if (lastSelfIndex >= 0) chat.subList(lastSelfIndex + 1, chat.size) else chat
        if (slice.isEmpty()) return emptyList()

        val candidates = ArrayList<Entry>(slice.size)
        for (line in slice) {
            if (line.fromSelf) continue
            val sender = MessageText.clean(line.sender)
            var body = MessageText.clean(line.text)
            if (body.isEmpty()) {
                body = MessageText.mediaKindFor(line.mimeType)?.let { MessageText.clean(mediaLabel(it)) }.orEmpty()
            }
            if (body.isEmpty() && input.hasPicture) {
                body = MessageText.clean(mediaLabel(MediaKind.PHOTO))
            }
            if (body.isEmpty()) continue
            if (isOtpLine(chatTitle, sender, body)) continue
            candidates += Entry(sender = sender, text = body, time = line.time)
        }
        if (candidates.isEmpty()) return emptyList()

        val filtered = if (readCutoffMessageTime > 0L) {
            candidates.filter { it.time <= 0L || it.time > readCutoffMessageTime }
        } else {
            candidates
        }
        // Never drop the newest non-self, non-OTP message if clock skew or identical timestamps emptied the list.
        val out = if (filtered.isNotEmpty()) filtered else listOf(candidates.last())
        return if (out.size > maxLinesPerChat) out.takeLast(maxLinesPerChat) else out
    }

    private fun singleEntry(content: MessageContent, input: NotificationText, postTime: Long): List<Entry> {
        val rawBody = stripOwnSenderPrefix(content.body, content.sender, content.isGroup)
        val cleanBody = MessageText.clean(rawBody)
        if (cleanBody.isEmpty()) return emptyList()
        if (isOtpLine(content.title, content.sender, cleanBody)) return emptyList()
        val counterHint = extractCounterHint(input)
        return listOf(
            Entry(
                sender = MessageText.clean(content.sender),
                text = cleanBody,
                time = content.time,
                counterHint = counterHint,
                postTime = postTime,
            ),
        )
    }

    private fun updateSingleLineBuffer(
        key: String,
        packageName: String,
        identity: ChatIdentity,
        input: NotificationText,
        content: MessageContent,
        postTime: Long,
        gateRepeated: Boolean,
        nowMonoMs: Long,
    ): List<Entry> {
        val counterHint = extractCounterHint(input)
        val parsed = parseSingleLine(content)
        if (parsed == null) {
            buckets.remove(key)
            return emptyList()
        }
        val incoming = parsed.copy(
            time = content.time,
            counterHint = counterHint,
            postTime = postTime,
        )

        val existing = buckets[key]?.takeUnless { bucket ->
            bucket.softRemovedAtMonoMs > 0L &&
                (nowMonoMs <= 0L || (nowMonoMs - bucket.softRemovedAtMonoMs) !in 0L..SOFT_DELETE_WINDOW_MS)
        }
        val sameChat = existing != null &&
            existing.packageName == packageName &&
            isSameChatForHistory(existing.identity, identity)

        if (!sameChat) {
            val fresh = Bucket(
                packageName = packageName,
                identity = identity,
                lines = arrayListOf(incoming),
                lastCounterHint = counterHint,
            )
            buckets[key] = fresh
            return fresh.lines.toList()
        }

        val bucket = existing!!
        bucket.softRemovedAtMonoMs = 0L
        val lines = bucket.lines
        val prevCounter = bucket.lastCounterHint
        val last = lines.lastOrNull()

        when {
            last == null -> lines.add(incoming)
            last.sender == incoming.sender && last.text == incoming.text -> {
                if (gateRepeated) {
                    // Explicit repeat/rebuild/silent repost from MessageGate: never append a second copy.
                } else if (counterHint != null && prevCounter != null) {
                    when {
                        counterHint > prevCounter -> appendBounded(lines, incoming)
                        counterHint < prevCounter -> trimToCount(lines, counterHint)
                        else -> Unit
                    }
                } else {
                    val timeAdvanced = incoming.time > 0L && last.time > 0L && incoming.time > last.time
                    val postAdvanced = postTime > 0L && last.postTime > 0L &&
                        postTime - last.postTime >= SAME_TEXT_MIN_GAP_MS
                    if (timeAdvanced || postAdvanced) {
                        appendBounded(lines, incoming)
                    }
                }
            }
            // Same non-zero timestamp & sender with changed text: edit in place.
            incoming.time > 0L &&
                last.time == incoming.time &&
                last.sender == incoming.sender &&
                last.text != incoming.text -> {
                lines[lines.lastIndex] = incoming
            }
            // Unread counter decreased (e.g., a message was deleted/recalled): shrink rather than append.
            counterHint != null && prevCounter != null && counterHint < prevCounter -> {
                trimToCount(lines, counterHint)
                if (lines.lastOrNull()?.let { it.sender == incoming.sender && it.text == incoming.text } != true) {
                    if (lines.isNotEmpty() && lines.size >= counterHint) {
                        lines[lines.lastIndex] = incoming
                    } else {
                        lines.add(incoming)
                    }
                }
            }
            else -> appendBounded(lines, incoming)
        }
        bucket.lastCounterHint = counterHint
        return lines.toList()
    }

    private fun appendBounded(lines: ArrayList<Entry>, incoming: Entry) {
        lines.add(incoming)
        while (lines.size > maxLinesPerChat) {
            lines.removeAt(0)
        }
    }

    private fun trimToCount(lines: ArrayList<Entry>, targetCount: Int) {
        val cap = targetCount.coerceIn(1, maxLinesPerChat)
        while (lines.size > cap) {
            lines.removeAt(0)
        }
    }

    private fun parseSingleLine(content: MessageContent): Entry? {
        val cleanBody = MessageText.clean(content.body)
        if (cleanBody.isEmpty()) return null
        val explicitSender = MessageText.clean(content.sender)
        if (explicitSender.isNotEmpty()) {
            val stripped = stripOwnSenderPrefix(cleanBody, explicitSender, content.isGroup)
            return Entry(sender = explicitSender, text = stripped.ifEmpty { cleanBody })
        }
        if (content.isGroup) {
            val colon = cleanBody.indexOf(": ")
            if (colon in 1..40) {
                val parsedSender = MessageText.clean(cleanBody.substring(0, colon))
                val parsedText = MessageText.clean(cleanBody.substring(colon + 2))
                if (parsedSender.isNotEmpty() && parsedText.isNotEmpty()) {
                    return Entry(sender = parsedSender, text = parsedText)
                }
            }
        }
        return Entry(sender = "", text = cleanBody)
    }

    private fun stripOwnSenderPrefix(body: String, sender: String, isGroup: Boolean): String {
        if (!isGroup || sender.isEmpty()) return body
        val prefix = "$sender:"
        if (!body.startsWith(prefix)) return body
        return MessageText.clean(body.substring(prefix.length)).ifEmpty { body }
    }

    /**
     * Reads unread counts strictly from verified counter sources:
     * Xiaomi SMS (`input.counter`) and WeChat (`com.tencent.mm` `"[N条]..."`).
     * Never mistakes ordinary leading numbers in message text for an unread count.
     */
    private fun extractCounterHint(input: NotificationText): Int? {
        MessageText.leadingCount(input.counter)?.let { return it }
        if (input.packageName == MessageText.WECHAT_PACKAGE) {
            MessageText.weChatLeadingCount(input.text)?.let { return it }
        }
        return null
    }

    private fun isOtpLine(title: String, sender: String, body: String): Boolean {
        if (body.isBlank()) return false
        if (CodeFinder.find(title, body) != null) return true
        if (sender.isNotBlank() && sender != title && CodeFinder.find(sender, body) != null) return true
        return false
    }

    companion object {
        const val MAX_CHATS = 64
        const val MAX_STORED_LINES = 5
        const val CARD_MAX_LINES = 3
        const val BOX_MAX_LINES = 5
        const val CARD_LINE_MAX_CHARS = 96
        const val BOX_LINE_MAX_CHARS = 180
        const val SOFT_DELETE_WINDOW_MS = 2_000L
        const val SAME_TEXT_MIN_GAP_MS = 2_000L

        const val EXTRA_MULTILINE_CARD = "hyperisland_multiline_card"

        private val GENERIC_TITLES = setOf(
            "new message",
            "new messages",
            "message",
            "messages",
            "notification",
            "notifications",
            "unread message",
            "unread messages",
            "yeni mesaj",
            "yeni mesajlar",
            "mesaj",
            "mesajlar",
            "bildirim",
            "bildirimler",
            "okunmamış mesaj",
            "okunmamış mesajlar",
            "新消息",
            "未读消息",
            "新通知",
            "neue nachricht",
            "neue nachrichten",
            "nuevo mensaje",
            "nuevos mensajes",
            "nouveau message",
            "nouveaux messages",
            "nova mensagem",
            "novas mensagens",
            "новое сообщение",
            "новые сообщения",
            "رسالة جديدة",
            "رسائل جديدة",
            "新しいメッセージ",
            "pesan baru",
            "नया संदेश",
            "নতুন বার্তা",
        )

        private val GENERIC_COUNT_TITLE_REGEX = Regex(
            "^\\d+\\s*(?:new\\s+)?(?:messages?|notifications?|chats?|unread|yeni\\s+mesaj(?:lar)?|mesaj(?:lar)?|bildirim(?:ler)?|条(?:新)?消息|件の(?:新着)?メッセージ|neue\\s+nachrichten?|nuevos?\\s+mensajes?|nouveaux?\\s+messages?|novas?\\s+mensagens?|новых?\\s+сообщени\\p{L}*|رسائل?\\s*جديدة?|pesan\\s+baru)$",
            RegexOption.IGNORE_CASE,
        )

        internal fun isGenericTitle(rawTitle: String): Boolean {
            val normalized = MessageText.clean(rawTitle).lowercase(Locale.ROOT)
            if (normalized.isEmpty()) return true
            if (normalized in GENERIC_TITLES) return true
            return GENERIC_COUNT_TITLE_REGEX.matches(normalized)
        }

        internal fun hasReliableChatIdentity(
            identity: ChatIdentity,
            cleanAppLabel: String,
            isChat: Boolean,
        ): Boolean {
            if (!identity.shortcutId.isNullOrBlank()) return true
            if (!isChat) return false
            val name = MessageText.clean(identity.name)
            if (name.isEmpty() || name == cleanAppLabel) return false
            return !isGenericTitle(name)
        }

        /**
         * Strict chat equality for history accumulation: if only one side provides a `shortcutId`,
         * treat as ambiguous (never merge) so different chats cannot collide on a shared key.
         */
        internal fun isSameChatForHistory(a: ChatIdentity, b: ChatIdentity): Boolean {
            val aShort = a.shortcutId?.takeIf { it.isNotBlank() }
            val bShort = b.shortcutId?.takeIf { it.isNotBlank() }
            if (aShort != null || bShort != null) {
                return aShort != null && bShort != null && aShort == bShort
            }
            return a.isSameChatAs(b) == true
        }

        /**
         * Formats the newest [maxLines] entries (oldest dropped, newest at bottom).
         * In group chats, prefixes `"Sender: text"` only when the sender changes from the previous
         * displayed line so consecutive messages from the same person show their name once.
         */
        fun formatLines(
            entries: List<Entry>,
            isGroup: Boolean,
            chatTitle: String,
            maxLines: Int,
            maxCharsPerLine: Int,
        ): List<String> {
            if (entries.isEmpty() || maxLines <= 0) return emptyList()
            val tail = if (entries.size > maxLines) entries.takeLast(maxLines) else entries
            val cleanTitle = MessageText.clean(chatTitle)
            val result = ArrayList<String>(tail.size)
            var lastShownSender: String? = null
            for (entry in tail) {
                val text = MessageText.clean(entry.text)
                if (text.isEmpty()) continue
                val sender = MessageText.clean(entry.sender)
                val formatted = if (isGroup && sender.isNotEmpty() && sender != cleanTitle) {
                    if (sender == lastShownSender) {
                        text
                    } else {
                        lastShownSender = sender
                        "$sender: $text"
                    }
                } else {
                    lastShownSender = null
                    text
                }
                result += MessageText.clip(formatted, maxCharsPerLine)
            }
            return result
        }

        /** Escapes each line for HyperOS `Html.fromHtml` and joins them with `<br>`. */
        fun formatCardHtml(lines: List<String>): String {
            if (lines.isEmpty()) return ""
            return lines.joinToString("<br>") { escapeHtml(it) }
        }

        internal fun escapeHtml(text: String): String {
            val sb = StringBuilder(text.length + 8)
            for (c in text) {
                when (c) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }
    }
}
