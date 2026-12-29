package io.github.leekin2.xhyperisland.xposed.hook

import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safeHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

/**
 * Optional legacy XMSF focus-auth bypass (`pref_unlock_focus_auth`, default false).
 *
 * Not required for Super Island on Global ROMs (which skip XMSF auth when IS_INTERNATIONAL_BUILD
 * is true and do not ship AuthSession) or on split-APK China ROMs (OwnIslandGateHook already
 * opens SignatureChecker.checkSignatures before XMSF is queried).
 */
object UnlockFocusAuthHook : BaseHook() {

    private const val TAG = "HyperIsland[UnlockFocusAuthHook]"
    private const val SETTINGS_KEY = "pref_unlock_focus_auth"
    private const val AUTH_SESSION_CLASS = "com.xiaomi.xms.auth.AuthSession"

    override fun getTag() = TAG

    private fun isEnabled(): Boolean = ConfigManager.getBoolean(SETTINGS_KEY, false)

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (!isEnabled()) {
            log(module) { "disabled, skipping hook for ${param.packageName}" }
            return
        }
        hookAuthSession(module, param.defaultClassLoader)
    }

    private fun getIntField(instance: Any, fieldName: String): Int {
        var c: Class<*>? = instance.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField(fieldName)
                f.isAccessible = true
                return (f.get(instance) as? Int) ?: 0
            } catch (_: NoSuchFieldException) { c = c.superclass }
        }
        return 0
    }

    private fun setField(instance: Any, fieldName: String, value: Any?) {
        var c: Class<*>? = instance.javaClass
        while (c != null) {
            try {
                val f = c.getDeclaredField(fieldName)
                f.isAccessible = true
                f.set(instance, value)
                return
            } catch (_: NoSuchFieldException) { c = c.superclass }
        }
    }

    private fun callMethod(instance: Any, methodName: String): Any? {
        var c: Class<*>? = instance.javaClass
        while (c != null) {
            try {
                val m = c.getDeclaredMethod(methodName)
                m.isAccessible = true
                return m.invoke(instance)
            } catch (_: NoSuchMethodException) { c = c.superclass }
        }
        return null
    }

    private fun hookAuthSession(module: XposedModule, classLoader: ClassLoader) {
        val authSessionClass = try {
            classLoader.loadClass(AUTH_SESSION_CLASS)
        } catch (_: ClassNotFoundException) {
            log(module) { "$AUTH_SESSION_CLASS not present in this XMSF build; skipping (not needed for island)" }
            return
        } catch (e: Throwable) {
            logError(module, "failed to load $AUTH_SESSION_CLASS — ${e.brief()}")
            return
        }

        try {
            val targetMethod = authSessionClass.declaredMethods
                .firstOrNull { it.name == "b" && it.parameterCount == 1 }

            if (targetMethod == null) {
                log(module) { "method 'b(error)' not found in $AUTH_SESSION_CLASS; skipping" }
                return
            }

            module.safeHook("UnlockFocusAuthHook", targetMethod).intercept { chain ->
                val error = chain.args[0]
                if (error == null) return@intercept chain.proceed()

                try {
                    val originalCode = getIntField(error, "a")
                    log(module) { "auth error intercepted, original errorCode=$originalCode, forcing to 0" }
                    setField(error, "a", 0)
                    val successResult = callMethod(chain.thisObject!!, "h")
                    log(module) { "auth bypassed successfully" }
                    successResult
                } catch (e: Throwable) {
                    logError(module, "bypass failed — ${e.brief()}")
                    chain.proceed()
                }
            }

            log(module) { "hooked AuthSession.b(error)" }
        } catch (e: Throwable) {
            logError(module, "failed to hook $AUTH_SESSION_CLASS — ${e.brief()}")
        }
    }
}
