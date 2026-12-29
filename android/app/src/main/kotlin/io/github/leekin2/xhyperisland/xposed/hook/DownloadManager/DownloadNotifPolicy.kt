package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.data.AppLanguages
import io.github.leekin2.xhyperisland.xposed.message.ProgressState
import io.github.leekin2.xhyperisland.xposed.message.ProgressWords
import java.util.LinkedHashMap

/**
 * Pure policy helpers for DownloadProvider notifications so identity, channel, and state selection
 * stay consistent across Chinese and Global/AOSP providers and remain unit-testable without Android.
 */
internal object DownloadNotifPolicy {

    const val STATUS_PENDING = 190
    const val STATUS_RUNNING = 192
    const val STATUS_PAUSED_BY_APP = 193
    const val STATUS_WAITING_MAX = 196
    const val CONTROL_RUN = 0
    const val CONTROL_PAUSED = 1

    fun isPaused(status: Int, control: Int = CONTROL_RUN): Boolean =
        status == STATUS_PAUSED_BY_APP ||
            (control == CONTROL_PAUSED && status in STATUS_PENDING..STATUS_WAITING_MAX)

    fun isActive(status: Int, control: Int = CONTROL_RUN): Boolean =
        control != CONTROL_PAUSED && (status == STATUS_PENDING || status == STATUS_RUNNING)

    /**
     * Clears a paused overlay when any of its tracked downloads becomes active again, or when
     * targets are unknown (legacy aggregate notifications) and any download is active.
     */
    fun shouldClearPausedOverlay(targetIds: List<Long>, activeIds: List<Long>): Boolean {
        if (activeIds.isEmpty()) return false
        if (targetIds.isEmpty()) return true
        return activeIds.any { it in targetIds }
    }

    /** Merges newly paused download ids into the currently tracked paused overlay set. */
    fun mergePausedTargets(existingPausedIds: List<Long>, newlyPausedIds: List<Long>): List<Long> {
        val cleanNew = newlyPausedIds.filter { it > 0L }.distinct()
        if (cleanNew.isEmpty()) return emptyList()
        return (existingPausedIds.filter { it > 0L } + cleanNew).distinct()
    }

    /** Returns paused ids that remain after resuming or cancelling [releasedIds] (or all when [isAll]). */
    fun remainingPausedTargets(
        existingPausedIds: List<Long>,
        releasedIds: List<Long>,
        isAll: Boolean,
    ): List<Long> {
        if (isAll || existingPausedIds.isEmpty()) return emptyList()
        val drop = releasedIds.toSet()
        return existingPausedIds.filter { it > 0L && it !in drop }
    }

    /**
     * Only restores a paused overlay after `DownloadNotifier.cancelAll()` if this process already
     * owned a paused overlay OR our overlay notification was visibly on screen right before the
     * clear, and no newer pause/resume/cancel command has advanced the epoch since.
     */
    fun shouldRestorePausedOverlay(
        hasInProcessSnapshot: Boolean,
        hadVisibleOverlayBeforeClear: Boolean,
        epochMatches: Boolean,
    ): Boolean = epochMatches && (hasInProcessSnapshot || hadVisibleOverlayBeforeClear)

    data class TargetSelection(
        val downloadId: Long?,
        val targetIds: List<Long>,
        val isMultiFile: Boolean,
        val reliable: Boolean,
    )

    /**
     * Resolves which download row(s) a notification represents.
     *
     * Priority:
     * 1. Exact cluster ids captured from DownloadNotifier.getDownloadIds for this notification.
     * 2. Verified single row id from extras or notification tag (when not marked multi-file).
     * 3. Explicit multi-file flag from Xiaomi's provider (targets all active/paused tasks).
     * 4. Sole active download in the provider table.
     * 5. Otherwise identity is uncertain -> [TargetSelection.reliable] is false and no action
     *    buttons may be attached (never fall back to "pause/cancel all").
     */
    fun selectTarget(
        clusterIds: List<Long>,
        verifiedNamedRowId: Long?,
        saysMultiFile: Boolean,
        activeIds: List<Long>,
    ): TargetSelection {
        val cleanCluster = clusterIds.filter { it > 0L }.distinct()
        if (cleanCluster.size == 1) {
            return TargetSelection(
                downloadId = cleanCluster[0],
                targetIds = cleanCluster,
                isMultiFile = false,
                reliable = true,
            )
        }
        if (cleanCluster.size > 1) {
            return TargetSelection(
                downloadId = cleanCluster[0],
                targetIds = cleanCluster,
                isMultiFile = true,
                reliable = true,
            )
        }

        val namedId = verifiedNamedRowId?.takeIf { it > 0L }
        if (namedId != null && !saysMultiFile) {
            return TargetSelection(
                downloadId = namedId,
                targetIds = listOf(namedId),
                isMultiFile = false,
                reliable = true,
            )
        }
        if (saysMultiFile) {
            return TargetSelection(
                downloadId = namedId,
                targetIds = emptyList(),
                isMultiFile = true,
                reliable = true,
            )
        }

        val cleanActive = activeIds.filter { it > 0L }.distinct()
        if (cleanActive.size == 1) {
            return TargetSelection(
                downloadId = cleanActive[0],
                targetIds = cleanActive,
                isMultiFile = false,
                reliable = true,
            )
        }

        return TargetSelection(
            downloadId = null,
            targetIds = emptyList(),
            isMultiFile = false,
            reliable = false,
        )
    }

