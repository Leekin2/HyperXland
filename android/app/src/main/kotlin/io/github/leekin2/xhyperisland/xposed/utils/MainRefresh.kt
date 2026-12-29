package io.github.leekin2.xhyperisland.xposed.utils

/** Runs [work] once on the main thread, however many settings changed right before. */
internal class MainRefresh(private val tag: String, private val work: () -> Unit) {
    private val handler = SafeHandler(tag)
    private val runnable = Runnable { safely(tag) { work() } }

    fun schedule() {
        handler.removeCallbacks(runnable)
        handler.post(runnable)
    }
}
