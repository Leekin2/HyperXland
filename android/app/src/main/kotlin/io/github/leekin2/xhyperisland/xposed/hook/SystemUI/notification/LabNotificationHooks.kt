package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.spectrum.LabSpectrumProbe
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.proxy.ProxySourceHeadsUpSuppressHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Debug-only AOSP System UI hooks for the rooted emulator lab (`debug.xhyperisland.lab=1` on
 * non-HyperOS builds). Delegates directly to [GenericProgressHook] and
 * [ProxySourceHeadsUpSuppressHook] so no notification logic is duplicated.
 *
 * Guarded by [BuildConfig.LAB] so release builds strip this class completely, and gated by
 * [OwnIslandGateHook.isLabEnvironment] so HyperOS devices never run it.
 */
object LabNotificationHooks : BaseHook() {

    private const val TAG = "HyperIsland[LabHooks]"
    private const val AOSP_LISTENER_CLASS = "com.android.systemui.statusbar.NotificationListener"
    private const val ENTRY_CLASS =
        "com.android.systemui.statusbar.notification.collection.NotificationEntry"
    private const val VISUAL_INTERRUPTION_IMPL =
        "com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProviderImpl"
    private const val VISUAL_INTERRUPTION_DECISION =
        "com.android.systemui.statusbar.notification.interruption.VisualInterruptionDecisionProvider\$Decision"
    private const val SUPPRESS_REASON = "xhyperisland_lab_suppressed"
    private const val ACTION_LAB_CLICK_PROXY = "io.github.leekin2.xhyperisland.LAB_CLICK_PROXY_ACTION"

    @Volatile private var hooked = false
    @Volatile private var listenerRef: WeakReference<NotificationListenerService>? = null
    @Volatile private var clickReceiverRegistered = false

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (!BuildConfig.LAB) return
        if (!OwnIslandGateHook.isLabEnvironment()) return
        if (hooked) return
        synchronized(this) {
            if (hooked) return
            hooked = true
        }

