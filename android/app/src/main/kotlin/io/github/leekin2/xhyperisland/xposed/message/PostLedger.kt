package io.github.leekin2.xhyperisland.xposed.message

/**
 * Remembers the newest post of each notification and whether it is still on screen.
 *
 * System UI reports posts and removals on its main thread but builds the island later on a worker
 * thread. A notification can therefore be gone by the time its turn comes, and the same key can be
 * posted again while the removal of the previous post is still on its way.
 */
class PostLedger(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    private class Entry(val postTime: Long, val removed: Boolean)

    private val entries = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean {
            return size > maxEntries
        }
    }

    @Synchronized
    fun posted(key: String, postTime: Long) {
        entries[key] = Entry(postTime, removed = false)
    }

    /** Returns false when a newer post with the same key is on screen, so nothing may be cleaned up. */
    @Synchronized
    fun removed(key: String, postTime: Long): Boolean {
        val current = entries[key]
        if (current != null && !current.removed && current.postTime > postTime) return false
        entries[key] = Entry(maxOf(postTime, current?.postTime ?: postTime), removed = true)
        return true
    }

    /** Time of the newest post with this key, null when none is on screen. */
    @Synchronized
    fun latestPost(key: String): Long? = entries[key]?.takeUnless { it.removed }?.postTime

    /** True when this post was removed and nothing newer took its place. */
    @Synchronized
    fun isGone(key: String, postTime: Long): Boolean {
        val current = entries[key] ?: return false
        return current.removed && postTime <= current.postTime
    }

    /** True when nothing newer was posted with this key and it is still on screen. */
    @Synchronized
    fun isCurrent(key: String, postTime: Long): Boolean {
        val current = entries[key] ?: return true
        return !current.removed && current.postTime == postTime
    }

    @Synchronized
    fun size(): Int = entries.size

    companion object {
        const val DEFAULT_MAX_ENTRIES = 512
    }
}