    fun isDownloadChannel(channelId: String): Boolean {
        if (channelId.isEmpty()) return false
        val ch = channelId.lowercase()
        return ch == "active" ||
            ch == "active1" ||
            ch.startsWith("active") ||
            ch == "waiting" ||
            ch == "complete" ||
            ch == "queued" ||
            ch == "paused" ||
            ch.contains("download")
    }

    /** Picks a real provider channel for our paused overlay, preferring active1 on Global/AOSP. */
    fun selectPausedChannel(snapshotChannel: String?, existingChannels: Set<String>): String {
        val preferred = snapshotChannel?.takeIf { it.isNotBlank() }
        return when {
            preferred != null && preferred in existingChannels -> preferred
            "active1" in existingChannels -> "active1"
            "active" in existingChannels -> "active"
            preferred != null -> preferred
            else -> "active"
        }
    }

    fun mapProviderStatus(status: Int, control: Int = CONTROL_RUN): ProgressState? = when {
        isPaused(status, control) -> ProgressState.PAUSED
        status == STATUS_PENDING || status == STATUS_RUNNING -> ProgressState.DOWNLOADING
        status in 194..STATUS_WAITING_MAX -> ProgressState.WAITING
        status == 200 -> ProgressState.COMPLETE
        status in 400..599 -> ProgressState.FAILED
        else -> null
    }

    fun detectTextState(title: String, text: String): ProgressState? {
        val states = listOfNotNull(ProgressWords.detect(title), ProgressWords.detect(text))
        return when {
            ProgressState.FAILED in states -> ProgressState.FAILED
            ProgressState.PAUSED in states -> ProgressState.PAUSED
            ProgressState.WAITING in states -> ProgressState.WAITING
            ProgressState.COMPLETE in states -> ProgressState.COMPLETE
            ProgressState.UPLOADING in states -> ProgressState.UPLOADING
            ProgressState.DOWNLOADING in states -> ProgressState.DOWNLOADING
            else -> null
        }
    }

    fun resolveState(
        providerStatus: Int?,
        providerControl: Int = CONTROL_RUN,
        isMultiFile: Boolean,
        title: String,
        text: String,
    ): ProgressState? {
        if (!isMultiFile && providerStatus != null) {
            mapProviderStatus(providerStatus, providerControl)?.let { return it }
        }
        return detectTextState(title, text)
    }

    fun extractIdFromTag(tag: String?): Long {
        if (tag.isNullOrEmpty()) return -1L
        // "42" or "3:42"; digits inside a package name are not an id.
        return tag.substringAfterLast(':').toLongOrNull()?.takeIf { it > 0L } ?: -1L
    }

    fun shouldAttachActions(
        isComplete: Boolean,
        isFailed: Boolean,
        selection: TargetSelection,
    ): Boolean = !isComplete && !isFailed && selection.reliable

    /**
     * Uses our own localized paused state label when the device (or chosen module) language is one
     * of our 13 supported languages, falling back to the ROM's label otherwise.
     */
    fun preferModulePausedStateLabel(
        deviceLocaleTag: String,
        chosenAppLocaleTag: String = "",
    ): Boolean {
        if (chosenAppLocaleTag.isNotBlank() && AppLanguages.match(chosenAppLocaleTag) != null) {
            return true
        }
        return AppLanguages.match(deviceLocaleTag) != null
    }

    /**
     * Bounded LRU map remembering the exact download row ids per notification tag so async
     * NotificationHelper deliveries on another thread still know which rows belong to the tag.
     */
    class ClusterTagCache(private val maxEntries: Int = 32) {
        private val map = object : LinkedHashMap<String, List<Long>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Long>>?): Boolean =
                size > maxEntries
        }

        @Synchronized
        fun put(tag: String?, ids: LongArray) {
            if (tag.isNullOrBlank()) return
            val clean = ids.asSequence().filter { it > 0L }.distinct().toList()
            if (clean.isEmpty()) map.remove(tag) else map[tag] = clean
        }

        @Synchronized
        fun get(tag: String?): List<Long> {
            if (tag.isNullOrBlank()) return emptyList()
            return map[tag].orEmpty()
        }

        @Synchronized
        fun remove(tag: String?) {
            if (!tag.isNullOrBlank()) map.remove(tag)
        }

        @Synchronized
        fun clear() {
            map.clear()
        }

        @Synchronized
        fun size(): Int = map.size
    }
}