        val classLoader = param.defaultClassLoader
        hookAospNotificationListener(module, classLoader)
        hookAospHeadsUpDecision(module, classLoader)
        LabSpectrumProbe.start()
    }

    private fun hookAospNotificationListener(module: XposedModule, classLoader: ClassLoader) {
        try {
            val listenerClass = classLoader.loadClass(AOSP_LISTENER_CLASS)
            val rankingMapClass =
                classLoader.loadClass("android.service.notification.NotificationListenerService\$RankingMap")

            val connected = findMethod(listenerClass, "onListenerConnected")
            module.profiledHook("LabNotificationHooks", connected).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    (chain.thisObject as? NotificationListenerService)?.let {
                        listenerRef = WeakReference(it)
                    }
                    HookUtils.getContext(classLoader)?.let { ctx ->
                        ensureLabClickReceiver(ctx, module)
                    }
                    GenericProgressHook.rememberListener(chain.thisObject)
                    val active = listenerClass.getMethod("getActiveNotifications")
                        .invoke(chain.thisObject) as? Array<*>
                    GenericProgressHook.handleListenerConnected(active, module, classLoader)
                }
                result
            }

            val posted = findMethod(
                listenerClass,
                "onNotificationPosted",
                StatusBarNotification::class.java,
                rankingMapClass,
            )
            module.profiledHook("LabNotificationHooks", posted).intercept { chain ->
                val sbn = chain.args.firstOrNull() as? StatusBarNotification
                val rMap = chain.args.getOrNull(1) as? NotificationListenerService.RankingMap
                (chain.thisObject as? NotificationListenerService)?.let {
                    if (listenerRef?.get() !== it) listenerRef = WeakReference(it)
                    GenericProgressHook.rememberListener(it)
                }
                if (!clickReceiverRegistered) {
                    runCatching {
                        HookUtils.getContext(classLoader)?.let { ctx ->
                            ensureLabClickReceiver(ctx, module)
                        }
                    }
                }
                if (sbn != null) {
                    // Finish our gate decision, proxy post, and heads-up marker before System UI
                    // evaluates visual interruption for this notification.
                    GenericProgressHook.handleNotificationPosted(sbn, rMap, module)
                    GenericProgressHook.processNotification(sbn, module, classLoader)
                    logRestyledFocusFlags(sbn, module)
                }
                chain.proceed()
            }

            val removed = runCatching {
                findMethod(
                    listenerClass,
                    "onNotificationRemoved",
                    StatusBarNotification::class.java,
                    rankingMapClass,
                    Int::class.javaPrimitiveType!!,
                )
            }.getOrElse {
                findMethod(
                    listenerClass,
                    "onNotificationRemoved",
                    StatusBarNotification::class.java,
                    rankingMapClass,
                )
            }
            module.profiledHook("LabNotificationHooks", removed).intercept { chain ->
                val result = chain.proceed()
                val reason = (chain.args.getOrNull(2) as? Int) ?: -1
                GenericProgressHook.handleNotificationRemoved(
                    chain.args.firstOrNull() as? StatusBarNotification,
                    module,
                    classLoader,
                    reason,
                )
                result
            }

            log(module) { "hooked AOSP NotificationListener lifecycle (${removed.parameterCount} args on removed)" }
        } catch (e: Throwable) {
            logError(module, "AOSP NotificationListener hook failed: ${e.brief()}")
        }
    }

    private fun hookAospHeadsUpDecision(module: XposedModule, classLoader: ClassLoader) {
        try {
            val entryClass = classLoader.loadClass(ENTRY_CLASS)
            if (!ProxySourceHeadsUpSuppressHook.prepareLabSbnField(entryClass)) {
                logError(module, "NotificationEntry.mSbn unavailable for lab heads-up hook")
                return
            }
            val providerClass = classLoader.loadClass(VISUAL_INTERRUPTION_IMPL)
            val targets = listOf("makeAndLogHeadsUpDecision", "makeUnloggedHeadsUpDecision")
                .mapNotNull { name ->
                    runCatching { providerClass.getDeclaredMethod(name, entryClass) }.getOrNull()
                }
            if (targets.isEmpty()) {
                logError(module, "no heads-up decision methods found on $VISUAL_INTERRUPTION_IMPL")
                return
            }

            var hookedAny = false
            targets.forEach { method ->
                val suppressedDecision = createSuppressedDecision(method.returnType, classLoader)
                if (suppressedDecision == null) {
                    logWarn(module, "unable to construct suppressed decision for ${method.returnType.name}")
                    return@forEach
                }
                module.profiledHook("LabNotificationHooks", method).intercept { chain ->
                    val entry = chain.args.firstOrNull()
                    val sbn = ProxySourceHeadsUpSuppressHook.suppressibleSource(entry)
                    if (sbn != null && ProxySourceHeadsUpSuppressHook.isScreenInteractive(HookUtils.getContext(classLoader))) {
                        ProxySourceHeadsUpSuppressHook.logSuppressed(module, sbn, "AOSP-Lab")
                        suppressedDecision
                    } else {
                        chain.proceed()
                    }
                }
                hookedAny = true
            }
            if (hookedAny) {
                ProxySourceHeadsUpSuppressHook.markLabHooked()
                log(module) { "hooked AOSP VisualInterruptionDecisionProviderImpl (${targets.map { it.name }})" }
            }
        } catch (e: Throwable) {
            logError(module, "AOSP heads-up decision hook failed: ${e.brief()}")
        }
    }

    private fun createSuppressedDecision(returnType: Class<*>, classLoader: ClassLoader): Any? {
        runCatching {
            val implClass = if (returnType.isInterface) {
                classLoader.loadClass("$VISUAL_INTERRUPTION_IMPL\$DecisionImpl")
            } else {
                returnType
            }
            for (ctor in implClass.declaredConstructors) {
                val params = ctor.parameterTypes
                if (params.size == 2) {
                    ctor.isAccessible = true
                    if (params[0] == Boolean::class.javaPrimitiveType && params[1] == String::class.java) {
                        return ctor.newInstance(false, SUPPRESS_REASON)
                    }
                    if (params[0] == String::class.java && params[1] == Boolean::class.javaPrimitiveType) {
                        return ctor.newInstance(SUPPRESS_REASON, false)
                    }
                }
            }
        }
        return runCatching {
            val decisionInterface = if (returnType.isInterface) {
                returnType
            } else {
                classLoader.loadClass(VISUAL_INTERRUPTION_DECISION)
            }
            Proxy.newProxyInstance(classLoader, arrayOf(decisionInterface)) { _, method, _ ->
                when (method.name) {
                    "getShouldInterrupt", "shouldInterrupt" -> false
                    "getLogReason", "logReason" -> SUPPRESS_REASON
                    "toString" -> "LabSuppressedDecision($SUPPRESS_REASON)"
                    "hashCode" -> SUPPRESS_REASON.hashCode()
                    "equals" -> false
                    else -> null
                }
            }
        }.getOrNull()
    }

    private fun ensureLabClickReceiver(context: Context, module: XposedModule) {
        if (clickReceiverRegistered) return
        synchronized(this) {
            if (clickReceiverRegistered) return
            val appCtx = runCatching { context.applicationContext }.getOrNull() ?: context
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) = safely(TAG) {
                    if (intent?.action != ACTION_LAB_CLICK_PROXY) return@safely
                    val notifId = intent.getIntExtra("proxy_notif_id", 0)
                    val actionKey = intent.getStringExtra("action_key")
                        ?: "miui.focus.action_action_notification_island_0"
                    val listener = listenerRef?.get() ?: return@safely
                    val target = listener.activeNotifications?.firstOrNull {
                        it.packageName == "com.android.systemui" && it.id == notifId
                    } ?: return@safely
                    val extras = target.notification?.extras ?: return@safely
                    val action: Notification.Action? = if (Build.VERSION.SDK_INT >= 33) {
                        extras.getParcelable(actionKey, Notification.Action::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        extras.getParcelable(actionKey)
                    }
                    val pi = action?.actionIntent ?: return@safely
                    pi.send()
                    log(module) { "lab clicked proxy action notifId=$notifId key=$actionKey" }
                }
            }
            val filter = IntentFilter(ACTION_LAB_CLICK_PROXY)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    appCtx.registerReceiver(receiver, filter)
                }
                clickReceiverRegistered = true
            }
        }
    }

    private fun logRestyledFocusFlags(sbn: StatusBarNotification, module: XposedModule) {
        if (sbn.packageName == "com.android.systemui") return
        val raw = sbn.notification?.extras?.getString("miui.focus.param") ?: return
        runCatching {
            val pv2 = org.json.JSONObject(raw).optJSONObject("param_v2") ?: return
            val ff = if (pv2.has("islandFirstFloat")) pv2.optBoolean("islandFirstFloat") else null
            val ef = if (pv2.has("enableFloat")) pv2.optBoolean("enableFloat") else null
            log(module) { "lab-focus pkg=${sbn.packageName} id=${sbn.id} firstFloat=$ff enableFloat=$ef" }
        }
    }

    private fun findMethod(clazz: Class<*>, name: String, vararg paramTypes: Class<*>): Method {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredMethod(name, *paramTypes)
            } catch (_: NoSuchMethodException) {
                current = current.superclass
            }
        }
        throw NoSuchMethodException("$name not found in ${clazz.name} hierarchy")
    }
}
