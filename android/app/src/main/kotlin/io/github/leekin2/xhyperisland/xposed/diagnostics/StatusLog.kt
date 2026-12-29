package io.github.leekin2.xhyperisland.xposed.diagnostics

import io.github.leekin2.xhyperisland.xposed.utils.ownPlace

/**
 * What this process did, kept in memory for the status report the user can copy.
 *
 * It must never hold notification text, app names or package names: apps only get a letter that means
 * nothing outside this process. Everything is bounded; nothing is written to disk or sent anywhere.
 */
internal class StatusLog(private val clock: () -> Long = System::currentTimeMillis) {

    data class Decision(
        val time: Long,
        val app: String,
        val kind: String,
        val action: String,
        val reason: String,
        /** Progress notifications repeat the same decision many times a second. */
        val repeats: Int,
    )

    val startedAt: Long = clock()

    private val hooks = LinkedHashMap<String, Int>()
    private val problems = LinkedHashMap<String, Int>()
    private val decisions = ArrayDeque<Decision>()
    private val labels = HashMap<String, String>()

    fun hookInstalled(owner: String) = count(hooks, owner, MAX_OWNERS)

    /** An exception we caught. [what] may only name our own hook, a system method and an exception type. */
    fun failure(what: String) = count(problems, "$FAILURE$what", MAX_PROBLEMS)

    /** Something was missing or refused, which is normal on many phones. The message itself stays in the log. */
    fun note(tag: String) = count(problems, "note: $tag${ownPlace()?.let { " at $it" }.orEmpty()}", MAX_PROBLEMS)

    @Synchronized
    fun decision(packageName: String, kind: String, action: String, reason: String) {
        val now = clock()
        val app = label(packageName)
        val last = decisions.lastOrNull()
        if (last != null && last.app == app && last.kind == kind && last.action == action && last.reason == reason) {
            decisions[decisions.lastIndex] = last.copy(time = now, repeats = last.repeats + 1)
            return
        }
        if (decisions.size >= MAX_DECISIONS) decisions.removeFirst()
        decisions.addLast(Decision(now, app, kind, action, reason, repeats = 1))
    }

    @Synchronized
    fun hooks(): Map<String, Int> = LinkedHashMap(hooks)

    @Synchronized
    fun problems(): Map<String, Int> = LinkedHashMap(problems)

    @Synchronized
    fun decisions(): List<Decision> = decisions.toList()

    @Synchronized
    private fun count(target: LinkedHashMap<String, Int>, key: String, limit: Int) {
        val old = target[key]
        if (old == null && target.size >= limit) return
        target[key] = (old ?: 0) + 1
    }

    private fun label(packageName: String): String = labels[packageName] ?: run {
        if (labels.size >= MAX_LABELS) return "?"
        letters(labels.size).also { labels[packageName] = it }
    }

    companion object {
        const val FAILURE = "failure: "
        const val MAX_DECISIONS = 50
        const val MAX_PROBLEMS = 64
        const val MAX_OWNERS = 128
        const val MAX_LABELS = 200

        /** The one of this process. */
        val current = StatusLog()

        /** 0 is A, 25 is Z, 26 is AA. */
        internal fun letters(index: Int): String {
            var rest = index
            val text = StringBuilder()
            do {
                text.insert(0, 'A' + rest % 26)
                rest = rest / 26 - 1
            } while (rest >= 0)
            return text.toString()
        }
    }
}
