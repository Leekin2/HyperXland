package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.data

import android.app.Notification
import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.xposed.templates.NotificationCountIslandNotification
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher

/** Counts source notification posts and updates separately for each channel. */
object NotificationCountTracker {
    const val NOTIF_ID_BASE = 0x60000000
    data class Scope(val pkg: String, val channelId: String)
    data class Entry(val scope: Scope, val sbn: StatusBarNotification, val posts: Int, val order: Long)
    data class Removal(val entry: Entry? = null, val stale: Boolean = false)
    private val entries = HashMap<String, Entry>()
    private val notificationIds = HashMap<Scope, Int>()
    private val assignedIds = HashMap<Int, Scope>()
    private var nextOrder = 0L

    fun scopeOf(sbn: StatusBarNotification) = Scope(sbn.packageName, sbn.notification?.channelId.orEmpty())

    private fun isTrackable(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        return n.extras?.getString("hyperisland.owner") != "io.github.leekin2.xhyperisland" &&
            n.channelId != IslandDispatcher.CHANNEL_ID &&
            n.channelId != IslandDispatcher.SILENT_CHANNEL_ID &&
            n.flags and Notification.FLAG_GROUP_SUMMARY == 0
    }

    /** Only the concrete listener's posted callback increments an existing key. */
    @Synchronized fun posted(
        sbn: StatusBarNotification,
        templateId: String,
        channelId: String = sbn.notification?.channelId.orEmpty(),
    ) {
        if (!isTrackable(sbn) || templateId != NotificationCountIslandNotification.TEMPLATE_ID) {
            entries.remove(sbn.key)
            return
        }
        val scope = Scope(sbn.packageName, channelId)
        val previous = entries[sbn.key]?.takeIf { it.scope == scope }
        entries[sbn.key] = Entry(scope, sbn, (previous?.posts ?: 0) + 1, ++nextOrder)
    }

    /** Bean generation may repeat; it must never create or increment a count. */
    @Synchronized fun ensureTracked(sbn: StatusBarNotification, templateId: String) {
        // Counting is driven exclusively by onNotificationPosted. This method is
        // intentionally a no-op to avoid counting generateInnerNotifBean twice.
    }

    @Synchronized
    fun remove(sbn: StatusBarNotification): Removal {
        val current = entries[sbn.key] ?: return Removal()
        // A remove callback for the previous instance can arrive after the same
        // notification key has been posted again. Do not remove the replacement.
        if (!sameNotification(current.sbn, sbn)) return Removal(stale = true)
        return Removal(entry = entries.remove(sbn.key))
    }
    @Synchronized fun count(scope: Scope): Int = entries.values.sumOf { if (it.scope == scope) it.posts else 0 }
    @Synchronized fun representative(scope: Scope): StatusBarNotification? = entries.values.asSequence()
        .filter { it.scope == scope }.maxByOrNull { it.order }?.sbn

    /** Settings changed: running counts stay, only channels that no longer use the counter are dropped. */
    @Synchronized fun retain(usesCounter: (Scope) -> Boolean) {
        entries.values.removeAll { !usesCounter(it.scope) }
    }

    @Synchronized fun activeNotificationIds(): Set<Int> =
        entries.values.mapTo(HashSet()) { notificationId(it.scope) }

    private fun sameNotification(
        first: StatusBarNotification,
        second: StatusBarNotification,
    ): Boolean {
        return first.key == second.key &&
            first.postTime == second.postTime &&
            first.uid == second.uid &&
            first.id == second.id &&
            first.tag == second.tag
    }

    /** A snapshot can restore active keys, but cannot recover updates before a SystemUI restart. */
    @Synchronized
    fun reconcile(
        active: Array<*>?,
        channelResolver: (StatusBarNotification) -> String = { it.notification?.channelId.orEmpty() },
        templateResolver: (StatusBarNotification) -> String,
    ) {
        val previous = HashMap(entries)
        entries.clear()
        active.orEmpty().filterIsInstance<StatusBarNotification>().forEach { sbn ->
            if (!isTrackable(sbn) || templateResolver(sbn) != NotificationCountIslandNotification.TEMPLATE_ID) return@forEach
            val scope = Scope(sbn.packageName, channelResolver(sbn))
            val old = previous[sbn.key]?.takeIf { it.scope == scope }
            entries[sbn.key] = Entry(scope, sbn, old?.posts ?: 1, old?.order ?: ++nextOrder)
        }
    }

    /** Stable independent dispatcher ID per channel; resolve rare hash collisions in process. */
    @Synchronized fun notificationId(scope: Scope): Int {
        notificationIds[scope]?.let { return it }
        var id = NOTIF_ID_BASE or (scope.hashCode() and 0x0fffffff)
        while (assignedIds[id] != null && assignedIds[id] != scope) {
            id = NOTIF_ID_BASE or ((id + 1) and 0x0fffffff)
        }
        notificationIds[scope] = id
        assignedIds[id] = scope
        return id
    }
}
