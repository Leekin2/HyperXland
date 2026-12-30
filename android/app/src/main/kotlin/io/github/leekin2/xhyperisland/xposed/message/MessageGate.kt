package io.github.leekin2.xhyperisland.xposed.message

/**
 * Decides what happens to one notification: leave it to HyperOS, hold its heads-up, or show the island.
 *
 * The rules and the reasons behind them are in belgeler/GLOBAL-MANTIK.md. This class has no Android
 * dependency so that every rule can be unit tested.
 */
class MessageGate {

    enum class Kind {
        MESSAGE,
        LIVE,
        RESTYLE,
    }

    enum class Action {
        LEAVE,
        HOLD,
        SHOW,
    }

    data class Decision(
        val action: Action,
        val reason: String,
        val scheduleFallback: Boolean = false,
        /** The message leaves its alert to a summary that has not arrived yet; ask [isAnnounced] shortly. */
        val awaitSummary: Boolean = false,
        /** True only when a non-LIVE job result notification is admitted via live_result_show. */
        val liveResult: Boolean = false,
        /** A newer state of a job was refused; an island that still shows the old state has to go. */
        val outdated: Boolean = false,
        /** The update came too soon. It may be the last one, so ask again after this time. */
        val retryAfterMs: Long = 0L,
        /** Only the card in the panel follows this update; it is no news, so no island opens for it. */
        val cardOnly: Boolean = false,
        /** The same message again. An island that still waits for its group summary keeps waiting. */
        val repeated: Boolean = false,
    )

    data class Post(
        val key: String,
        val groupKey: String? = null,
        val packageName: String = "",
        val kind: Kind = Kind.MESSAGE,
        val signature: String = "",
        val messageTime: Long = 0L,
        /** Number of chat lines, 0 when the notification is not a chat. */
        val messageCount: Int = 0,
        /** One key per chat line, oldest first; see [MessageText.lineKeys]. Empty when it is not a chat. */
        val lines: List<Int> = emptyList(),
        val whenTime: Long = 0L,
        val postTime: Long = 0L,
        /** Wall-clock time (System.currentTimeMillis) for comparing notification timestamps. */
        val now: Long = 0L,
        /** Monotonic uptime (SystemClock.elapsedRealtime) for MessageGate's own timers; defaults to [now]. */
        val mono: Long = Long.MIN_VALUE,
        /** Content signature without LIVE progress/finished suffixes; defaults to [signature]. */
        val contentSignature: String = signature,
        val fromSelf: Boolean = false,
        /** True when System UI rebuilt the notification to attach remote-input history or spinner. */
        val remoteInputRebuilt: Boolean = false,
        val promoted: Boolean = false,
        val interruptive: Boolean = false,
        val locked: Boolean = false,
        /** Also true with the screen off when the user wants this channel's text on the always-on display. */
        val screenOn: Boolean = true,
        val flaggedSilent: Boolean = false,
        val groupSummary: Boolean = false,
        val groupAlertBehavior: Int = GROUP_ALERT_ALL,
        val onlyAlertOnce: Boolean = false,
        val importance: Int? = null,
        val dndBlocked: Boolean = false,
        val dndRuleChosen: Boolean = false,
        val channelChosen: Boolean = false,
        val liveAllowed: Boolean = false,
        val liveFinished: Boolean = false,
        /** True when a non-LIVE notification reports COMPLETE or FAILED via ProgressWords. */
        val terminalResult: Boolean = false,
        val canHold: Boolean = true,
        val islandAvailable: Boolean = true,
        /** In full screen HyperOS keeps the island off the screen, so the app's own heads-up is all there is. */
        val islandHidden: Boolean = false,
        /** A [Kind.RESTYLE] whose island should only open for news, unlike that of a running job. */
        val opensForNews: Boolean = false,
    ) {
        internal val effectiveMono: Long get() = if (mono != Long.MIN_VALUE) mono else now
    }

