package io.github.leekin2.xhyperisland.xposed.utils

import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusLog
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.util.concurrent.CopyOnWriteArrayList

private const val HOOK_GUARD_TAG = "HyperIsland[HookGuard]"
private const val MAX_LOGGED_HOOK_ERRORS = 64
private val defaultErrorLog = HookErrorLog { message ->
    logError(HOOK_GUARD_TAG, message)
    StatusLog.current.failure(message)
}

internal object HookGuardState {
    @Volatile var disarmed: Boolean = false
        private set

    private val handles = CopyOnWriteArrayList<HookHandle>()

    fun track(handle: HookHandle) {
        if (disarmed) {
            runCatching { handle.unhook() }
            return
        }
        handles.add(handle)
        if (disarmed) {
            handles.remove(handle)
            runCatching { handle.unhook() }
        }
    }

    fun disarmAll() {
        disarmed = true
        val snapshot = handles.toList()
        handles.clear()
        snapshot.forEach { handle -> runCatching { handle.unhook() } }
    }

    internal fun resetForTesting() {
        disarmed = false
        handles.clear()
    }
}

/** Frameworks differ in how they treat a failing hook; some let the exception reach the app. */
internal fun XposedModule.safeHook(owner: String, executable: Executable): HookBuilder {
    val builder = hook(executable)
    return object : HookBuilder by builder {
        override fun setPriority(priority: Int): HookBuilder = apply { builder.setPriority(priority) }
        override fun setExceptionMode(mode: ExceptionMode): HookBuilder = apply { builder.setExceptionMode(mode) }
        override fun setId(id: String?): HookBuilder = apply { builder.setId(id) }
        override fun intercept(hooker: Hooker): HookHandle {
            val handle = builder.intercept { chain ->
                if (HookGuardState.disarmed) chain.proceed() else runGuarded(owner, chain, hooker)
            }
            HookGuardState.track(handle)
            return handle
        }
    }
}

internal fun runGuarded(owner: String, chain: Chain, hooker: Hooker): Any? =
    runGuarded(owner, chain, hooker, defaultErrorLog)

internal fun runGuarded(
    owner: String,
    chain: Chain,
    hooker: Hooker,
    errorLog: HookErrorLog,
): Any? {
    val guarded = GuardedChain(chain)
    return try {
        hooker.intercept(guarded)
    } catch (t: Throwable) {
        val originalError = guarded.downstreamError
        if (originalError != null) {
            if (t !== originalError) {
                errorLog.recordOnce(owner, chain.executable, t)
            }
            throw originalError
        }
        errorLog.recordOnce(owner, chain.executable, t)
        if (guarded.proceeded) {
            guarded.result
        } else {
            chain.proceed()
        }
    }
}

internal class HookErrorLog(
    private val limit: Int = MAX_LOGGED_HOOK_ERRORS,
    private val sink: (String) -> Unit,
) {
    private val seen = HashSet<String>()

    fun recordOnce(owner: String, executable: Executable, error: Throwable) {
        val method = executableName(executable)
        val description = describeError(error)
        val key = "$owner:$method:$description"
        val shouldLog = synchronized(seen) {
            seen.size < limit && seen.add(key)
        }
        if (shouldLog) sink("$owner $method failed: $description")
    }
}

private fun executableName(executable: Executable): String =
    if (executable is Constructor<*>) {
        "${executable.declaringClass.simpleName}.<init>"
    } else {
        "${executable.declaringClass.simpleName}.${executable.name}"
    }

private class GuardedChain(private val original: Chain) : Chain by original {
    var proceeded = false
        private set
    var result: Any? = null
        private set
    var downstreamError: Throwable? = null
        private set

    private inline fun track(block: () -> Any?): Any? {
        proceeded = true
        downstreamError = null
        try {
            return block().also { result = it }
        } catch (t: Throwable) {
            downstreamError = t
            throw t
        }
    }

    override fun proceed(): Any? = track { original.proceed() }
    override fun proceed(args: Array<out Any?>): Any? = track { original.proceed(args) }
    override fun proceedWith(thisObject: Any): Any? = track { original.proceedWith(thisObject) }
    override fun proceedWith(thisObject: Any, args: Array<out Any?>): Any? =
        track { original.proceedWith(thisObject, args) }
}
