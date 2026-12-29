package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.threeisland

import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.logDebug
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.logWarn

internal object DebugLog {
    private const val TAG = "HyperIsland[ThreeIslandStyleHook]"

    @Suppress("UNUSED_PARAMETER")
    fun isEnabled(priority: Int) = ConfigManager.isDebugLogEnabled()

    inline fun d(tag: String, crossinline message: () -> String) = logDebug(TAG) { "$tag ${message()}" }
    inline fun i(tag: String, crossinline message: () -> String) = logDebug(TAG) { "$tag ${message()}" }
    fun d(tag: String, message: String) = logDebug(TAG) { "$tag $message" }
    fun i(tag: String, message: String) = d(tag, message)
    fun w(tag: String, message: String, error: Throwable? = null) {
        if (error == null) logWarn(TAG, "$tag $message") else logWarn(TAG, "$tag $message", error)
    }
    fun e(tag: String, message: String, error: Throwable) = logError(TAG, "$tag $message", error)
}
