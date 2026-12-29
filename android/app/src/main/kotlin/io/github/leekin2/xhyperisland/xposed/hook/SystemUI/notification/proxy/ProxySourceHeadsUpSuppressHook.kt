package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.proxy

import android.content.Context
import android.os.PowerManager
import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Prevents source notifications that already opened our Super Island proxy from showing a second
 * heads-up banner. Full-screen alerts and non-interactive (screen-off / AOD / pulse) decisions are
 * always left to System UI.
 *
 * OS4 uses VisualInterruptionDecisionProviderImplInjector.shouldPeek;
 * OS3 falls back to NotificationInterruptStateProviderImpl.checkHeadsUp. HyperOS 3 on Android 15 replaces that
 * method in a subclass and never calls the original, so both are hooked where they exist.
 */
object ProxySourceHeadsUpSuppressHook : BaseHook() {

    private const val TAG = "HyperIsland[SourceHeadsUp]"
    private const val PREF_SUPPRESS_HEADS_UP = "pref_default_suppress_heads_up"
    private const val ENTRY_CLASS =
        "com.android.systemui.statusbar.notification.collection.NotificationEntry"
    private const val OS4_DECISION_INJECTOR_CLASS =
        "com.android.systemui.statusbar.notification.interruption." +
            "VisualInterruptionDecisionProviderImplInjector"
    private const val OS4_OLD_INJECTOR_CLASS =
        "com.android.systemui.statusbar.notification.interruption." +
            "NotificationInterruptStateProviderImplInjectorImpl"
    private const val OS3_STATE_PROVIDER_CLASS =
        "com.android.systemui.statusbar.notification.interruption." +
            "NotificationInterruptStateProviderImpl"
    private const val OS3_MIUI_STATE_PROVIDER_CLASS =
        "com.android.systemui.statusbar.notification.interruption." +
            "MiuiNotificationInterruptStateProviderImpl"

    @Volatile private var hooked = false
    @Volatile private var sbnField: Field? = null
    @Volatile private var os4OldInjectorField: Field? = null
    @Volatile private var os4ContextField: Field? = null
    @Volatile private var os3PowerManagerField: Field? = null
    @Volatile private var os3StatusBarStateField: Field? = null
    @Volatile private var os3IsDozingMethod: Method? = null

    fun canSuppress(): Boolean =
        hooked && ConfigManager.getBoolean(PREF_SUPPRESS_HEADS_UP, true)

    internal fun prepareLabSbnField(entryClass: Class<*>): Boolean = runCatching {
        if (sbnField == null) sbnField = findField(entryClass, "mSbn")
        sbnField != null
    }.getOrDefault(false)

    internal fun markLabHooked() {
        hooked = true
    }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (hooked) return

        val classLoader = param.defaultClassLoader
        val entryClass = try {
            classLoader.loadClass(ENTRY_CLASS).also {
                sbnField = findField(it, "mSbn")
            }
        } catch (e: Throwable) {
            logError(module, "NotificationEntry lookup failed: ${e.brief()}")
            return
        }

        val os4Failure = runCatching {
            hookOs4(module, classLoader, entryClass)
        }.exceptionOrNull()
        if (os4Failure == null) {
            hooked = true
            return
        }

        os4OldInjectorField = null
        os4ContextField = null
        val os3Failure = runCatching {
            hookOs3(module, classLoader, entryClass)
        }.exceptionOrNull()
        if (os3Failure == null) {
            hooked = true
            return
        }

