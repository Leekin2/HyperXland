package io.github.leekin2.xhyperisland.xposed.message

/**
 * Tracks which island notification slot currently represents each source notification key.
 *
 * Kept Android-free so slot transfers, cancellations and bounded eviction can be unit tested.
 */
class ProxyTracker(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    private data class Entry(
        val proxyId: Int,
        val isLive: Boolean,
    )

    private val entries = LinkedHashMap<String, Entry>(64, 0.75f, true)
    private val sourceByProxyId = HashMap<Int, String>()

    /**
     * Records that [sourceKey] is now shown in [proxyId].
     *
     * Returns an old proxy id that belonged to [sourceKey] and is no longer owned by any source,
     * so the caller can cancel the abandoned island immediately.
     */
    @Synchronized
    fun record(sourceKey: String, proxyId: Int, isLive: Boolean): Int? {
        var abandonedProxyId: Int? = null
        val previous = entries[sourceKey]
        if (previous != null && previous.proxyId != proxyId) {
            if (sourceByProxyId[previous.proxyId] == sourceKey) {
                sourceByProxyId.remove(previous.proxyId)
                abandonedProxyId = previous.proxyId
            }
        }
        val previousOwner = sourceByProxyId[proxyId]
        if (previousOwner != null && previousOwner != sourceKey) {
            entries.remove(previousOwner)
        }
        entries[sourceKey] = Entry(proxyId = proxyId, isLive = isLive)
        sourceByProxyId[proxyId] = sourceKey
        evictOverflow()
        return abandonedProxyId
    }

    /**
     * Removes [sourceKey] and returns its proxy id if that slot still belongs to [sourceKey],
     * or null if another source has already taken the slot over.
     */
    @Synchronized
    fun removeForSource(sourceKey: String): Int? {
        val entry = entries.remove(sourceKey) ?: return null
        return if (sourceByProxyId[entry.proxyId] == sourceKey) {
            sourceByProxyId.remove(entry.proxyId)
            entry.proxyId
        } else {
            null
        }
    }

    @Synchronized
    fun isActiveProxyId(proxyId: Int): Boolean = sourceByProxyId.containsKey(proxyId)

    @Synchronized
    fun isActiveLiveSource(sourceKey: String): Boolean = entries[sourceKey]?.isLive == true

    @Synchronized
    fun proxyIdOf(sourceKey: String): Int? = entries[sourceKey]?.proxyId

    @Synchronized
    fun size(): Int = entries.size

    private fun evictOverflow() {
        while (entries.size > maxEntries) {
            val victim = entries.entries.firstOrNull { !it.value.isLive }
                ?: entries.entries.firstOrNull()
                ?: break
            val victimKey = victim.key
            val victimProxyId = victim.value.proxyId
            entries.remove(victimKey)
            if (sourceByProxyId[victimProxyId] == victimKey) {
                sourceByProxyId.remove(victimProxyId)
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 500
    }
}