    private data class Record(
        var signature: String = "",
        var messageTime: Long = 0L,
        var messageCount: Int = 0,
        var seenLines: Set<Int> = emptySet(),
        var lastSeenAt: Long = Long.MIN_VALUE,
        var lastShownAt: Long = Long.MIN_VALUE,
        var lastShownSignature: String? = null,
        var pendingSignature: String? = null,
        var pendingFinishedSignature: String? = null,
        var active: Boolean = true,
        var hasRecord: Boolean = false,
        /** Summaries only: the group already had a notification of its own when the summary was held. */
        var hadChildren: Boolean = false,
        /** It is in the panel as our card, not as the app's own notification. */
        var card: Boolean = false,
    )

    private data class AppLiveState(
        val activeLiveKeys: MutableSet<String> = mutableSetOf(),
        var lastLiveShownAt: Long = Long.MIN_VALUE,
        var lastLiveEndedAt: Long = Long.MIN_VALUE,
    )

    private data class GroupState(
        var lastSummaryAlertBehavior: Int? = null,
        var lastShownAt: Long = Long.MIN_VALUE,
        /** Last time a new message was left alone although only the group summary could announce it. */
        var lastUnheardAt: Long = Long.MIN_VALUE,
        /** The summary on screen, null when there is none. */
        var summaryKey: String? = null,
        var summaryPostTime: Long = Long.MIN_VALUE,
        var lastSummaryAt: Long = Long.MIN_VALUE,
        var lastSummaryAlerts: Boolean = false,
    )

