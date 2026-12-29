package io.github.leekin2.xhyperisland.xposed.message

import android.service.notification.NotificationListenerService

data class RankingSnapshot(
    val importance: Int,
    val matchesInterruptionFilter: Boolean,
    val suppressedVisualEffects: Int,
)

object RankingCache {

    private const val MAX_ENTRIES = 256

    private val cache = object : LinkedHashMap<String, RankingSnapshot>(64, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, RankingSnapshot>?,
        ): Boolean = size > MAX_ENTRIES
    }

    @Synchronized
    fun put(key: String?, rankingMap: NotificationListenerService.RankingMap?) {
        if (key.isNullOrEmpty() || rankingMap == null) return
        runCatching {
            val ranking = NotificationListenerService.Ranking()
            if (rankingMap.getRanking(key, ranking)) {
                cache[key] = RankingSnapshot(
                    importance = ranking.importance,
                    matchesInterruptionFilter = ranking.matchesInterruptionFilter(),
                    suppressedVisualEffects = ranking.suppressedVisualEffects,
                )
            }
        }
    }

    @Synchronized
    fun get(key: String?): RankingSnapshot? {
        if (key.isNullOrEmpty()) return null
        return cache[key]
    }
}
