package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusLog
import io.github.leekin2.xhyperisland.xposed.logDebug
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.logWarn
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.describeError
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/**
 * Base hook providing shared configuration lifecycle and logging helpers.
 */
abstract class BaseHook {

    private val configChangeListener: () -> Unit = {
        onConfigChanged()
    }

    private var configListenerRegistered = false
    private val loggedFailures = mutableSetOf<String>()

    /** Bound diagnostic work too, even when many unrelated loaders are constructed. */
    protected fun logFailureOnce(module: XposedModule, key: String, message: () -> String) {
        synchronized(loggedFailures) {
            if (loggedFailures.contains(key) || loggedFailures.size >= 64) return
            loggedFailures.add(key)
        }
        log(module) { message() }
    }

    abstract fun getTag(): String

    abstract fun onInit(module: XposedModule, param: PackageLoadedParam)

    open fun onConfigChanged() {}

    protected open val configChangeKey: String? = null

    protected fun ensureConfigManager(module: XposedModule) {
        ConfigManager.init(module)
        if (!configListenerRegistered) {
            val key = configChangeKey
            if (key == null) ConfigManager.addChangeListener(configChangeListener)
            else ConfigManager.addChangeListener(key, configChangeListener)
            configListenerRegistered = true
        }
    }

    protected inline fun log(module: XposedModule, message: () -> String) =
        module.logDebug(getTag(), message)

    // The messages stay in the LSPosed log; the status report only says which hook complained.
    protected fun logWarn(module: XposedModule, message: String) {
        StatusLog.current.note(getTag())
        module.logWarn(getTag(), message)
    }

    protected fun logError(module: XposedModule, message: String) {
        StatusLog.current.note(getTag())
        module.logError(getTag(), message)
    }

    fun init(module: XposedModule, param: PackageLoadedParam) {
        ensureConfigManager(module)
        if (isDisabledByDebugHookManager()) {
            log(module) { "skipped: force-disabled by debug hook manager" }
            return
        }
        log(module) { "initializing for ${param.packageName}" }
        try {
            onInit(module, param)
        } catch (e: Throwable) {
            StatusLog.current.failure("${getTag()} init: ${describeError(e)}")
            module.logError(getTag(), "init failed: ${e.brief()}")
        }
    }

    private fun isDisabledByDebugHookManager(): Boolean {
        if (!ConfigManager.isDebugModeEnabled()) return false
        return ConfigManager.isDebugHookDisabled(javaClass.simpleName)
    }
}