    private val records = boundedMap<Record>(MAX_RECORDS)
    private val groups = boundedMap<GroupState>(MAX_GROUPS)
    private val appLiveStates = boundedMap<AppLiveState>(MAX_GROUPS)
    /** Live notification key -> package name, tracked independently of [records] eviction. */
    private val activeLiveKeyToPkg = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            if (size <= MAX_RECORDS) return false
            if (eldest != null) {
                appLiveStates[eldest.value]?.activeLiveKeys?.remove(eldest.key)
            }
            return true
        }
    }
    private val pendingLivePkg = boundedMap<String>(MAX_RECORDS)

    /** Notifications on screen that are not summaries, with the group each one belongs to. */
    private val children = boundedMap<String>(MAX_RECORDS)

    /** Call for every notification of a chosen app that is not a summary, even if its channel is not chosen. */
    @Synchronized
    fun noteChild(key: String, groupKey: String?) {
        if (groupKey.isNullOrEmpty()) children.remove(key) else children[key] = groupKey
    }

    /**
     * Call for every group summary of a chosen app, even if its channel is not chosen. [alerts] tells
     * whether the app lets it make a sound; messages that leave their alert to the summary depend on it.
     */
    @Synchronized
    fun noteSummary(
        key: String,
        groupKey: String?,
        postTime: Long,
        alerts: Boolean,
        onlyAlertOnce: Boolean,
        now: Long,
        mono: Long = now,
    ) {
        if (groupKey.isNullOrEmpty()) return
        val group = getOrCreateGroup(groupKey)
        val onScreen = group.summaryKey == key
        // System UI may ask about the same post more than once; only the first answer is right.
        if (onScreen && group.summaryPostTime == postTime) return
        group.lastSummaryAlerts = alerts && !(onlyAlertOnce && onScreen)
        group.summaryKey = key
        group.summaryPostTime = postTime
        group.lastSummaryAt = mono
    }

    /**
     * Call for every notification that was already on screen when System UI started, so that an app
     * sending it again does not look like news.
     */
    @Synchronized
    fun remember(post: Post) {
        if (records[post.key]?.hasRecord == true) return
        if (post.groupSummary) {
            post.groupKey?.takeIf { it.isNotEmpty() }?.let {
                val group = getOrCreateGroup(it)
                group.summaryKey = post.key
                group.summaryPostTime = post.postTime
            }
        } else {
            noteChild(post.key, post.groupKey)
        }
        recordAndReturn(post, Decision(Action.LEAVE, "already_there"))
    }

    /**
     * Call when a message gets no island for a reason [decide] does not see: its channel is not chosen, a
     * keyword rule excludes it, or it could not be posted. If it leaves its sound and heads-up to the group
     * summary, a held summary is now the only alert there is.
     */
    @Synchronized
    fun noteUnshown(groupKey: String?, groupAlertBehavior: Int, now: Long, mono: Long = now) {
        if (groupKey.isNullOrEmpty() || groupAlertBehavior != GROUP_ALERT_SUMMARY) return
        getOrCreateGroup(groupKey).lastUnheardAt = mono
    }

    @Synchronized
    fun isActiveLive(key: String): Boolean = activeLiveKeyToPkg.containsKey(key)

    @Synchronized
    fun decide(post: Post): Decision {
        val prev = records[post.key]?.copy()
        val prevGroup = post.groupKey?.takeIf { it.isNotEmpty() }?.let { groups[it] }

        // 1. Hard blocks that always leave the notification untouched.
        val outdated = post.kind == Kind.LIVE && prev?.lastShownSignature != post.signature
        fun blocked(reason: String) = recordAndReturn(post, Decision(Action.LEAVE, reason, outdated = outdated))
        if (!post.islandAvailable) return blocked("island_unavailable")
        if (post.promoted) return blocked("promoted")
        if (post.interruptive) return blocked("interruptive")
        if (post.locked) return blocked("locked")
        if (!post.screenOn) return blocked("screen_off")

        // 2. Non-LIVE silence and group alert behavior rules.
        val terminalLiveResult = (post.kind == Kind.MESSAGE || post.opensForNews) &&
            !post.groupSummary &&
            post.terminalResult &&
            hasRecentOrActiveLive(post.packageName, post.effectiveMono)
        val leavesAlertToSummary = !post.groupSummary && post.groupAlertBehavior == GROUP_ALERT_SUMMARY
        val announced = if (leavesAlertToSummary) recentSummaryAlerts(prevGroup, post.effectiveMono) else true
        if (post.opensForNews && !post.groupSummary) {
            return recordAndReturn(post, decideCard(post, prev, announced, isResult = terminalLiveResult))
        }
        if (post.kind != Kind.LIVE && !terminalLiveResult) {
            if (post.flaggedSilent) {
                return recordAndReturn(post, Decision(Action.LEAVE, "silent"))
            }
            if (post.groupSummary && post.groupAlertBehavior == GROUP_ALERT_CHILDREN) {
                return recordAndReturn(post, Decision(Action.LEAVE, "summary_alert_children"))
            }
            val silentInGroup = leavesAlertToSummary && if (post.kind == Kind.RESTYLE) {
                // The card in the panel has to survive a quiet repost, so only a silent group counts.
                prevGroup?.lastSummaryAlertBehavior == GROUP_ALERT_CHILDREN
            } else {
                announced == false
            }
            if (silentInGroup) {
                markUnheard(post)
                return recordAndReturn(post, Decision(Action.LEAVE, SILENT_IN_GROUP))
            }
        }

        // 3. Group summary handling.
        if (post.groupSummary) {
            return recordAndReturn(post, decideSummary(post, prev))
        }

        // 4. Focus card of a job / count island restyle.
        if (post.kind == Kind.RESTYLE) {
            if (post.liveFinished) recordFinished(post).card = true
            return Decision(Action.SHOW, "restyle")
        }

        // 5. LIVE progress / ongoing notification.
        if (post.kind == Kind.LIVE) {
            if (!post.liveAllowed && !post.channelChosen) {
                return Decision(Action.LEAVE, "live_not_allowed", outdated = outdated)
            }
            val duplicate = prev?.lastShownSignature != null && prev.lastShownSignature == post.signature
            val waitMs = if (prev == null || prev.lastShownAt == Long.MIN_VALUE || post.liveFinished) {
                0L
            } else {
                (prev.lastShownAt + LIVE_THROTTLE_MS - post.effectiveMono).coerceIn(0L, LIVE_THROTTLE_MS)
            }
            val tooSoon = waitMs > 0L
            if (duplicate || tooSoon) {
                // The island already shows this job, so its heads-up would only repeat it.
                val hold = shownRecently(prev, post.effectiveMono) && post.canHold
                return Decision(
                    if (hold) Action.HOLD else Action.LEAVE,
                    if (duplicate) "live_duplicate" else "live_throttled",
                    retryAfterMs = if (duplicate) 0L else waitMs,
                )
            }
            val rec = getOrCreateRecord(post.key)
            if (post.packageName.isNotEmpty()) pendingLivePkg[post.key] = post.packageName
            rec.pendingSignature = post.signature
            rec.pendingFinishedSignature = if (post.liveFinished) post.contentSignature else null
            rec.active = true
            if (post.liveFinished) recordFinished(post)
            return Decision(Action.SHOW, "live_show")
        }

        // 6. Self replies, System UI remote-input rebuilds, low importance channels, and DND blocks.
        if (post.fromSelf) {
            return recordAndReturn(post, Decision(Action.LEAVE, "from_self"))
        }
        if (post.remoteInputRebuilt) {
            return recordAndReturn(post, Decision(Action.LEAVE, "remote_input_rebuilt"))
        }
        if (!terminalLiveResult && hasLowImportance(post)) {
            return recordAndReturn(post, Decision(Action.LEAVE, "low_importance"))
        }
        if (isBlockedByDnd(post)) {
            return recordAndReturn(post, Decision(Action.LEAVE, "dnd_blocked"))
        }

        // 6b. Completion/failure result for a job whose live island is active or ended recently.
        if (terminalLiveResult) {
            // While the same result notification stays in the shade, DownloadNotifier reposts it
            // on every update of another download; never show it again regardless of prior display.
            if (prev != null && prev.hasRecord && isSameResult(prev, post)) {
                val hold = shownRecently(prev, post.effectiveMono) && post.canHold
                return recordAndReturn(
                    post,
                    Decision(if (hold) Action.HOLD else Action.LEAVE, "live_result_duplicate"),
                )
            }
            val appState = appLiveStates[post.packageName]
            val sameAsLastShown = prev != null &&
                prev.lastShownSignature == post.signature &&
                (appState == null || appState.lastLiveShownAt <= prev.lastShownAt)
            if (sameAsLastShown) {
                return recordAndReturn(post, Decision(Action.LEAVE, "live_result_duplicate"))
            }
            if (isStaleWallClock(post.now, post.postTime, STALE_POST_MS)) {
                return recordAndReturn(post, Decision(Action.LEAVE, "stale_post_time"))
            }
            if (post.islandHidden) return recordAndReturn(post, Decision(Action.LEAVE, "fullscreen"))
            return recordAndReturn(post, Decision(Action.SHOW, "live_result_show", liveResult = true))
        }

        // 7. Deduplication against previously recorded message state.
        if (prev != null && prev.hasRecord && isNotNew(prev, post)) {
            val decision = if (shownRecently(prev, post.effectiveMono) && post.canHold) {
                Decision(Action.HOLD, "not_new_recent_island", repeated = true)
            } else {
                Decision(Action.LEAVE, "not_new", repeated = true)
            }
            return recordAndReturn(post, decision)
        }

        // 8. Freshness checks.
        staleReason(post, leavesAlertToSummary)?.let { reason ->
            if (reason == STALE_MESSAGE) markUnheard(post)
            return recordAndReturn(post, Decision(Action.LEAVE, reason))
        }

        // 9. New message, but nobody would see its island: the phone announces it in its own way.
        if (post.islandHidden) {
            markUnheard(post)
            return recordAndReturn(post, Decision(Action.LEAVE, "fullscreen"))
        }

        // 10. New message. Some apps post it before the summary that decides whether it is a silent one.
        if (announced == null) {
            markUnheard(post)
            return recordAndReturn(post, Decision(Action.LEAVE, "waits_for_summary", awaitSummary = true))
        }
        return recordAndReturn(post, Decision(Action.SHOW, "show"))
    }

    @Synchronized
    fun onShown(
        key: String,
        groupKey: String?,
        now: Long,
        packageName: String = "",
        isLive: Boolean = false,
        liveFinished: Boolean = false,
        mono: Long = now,
    ) {
        val rec = getOrCreateRecord(key)
        rec.lastShownAt = mono
        val finishedSig = rec.pendingFinishedSignature
        rec.pendingFinishedSignature = null
        rec.pendingSignature?.let {
            rec.lastShownSignature = if (liveFinished && finishedSig != null) finishedSig else it
            rec.pendingSignature = null
        }
        if (isLive) {
            val pkg = packageName.ifEmpty { pendingLivePkg.remove(key).orEmpty() }
            pendingLivePkg.remove(key)
            if (pkg.isNotEmpty()) {
                val state = appLiveStates.getOrPut(pkg) { AppLiveState() }
                state.lastLiveShownAt = mono
                if (liveFinished) {
                    activeLiveKeyToPkg.remove(key)
                    state.activeLiveKeys.remove(key)
                    state.lastLiveEndedAt = mono
                } else {
                    activeLiveKeyToPkg[key] = pkg
                    state.activeLiveKeys.add(key)
                }
            }
        }
        if (!groupKey.isNullOrEmpty()) {
            getOrCreateGroup(groupKey).lastShownAt = mono
        }
    }

    /** The island of a job was removed although the job goes on; its next update brings the island back. */
    @Synchronized
    fun onIslandDropped(key: String) {
        records[key]?.lastShownSignature = null
    }

    @Synchronized
    fun onLiveEnded(key: String, now: Long, mono: Long = now) {
        pendingLivePkg.remove(key)
        val pkg = activeLiveKeyToPkg.remove(key) ?: return
        appLiveStates[pkg]?.let { state ->
            state.activeLiveKeys.remove(key)
            if (mono != Long.MIN_VALUE) state.lastLiveEndedAt = mono
        }
    }

    @Synchronized
    fun onRemoved(key: String, now: Long = Long.MIN_VALUE, mono: Long = now) {
        // The island of a job goes with its notification; the same job may start again with the same text.
        if (key in activeLiveKeyToPkg) onIslandDropped(key)
        onLiveEnded(key, now, mono)
        records[key]?.active = false
        children.remove(key)
        groups.values.forEach { if (it.summaryKey == key) it.summaryKey = null }
    }

    /**
     * Asked a moment after [Decision.awaitSummary] with the time of that decision: did a summary arrive
     * that alerts for the message? Without one Android stays silent about it, and so do we.
     */
    @Synchronized
    fun isAnnounced(key: String, groupKey: String?, since: Long): Boolean {
        if (records[key]?.active != true) return false
        val group = groupKey?.takeIf { it.isNotEmpty() }?.let { groups[it] } ?: return false
        return group.lastSummaryAlerts && group.lastSummaryAt >= since
    }

    /**
     * True when a held summary must reach the island itself, otherwise its alert would be lost: either
     * the app sends nothing but the summary, or the new message in the group could not alert on its own.
     */
    @Synchronized
    fun needsFallback(key: String, groupKey: String?, heldAt: Long): Boolean {
        val summary = records[key] ?: return false
        if (!summary.active) return false
        val since = heldAt - FALLBACK_GRACE_MS
        val group = groupKey?.takeIf { it.isNotEmpty() }?.let { groups[it] }
        if (group != null && group.lastShownAt >= since) return false
        if (group != null && group.lastUnheardAt >= since) return true
        return !summary.hadChildren && !hasChildren(groupKey)
    }

    @Synchronized
    fun recordCount(): Int = records.size

    @Synchronized
    fun groupCount(): Int = groups.size

    /**
     * A summary is held because it would pop up next to the island of its own message. It is only held
     * when HyperOS would really pop it up; quiet and old summaries are none of our business.
     */
    private fun decideSummary(post: Post, prev: Record?): Decision = when {
        post.kind != Kind.MESSAGE -> Decision(Action.LEAVE, "summary_not_message")
        !post.canHold -> Decision(Action.LEAVE, "cannot_hold")
        post.islandHidden -> Decision(Action.LEAVE, "summary_fullscreen")
        hasLowImportance(post) -> Decision(Action.LEAVE, "summary_low_importance")
        isBlockedByDnd(post) -> Decision(Action.LEAVE, "summary_dnd_blocked")
        isStaleWallClock(post.now, post.postTime, STALE_POST_MS) -> Decision(Action.LEAVE, "summary_stale")
        prev != null && prev.active && post.onlyAlertOnce -> Decision(Action.LEAVE, "summary_only_alert_once")
        post.fromSelf || post.remoteInputRebuilt -> Decision(Action.HOLD, "summary_from_self")
        prev != null && prev.hasRecord && isNotNew(prev, post) -> Decision(Action.HOLD, "summary_not_new")
        else -> Decision(Action.HOLD, "summary_hold", scheduleFallback = true)
    }

    /**
     * A message shown as a card. The card follows every update, but its island only opens for what the phone
     * announces, too. A quiet notification stays as it is, unless it already is a card.
     */
    private fun decideCard(post: Post, prev: Record?, announced: Boolean?, isResult: Boolean): Decision {
        val quiet = when {
            isResult -> null
            post.flaggedSilent -> "silent"
            hasLowImportance(post) -> "low_importance"
            else -> null
        }
        if (quiet != null && (prev == null || !prev.active || !prev.card)) return Decision(Action.LEAVE, quiet)
        val repeated = prev != null && prev.hasRecord && (isNotNew(prev, post) || (isResult && isSameResult(prev, post)))
        val noNews = quiet ?: when {
            post.fromSelf -> "from_self"
            post.remoteInputRebuilt -> "remote_input_rebuilt"
            isBlockedByDnd(post) -> "dnd_blocked"
            repeated -> "not_new"
            announced == false -> SILENT_IN_GROUP
            else -> staleReason(post, leavesAlertToSummary = post.groupAlertBehavior == GROUP_ALERT_SUMMARY)
        }
        if (noNews == SILENT_IN_GROUP || noNews == STALE_MESSAGE || (noNews == null && announced == null)) markUnheard(post)
        return when {
            noNews != null -> Decision(Action.SHOW, "card_only_$noNews", cardOnly = true, repeated = repeated)
            announced == null -> Decision(Action.SHOW, "card_waits_for_summary", cardOnly = true, awaitSummary = true)
            else -> Decision(Action.SHOW, "restyle", liveResult = isResult)
        }
    }

    /** Whether the summary that came with this message makes a sound, null when none has come yet. */
    private fun recentSummaryAlerts(group: GroupState?, mono: Long): Boolean? {
        if (group == null || group.lastSummaryAt == Long.MIN_VALUE) return null
        return group.lastSummaryAlerts.takeIf { mono >= group.lastSummaryAt && mono - group.lastSummaryAt <= SUMMARY_PAIR_MS }
    }

    private fun hasRecentOrActiveLive(packageName: String, mono: Long): Boolean {
        if (packageName.isEmpty()) return false
        val state = appLiveStates[packageName] ?: return false
        if (state.activeLiveKeys.isNotEmpty()) return true
        val endedAt = state.lastLiveEndedAt
        return endedAt != Long.MIN_VALUE && mono >= endedAt && mono - endedAt <= LIVE_RESULT_WINDOW_MS
    }

    private fun hasLowImportance(post: Post): Boolean =
        post.importance != null && post.importance < IMPORTANCE_DEFAULT && !post.channelChosen

    private fun isBlockedByDnd(post: Post): Boolean = post.dndBlocked && !post.dndRuleChosen

    private fun shownRecently(prev: Record?, mono: Long): Boolean =
        prev != null && prev.lastShownAt != Long.MIN_VALUE && mono >= prev.lastShownAt && mono - prev.lastShownAt <= RECENT_WINDOW_MS

    private fun isStaleWallClock(now: Long, timestamp: Long, maxAgeMs: Long): Boolean =
        now >= timestamp && now - timestamp > maxAgeMs

    /** Why a message is too old for an island, null when it is not. Wall-clock times; the future is not stale. */
    private fun staleReason(post: Post, leavesAlertToSummary: Boolean): String? {
        if (isStaleWallClock(post.now, post.postTime, STALE_POST_MS)) return "stale_post_time"
        if (leavesAlertToSummary || post.onlyAlertOnce) {
            val effectiveTime = if (post.messageTime > 0L) post.messageTime else post.whenTime
            return STALE_MESSAGE.takeIf {
                effectiveTime > 0L && isStaleWallClock(post.now, effectiveTime, STALE_MESSAGE_MS)
            }
        }
        // It alerts on its own, so its age only matters where HyperOS would not pop it up either.
        return "stale_when".takeIf {
            post.whenTime > 0L && post.now >= post.whenTime && post.now - post.whenTime >= STALE_WHEN_MS
        }
    }

    private fun isNotNew(prev: Record, post: Post): Boolean {
        if (prev.messageTime > 0L && post.messageTime > 0L) {
            return when {
                post.messageTime < prev.messageTime -> !hasUnseenLastLine(prev, post)
                post.messageTime > prev.messageTime -> false
                post.signature == prev.signature -> true
                post.onlyAlertOnce && prev.active -> true
                // Same time and no extra line: the last message was edited. Apps round times to a
                // second, so a second message in the same second is recognised by its extra line.
                else -> prev.active && post.messageCount in 1..prev.messageCount
            }
        }
        if (post.signature == prev.signature) {
            return prev.active &&
                prev.lastSeenAt != Long.MIN_VALUE &&
                post.effectiveMono >= prev.lastSeenAt &&
                post.effectiveMono - prev.lastSeenAt < RECENT_WINDOW_MS
        }
        return post.onlyAlertOnce && prev.active
    }

    /**
     * Instagram stamps "liked your message" with the time of the liked message. A line this chat has never
     * carried is news whatever its time says; after a deletion a line we already know is back at the end.
     */
    private fun hasUnseenLastLine(prev: Record, post: Post): Boolean {
        val last = post.lines.lastOrNull() ?: return false
        return prev.seenLines.isNotEmpty() && last !in prev.seenLines
    }

    private fun seenLines(old: Set<Int>, lines: List<Int>): Set<Int> {
        if (old.containsAll(lines)) return old
        val all = ArrayList<Int>(old.size + lines.size)
        old.filterTo(all) { it !in lines }
        all.addAll(lines)
        return all.takeLast(MAX_SEEN_LINES).toSet()
    }

    private fun recordAndReturn(post: Post, decision: Decision): Decision {
        if (post.groupSummary && !post.groupKey.isNullOrEmpty()) {
            getOrCreateGroup(post.groupKey).lastSummaryAlertBehavior = post.groupAlertBehavior
        }
        if (post.kind == Kind.MESSAGE || post.groupSummary || post.opensForNews) {
            val rec = getOrCreateRecord(post.key)
            val preserveHigherTime = rec.hasRecord &&
                rec.active &&
                rec.messageTime > 0L &&
                post.messageTime > 0L &&
                post.messageTime < rec.messageTime
            rec.signature = post.signature
            if (!preserveHigherTime) {
                rec.messageTime = post.messageTime
            }
            rec.messageCount = post.messageCount
            rec.seenLines = seenLines(rec.seenLines, post.lines)
            rec.lastSeenAt = post.effectiveMono
            rec.active = true
            rec.hasRecord = true
            rec.card = post.opensForNews && decision.action == Action.SHOW
            if (post.groupSummary) rec.hadChildren = hasChildren(post.groupKey)
            if (decision.action == Action.SHOW || decision.awaitSummary) {
                rec.pendingSignature = post.signature
            }
        }
        return decision
    }

    /** The app may send the finished state of a job again, by then as an ordinary notification. */
    private fun recordFinished(post: Post): Record {
        val rec = getOrCreateRecord(post.key)
        rec.signature = post.contentSignature
        rec.messageTime = post.messageTime
        rec.messageCount = post.messageCount
        rec.seenLines = seenLines(rec.seenLines, post.lines)
        rec.lastSeenAt = post.effectiveMono
        rec.active = true
        rec.hasRecord = true
        return rec
    }

    private fun isSameResult(prev: Record, post: Post): Boolean = prev.active && prev.signature == post.signature

    private fun markUnheard(post: Post) {
        if (!post.groupSummary) noteUnshown(post.groupKey, post.groupAlertBehavior, post.now, post.effectiveMono)
    }

    private fun hasChildren(groupKey: String?): Boolean =
        !groupKey.isNullOrEmpty() && children.containsValue(groupKey)

    private fun getOrCreateRecord(key: String): Record {
        return records.getOrPut(key) { Record() }
    }

    private fun getOrCreateGroup(groupKey: String): GroupState {
        return groups.getOrPut(groupKey) { GroupState() }
    }

    companion object {
        const val GROUP_ALERT_ALL = 0
        const val GROUP_ALERT_SUMMARY = 1
        const val GROUP_ALERT_CHILDREN = 2

        const val IMPORTANCE_DEFAULT = 3

        const val MAX_RECORDS = 256
        const val MAX_GROUPS = 128
        const val MAX_SEEN_LINES = 40

        const val LIVE_THROTTLE_MS = 500L
        const val LIVE_RESULT_WINDOW_MS = 10_000L
        const val RECENT_WINDOW_MS = 60_000L
        const val STALE_POST_MS = 8_000L

        /**
         * For messages that leave their alert to the group summary: after a long time offline an app sends
         * all of them at once. Minutes late is normal on a sleeping phone and still news.
         */
        const val STALE_MESSAGE_MS = 10 * 60_000L

        /** The same limit as PeekOldWhenSuppressor in System UI. */
        const val STALE_WHEN_MS = 24 * 60 * 60_000L
        const val FALLBACK_GRACE_MS = 1_500L

        /** Telegram posts the summary first and then up to seven chats, one after the other. */
        const val SUMMARY_PAIR_MS = 1_500L

        private const val STALE_MESSAGE = "stale_message_time"
        private const val SILENT_IN_GROUP = "silent_in_group"

        private val NON_JOB_RESULT_CATEGORIES = setOf(
            "msg",
            "email",
            "social",
            "event",
            "reminder",
            "promo",
            "recommendation",
            "call",
            "alarm",
        )

        /**
         * True only when a non-chat, non-summary plain notification carries a job completion or
         * failure status via [ProgressWords]. Chat messages, interactive RemoteInput notifications,
         * and non-job categories (msg/email/social/event/reminder/promo/recommendation/call/alarm)
         * always return false.
         */
        fun isJobResult(
            isChat: Boolean,
            isGroupSummary: Boolean,
            kind: Kind,
            title: String,
            body: String,
            hasRemoteInput: Boolean = false,
            category: String? = null,
        ): Boolean {
            if (isChat || isGroupSummary || hasRemoteInput || kind != Kind.MESSAGE) return false
            val normalizedCategory = category?.trim()?.lowercase().orEmpty()
            if (normalizedCategory.isNotEmpty() && normalizedCategory in NON_JOB_RESULT_CATEGORIES) {
                return false
            }
            val titleState = ProgressWords.detect(title)
            val bodyState = ProgressWords.detect(body)
            return titleState == ProgressState.COMPLETE ||
                titleState == ProgressState.FAILED ||
                bodyState == ProgressState.COMPLETE ||
                bodyState == ProgressState.FAILED
        }

        private fun <V> boundedMap(maxEntries: Int): LinkedHashMap<String, V> =
            object : LinkedHashMap<String, V>(64, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>?): Boolean {
                    return size > maxEntries
                }
            }
    }
}