        os3PowerManagerField = null
        os3StatusBarStateField = null
        os3IsDozingMethod = null
        sbnField = null
        logError(
            module,
            "no compatible heads-up decision hook: " +
                "OS4=${os4Failure.brief()}; OS3=${os3Failure.brief()}",
        )
    }

    private fun hookOs4(
        module: XposedModule,
        classLoader: ClassLoader,
        entryClass: Class<*>,
    ) {
        val injectorClass = classLoader.loadClass(OS4_DECISION_INJECTOR_CLASS)
        val oldInjectorClass = classLoader.loadClass(OS4_OLD_INJECTOR_CLASS)
        val method = injectorClass.getDeclaredMethod("shouldPeek", entryClass)
        os4OldInjectorField = findField(injectorClass, "oldInjector")
        os4ContextField = findField(oldInjectorClass, "context")

        module.profiledHook("ProxySourceHeadsUpSuppressHook", method).intercept { chain ->
            val sbn = suppressibleSource(chain.args.firstOrNull())
            if (sbn != null && isAwakeAndNotDozing(resolveOs4PowerManager(chain.thisObject), dozing = false)) {
                logSuppressed(module, sbn, "OS4")
                false
            } else {
                chain.proceed()
            }
        }
        log(module) { "hooked OS4 ${injectorClass.name}.shouldPeek(NotificationEntry)" }
    }

    private fun hookOs3(
        module: XposedModule,
        classLoader: ClassLoader,
        entryClass: Class<*>,
    ) {
        val providerClass = classLoader.loadClass(OS3_STATE_PROVIDER_CLASS)
        val methods = listOfNotNull(
            providerClass.getDeclaredMethod("checkHeadsUp", entryClass, Boolean::class.javaPrimitiveType!!),
            runCatching {
                classLoader.loadClass(OS3_MIUI_STATE_PROVIDER_CLASS)
                    .getDeclaredMethod("checkHeadsUp", entryClass, Boolean::class.javaPrimitiveType!!)
            }.getOrNull(),
        )
        // Resolve screen-state fields up front so screen-off AOD/PULSE decisions are never suppressed.
        val pmField = findField(providerClass, "mPowerManager")
        val statusBarField = runCatching { findField(providerClass, "mStatusBarStateController") }.getOrNull()
        val dozingMethod = statusBarField?.type?.let {
            runCatching { it.getMethod("isDozing") }.getOrNull()
        }
        os3PowerManagerField = pmField
        os3StatusBarStateField = statusBarField
        os3IsDozingMethod = dozingMethod

        for (method in methods) {
            module.profiledHook("ProxySourceHeadsUpSuppressHook", method).intercept { chain ->
                val sbn = suppressibleSource(chain.args.firstOrNull())
                val provider = chain.thisObject
                val pm = runCatching { os3PowerManagerField?.get(provider) as? PowerManager }.getOrNull()
                val dozing = resolveOs3Dozing(provider)
                if (sbn != null && isAwakeAndNotDozing(pm, dozing)) {
                    logSuppressed(module, sbn, "OS3")
                    false
                } else {
                    chain.proceed()
                }
            }
            log(module) { "hooked OS3 ${method.declaringClass.name}.checkHeadsUp(NotificationEntry, boolean)" }
        }
    }

    internal fun suppressibleSource(entry: Any?): StatusBarNotification? {
        if (!ConfigManager.getBoolean(PREF_SUPPRESS_HEADS_UP, true)) return null
        val sbn = runCatching {
            sbnField?.get(entry) as? StatusBarNotification
        }.getOrNull() ?: return null
        val notification = sbn.notification ?: return null
        if (sbn.packageName == "com.android.systemui") return null
        if (notification.fullScreenIntent != null) return null
        if (!notification.extras.getBoolean(
                IslandDispatchContract.EXTRA_SUPPRESS_SOURCE_HEADS_UP,
                false,
            )
        ) return null
        return sbn
    }

    /**
     * Single shared screen-state guard for OS4, OS3, and lab AOSP hooks.
     * Suppresses heads-up only when the screen is demonstrably interactive and not dozing;
     * unknown or screen-off states always fall through to System UI (preserving AOD/PULSE).
     */
    internal fun isAwakeAndNotDozing(powerManager: PowerManager?, dozing: Boolean?): Boolean {
        if (powerManager == null) return false
        if (dozing == true) return false
        return runCatching { powerManager.isInteractive }.getOrDefault(false)
    }

    internal fun isScreenInteractive(context: Context?): Boolean =
        isAwakeAndNotDozing(
            runCatching { context?.getSystemService(PowerManager::class.java) }.getOrNull(),
            dozing = false,
        )

    private fun resolveOs4PowerManager(injector: Any?): PowerManager? = runCatching {
        val oldInjector = os4OldInjectorField?.get(injector) ?: return@runCatching null
        val context = os4ContextField?.get(oldInjector) as? Context ?: return@runCatching null
        context.getSystemService(PowerManager::class.java)
    }.getOrNull()

    private fun resolveOs3Dozing(provider: Any?): Boolean? = runCatching {
        val controller = os3StatusBarStateField?.get(provider) ?: return@runCatching null
        os3IsDozingMethod?.invoke(controller) as? Boolean
    }.getOrNull()

    internal fun logSuppressed(
        module: XposedModule,
        sbn: StatusBarNotification,
        platform: String,
    ) {
        log(module) {
            "suppressed source heads-up: platform=$platform pkg=${sbn.packageName} " +
                "id=${sbn.id} key=${sbn.key}"
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        throw NoSuchFieldException("$name not found in ${clazz.name} hierarchy")
    }
}
