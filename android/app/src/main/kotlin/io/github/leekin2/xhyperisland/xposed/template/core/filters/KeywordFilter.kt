package io.github.leekin2.xhyperisland.xposed.template.core.filters

import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.logDebug
import io.github.leekin2.xhyperisland.xposed.template.core.models.NotifData

object KeywordFilter {

    private const val TAG = "HyperIsland[KeywordFilter]"
    private const val GROUP_SUMMARY_TITLE = "新消息 GroupSummary"
    private const val GROUP_SUMMARY_BODY = "你有一条新消息"

    fun shouldBlock(data: NotifData): Boolean =
        shouldBlock(data.pkg, data.channelId, data.title, data.subtitle)

    fun shouldBlock(pkg: String, channelId: String, title: String, body: String): Boolean {
        val normalizedTitle = normalizeNotificationText(title)
        val normalizedSubtitle = normalizeNotificationText(body)
        if (normalizedTitle == GROUP_SUMMARY_TITLE && normalizedSubtitle == GROUP_SUMMARY_BODY) {
            return true
        }

        val mode = ConfigManager.getString(
            "pref_channel_filter_mode_${pkg}_$channelId",
            "blacklist"
        )

        val whitelistStr = ConfigManager.getString(
            "pref_channel_filter_whitelist_keywords_${pkg}_$channelId"
        )
        val blacklistStr = ConfigManager.getString(
            "pref_channel_filter_blacklist_keywords_${pkg}_$channelId"
        )

        val whitelistKeywords = whitelistStr
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val blacklistKeywords = blacklistStr
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val result = isExcluded(mode, whitelistKeywords, blacklistKeywords, title, body)
        if (result) {
            logDebug(TAG) { "$pkg/$channelId blocked: mode=$mode" }
        }

        return result
    }

    /** Compares letter by letter ignoring case, so "indirim" also finds "İNDİRİM" and "satış" finds "SATIŞ". */
    internal fun isExcluded(
        mode: String,
        whitelist: List<String>,
        blacklist: List<String>,
        title: String,
        body: String,
    ): Boolean {
        if (whitelist.isEmpty() && blacklist.isEmpty()) return false
        fun matches(keyword: String) =
            title.contains(keyword, ignoreCase = true) || body.contains(keyword, ignoreCase = true)
        if (blacklist.any(::matches)) return true
        return mode == "whitelist" && whitelist.none(::matches)
    }

    private fun normalizeNotificationText(value: String): String = value
        .replace('\u00A0', ' ')
        .replace("\u200B", "")
        .replace(Regex("\\s+"), " ")
        .trim()
}
