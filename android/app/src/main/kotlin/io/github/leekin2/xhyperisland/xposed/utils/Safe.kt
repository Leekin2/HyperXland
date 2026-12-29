package io.github.leekin2.xhyperisland.xposed.utils

import android.os.Handler
import android.os.Looper
import android.os.Message
import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusLog
import io.github.leekin2.xhyperisland.xposed.logError
import java.util.concurrent.CancellationException

private const val MAX_LOGGED_ERRORS = 64
private const val MAX_CAUSES = 4
private const val MAX_MESSAGE = 300
private const val OWN_CODE = "io.github.leekin2.xhyperisland."
private val loggedErrors = HashSet<String>()

@PublishedApi
internal fun logSafeErrorOnce(tag: String, error: Throwable) {
    if (error is CancellationException) return
    val description = describeError(error)
    val shouldLog = synchronized(loggedErrors) {
        loggedErrors.size < MAX_LOGGED_ERRORS && loggedErrors.add("$tag:$description")
    }
    if (shouldLog) {
        logError(tag, "unhandled $description")
        StatusLog.current.failure("$tag $description")
    }
}

/** Exception types and the place in our code, without messages: those may quote a notification. */
internal fun describeError(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(MAX_CAUSES).toList()
    val place = causes.asReversed().firstNotNullOfOrNull { cause ->
        cause.stackTrace.firstOrNull {
            it.className.startsWith(OWN_CODE) && it.fileName != "Safe.kt" && it.fileName != "HookGuard.kt"
        }
    }
    val types = causes.joinToString(" < ") { it.javaClass.name }
    return if (place == null) types
    else "$types at ${place.className.substringAfterLast('.')}.${place.methodName}:${place.lineNumber}"
}

/**
 * [describeError] and the first message there is, for errors of our own hooks and of the system. The message alone
 * is empty for every failed reflection call and for many Java errors, and a log that says "null" helps nobody.
 */
internal fun Throwable.brief(): String {
    val message = generateSequence(this) { it.cause }.take(MAX_CAUSES)
        .firstNotNullOfOrNull { cause -> cause.message?.trim()?.takeIf(String::isNotEmpty) }
        ?.lineSequence()?.first()?.take(MAX_MESSAGE)
    return listOfNotNull(describeError(this), message).joinToString(": ")
}

/** The line of our code that is running now, without the helpers that every caller goes through. */
internal fun ownPlace(): String? = Throwable().stackTrace
    .firstOrNull { it.className.startsWith(OWN_CODE) && it.fileName !in PLACE_HELPERS }
    ?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }

private val PLACE_HELPERS = setOf("Safe.kt", "StatusLog.kt", "BaseHook.kt")

class SafeHandler : Handler {
    private val tag: String

    constructor(tag: String, looper: Looper = Looper.getMainLooper()) : super(looper) {
        this.tag = tag
    }

    constructor(tag: String, looper: Looper, callback: Callback?) : super(looper, callback) {
        this.tag = tag
    }

    override fun dispatchMessage(msg: Message) {
        try {
            super.dispatchMessage(msg)
        } catch (t: Throwable) {
            logSafeErrorOnce(tag, t)
        }
    }
}

inline fun safely(tag: String, block: () -> Unit) {
    try {
        block()
    } catch (t: Throwable) {
        logSafeErrorOnce(tag, t)
    }
}

inline fun <T> safelyOr(tag: String, fallback: T, block: () -> T): T =
    try {
        block()
    } catch (t: Throwable) {
        logSafeErrorOnce(tag, t)
        fallback
    }
