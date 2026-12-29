package io.github.leekin2.xhyperisland.xposed.utils

import android.app.Application
import io.github.leekin2.xhyperisland.xposed.logWarn

/**
 * Runs startup blocks on the main thread once the host [Application] is available, avoiding
 * reliance on `Application.onCreate` hooks which do not fire on every ROM/framework.
 */
object AppStart {

    private const val TAG = "HyperIsland[AppStart]"
    internal const val MAX_ATTEMPTS = 40
    internal const val RETRY_DELAY_MS = 250L

    private val handler by lazy { SafeHandler(TAG) }

    private val queue = StartQueue(
        maxAttempts = MAX_ATTEMPTS,
        retryDelayMs = RETRY_DELAY_MS,
        resolve = ::currentApplication,
        schedule = { delayMs, task ->
            if (delayMs <= 0L) {
                handler.post(task)
            } else {
                handler.postDelayed(task, delayMs)
            }
        },
        onBlockError = { tag, error -> logSafeErrorOnce(tag, error) },
        onExhausted = { logWarn(TAG, "Application unavailable after $MAX_ATTEMPTS retries") },
    )

    fun onReady(tag: String, block: (Application) -> Unit) {
        queue.enqueue(tag, block)
    }

    private fun currentApplication(): Application? = runCatching {
        Class.forName("android.app.ActivityThread")
            .getMethod("currentApplication")
            .invoke(null) as? Application
    }.getOrNull()
}

internal class StartQueue<T : Any>(
    private val maxAttempts: Int = AppStart.MAX_ATTEMPTS,
    private val retryDelayMs: Long = AppStart.RETRY_DELAY_MS,
    private val resolve: () -> T?,
    private val schedule: (delayMs: Long, task: () -> Unit) -> Unit,
    private val onBlockError: (tag: String, error: Throwable) -> Unit,
    private val onExhausted: () -> Unit,
) {
    private data class Entry<T>(val tag: String, val block: (T) -> Unit)

    private val lock = Any()
    private val pending = ArrayDeque<Entry<T>>()
    private var resolvedValue: T? = null
    private var scheduled = false
    private var attempts = 0
    private var exhausted = false

    fun enqueue(tag: String, block: (T) -> Unit) {
        val shouldSchedule = synchronized(lock) {
            pending.addLast(Entry(tag, block))
            if (exhausted && resolvedValue == null) {
                false
            } else if (!scheduled) {
                scheduled = true
                true
            } else {
                false
            }
        }
        if (shouldSchedule) schedule(0L, ::drain)
    }

    private fun drain() {
        val value = synchronized(lock) { resolvedValue } ?: runCatching { resolve() }.getOrNull()
        if (value == null) {
            var retry = false
            var giveUp = false
            synchronized(lock) {
                attempts++
                if (attempts <= maxAttempts) {
                    retry = true
                } else {
                    scheduled = false
                    exhausted = true
                    giveUp = true
                }
            }
            if (retry) {
                schedule(retryDelayMs, ::drain)
            } else if (giveUp) {
                onExhausted()
            }
            return
        }

        val batch = synchronized(lock) {
            resolvedValue = value
            scheduled = false
            buildList {
                while (pending.isNotEmpty()) add(pending.removeFirst())
            }
        }
        for (entry in batch) {
            try {
                entry.block(value)
            } catch (t: Throwable) {
                onBlockError(entry.tag, t)
            }
        }
    }
}
