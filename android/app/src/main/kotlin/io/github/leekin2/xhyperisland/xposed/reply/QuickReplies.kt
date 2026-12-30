package io.github.leekin2.xhyperisland.xposed.reply

import android.content.Context
import io.github.leekin2.xhyperisland.R
import org.json.JSONArray

/**
 * Pure sanitization, serialization, and localized defaults for island quick replies.
 *
 * Keeps at most [MAX_COUNT] non-empty single-line replies of at most [MAX_LENGTH] UTF-16 chars
 * without splitting surrogate pairs. Never logs user text.
 */
object QuickReplies {

    const val MAX_COUNT = 3
    const val MAX_LENGTH = 60
    const val OPEN_GUARD_MS = 400L
    private const val MODULE_PKG = "io.github.leekin2.xhyperisland"
    private val FALLBACK_DEFAULTS = listOf("OK", "On my way", "Call you later")

    fun sanitizeItem(raw: String): String? {
        val cleaned = stripBreaksAndControls(raw).trim()
        if (cleaned.isEmpty()) return null
        val bounded = truncateSafely(cleaned, MAX_LENGTH).trim()
        return bounded.ifEmpty { null }
    }

    /** Cleans live text-field input without trimming spaces the user may still be typing. */
    fun sanitizeDraftInput(raw: String): String =
        truncateSafely(stripBreaksAndControls(raw), MAX_LENGTH)

    fun sanitizeList(items: Iterable<String>): List<String> =
        items.asSequence().mapNotNull(::sanitizeItem).take(MAX_COUNT).toList()

    fun encode(items: Iterable<String>): String {
        val array = JSONArray()
        sanitizeList(items).forEach(array::put)
        return array.toString()
    }

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val extracted = ArrayList<String>(array.length().coerceAtMost(MAX_COUNT * 2))
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            if (item is String) extracted += item
        }
        return sanitizeList(extracted)
    }

    /** Validates and normalizes an imported backup string; returns null when the JSON is invalid. */
    fun validateEncoded(raw: String): String? {
        if (raw.isBlank()) return encode(emptyList())
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val extracted = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            if (item !is String) return null
            extracted += item
        }
        return encode(extracted)
    }

    fun defaults(context: Context): List<String> =
        defaultsForPackage(context.packageName, context::getString)

    internal fun defaultsForPackage(packageName: String, loadString: (Int) -> String): List<String> {
        if (packageName != MODULE_PKG) return FALLBACK_DEFAULTS
        return sanitizeList(
            listOf(
                runCatching { loadString(R.string.island_quick_reply_default_1) }.getOrDefault(FALLBACK_DEFAULTS[0]),
                runCatching { loadString(R.string.island_quick_reply_default_2) }.getOrDefault(FALLBACK_DEFAULTS[1]),
                runCatching { loadString(R.string.island_quick_reply_default_3) }.getOrDefault(FALLBACK_DEFAULTS[2]),
            ),
        )
    }

    internal fun shouldRebuildPills(
        previousChat: Long?,
        previousItems: List<String>,
        previousRtl: Boolean?,
        nextChat: Long,
        nextItems: List<String>,
        nextRtl: Boolean,
        hasViews: Boolean,
    ): Boolean =
        !(hasViews && previousChat == nextChat && previousItems == nextItems && previousRtl == nextRtl)

    internal fun initialScrollX(isRtl: Boolean, contentWidth: Int, viewportWidth: Int): Int =
        if (isRtl) (contentWidth - viewportWidth).coerceAtLeast(0) else 0

    private fun stripBreaksAndControls(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        var lastWasBreakSpace = false
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            val step = Character.charCount(cp)
            when {
                isLineBreak(cp) -> {
                    if (out.isNotEmpty() && !lastWasBreakSpace && out[out.length - 1] != ' ') {
                        out.append(' ')
                    }
                    lastWasBreakSpace = true
                }
                Character.isISOControl(cp) -> Unit
                else -> {
                    out.appendCodePoint(cp)
                    lastWasBreakSpace = false
                }
            }
            i += step
        }
        return out.toString()
    }

    private fun isLineBreak(cp: Int): Boolean =
        cp == '\n'.code || cp == '\r'.code || cp == 0x0085 || cp == 0x2028 || cp == 0x2029

    private fun truncateSafely(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        var end = maxLength
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) {
            end--
        }
        return text.substring(0, end)
    }
}

/**
 * Monotonic-time tap guard for quick reply pills in [ReplyBox].
 *
 * Rejects accidental taps during the first [openGuardMs] (400 ms) after the box opens or switches
 * to a different chat, rejects taps targeting a stale chat id, and locks pills after the first
 * accepted tap so rapid double-taps can never trigger duplicate sends.
 */
internal class QuickReplyTapGuard(
    private val openGuardMs: Long = QuickReplies.OPEN_GUARD_MS,
) {
    private var activeChat: Long = 0L
    private var openedAtMs: Long = 0L
    private var hasOpened: Boolean = false
    private var locked: Boolean = false

    @Synchronized
    fun onBoxShown(chat: Long, nowMs: Long) {
        activeChat = chat
        openedAtMs = nowMs
        hasOpened = true
        locked = false
    }

    @Synchronized
    fun onChatUpdated(chat: Long, nowMs: Long) {
        if (!hasOpened || chat != activeChat) {
            activeChat = chat
            openedAtMs = nowMs
            hasOpened = true
            locked = false
        }
    }

    @Synchronized
    fun tryConsumeTap(chat: Long, nowMs: Long): Boolean {
        if (!hasOpened || locked || chat != activeChat) return false
        val elapsed = nowMs - openedAtMs
        if (elapsed < 0L || elapsed < openGuardMs) return false
        locked = true
        return true
    }

    @Synchronized
    fun rearm(chat: Long, nowMs: Long): Boolean {
        if (!hasOpened || chat != activeChat) return false
        openedAtMs = nowMs
        locked = false
        return true
    }

    @Synchronized
    fun lock() {
        locked = true
    }

    @Synchronized
    fun isLocked(): Boolean = locked

    @Synchronized
    fun reset() {
        activeChat = 0L
        openedAtMs = 0L
        hasOpened = false
        locked = false
    }
}
