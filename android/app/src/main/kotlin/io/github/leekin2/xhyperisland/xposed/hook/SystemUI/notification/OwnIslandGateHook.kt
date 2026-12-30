package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Opens HyperOS's Super Island whitelist gates solely for our own proxy notifications
 * and user-selected packages, leaving every other app under HyperOS's native rules.
 *
 * Also acts as the single authority for [canShowIsland]: both the plugin gates must be hooked and
 * the device must report focus/island support using the same flags as the System UI plugin.
 */
object OwnIslandGateHook : BaseHook() {

    private const val TAG = "HyperIsland[OwnIslandGate]"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"
    private const val SYSTEM_UI_PKG = "com.android.systemui"

    private const val FOCUS_UTILS_CLASS = "miui.systemui.notification.focus.FocusNotifUtils"
    private const val SETTINGS_MANAGER_CLASS = "miui.systemui.notification.NotificationSettingsManager"
    private const val SIGNATURE_CHECKER_CLASS = "miui.systemui.notification.focus.SignatureChecker"
    private const val WINDOW_VIEW_CREATOR_CLASS =
        "miui.systemui.dynamicisland.window.DynamicIslandWindowViewCreator"
    private const val DYNAMIC_FEATURE_CONFIG_CLASS = "miui.systemui.dynamicisland.DynamicFeatureConfig"

    private const val SETTING_FOCUS_PROTOCOL = "notification_focus_protocol"
    private const val ISLAND_PROPERTY = "persist.sys.feature.island"
    private const val LAB_PROPERTY = "debug.xhyperisland.lab"
    private const val HYPEROS_PROPERTY = "ro.mi.os.version.name"

    /** True once [onInit] ran in System UI; lets cross-process callers know whether the gate exists. */
    @Volatile
    var initialized: Boolean = false
        private set

    /** True only when the plugin gate that decides about the island itself is hooked. */
    @Volatile
    private var gatesHooked: Boolean = false

    @Volatile
    private var labOverride: Boolean = false

    @Volatile
    private var moduleRef: XposedModule? = null

    @Volatile
    private var defaultLoaderRef: ClassLoader? = null

    @Volatile
    private var pluginLoaderRef: WeakReference<ClassLoader>? = null

    @Volatile
    private var gateStates: String = "not found"

    private val availability = IslandAvailability()

    @Volatile
    private var cachedAllowedPackages: Set<String>? = null

    private val hookedLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>()),
    )
    private val hookedMethods = ConcurrentHashMap.newKeySet<Method>()

    override fun getTag() = TAG

    override fun onConfigChanged() {
        cachedAllowedPackages = null
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        initialized = true
        moduleRef = module
        defaultLoaderRef = param.defaultClassLoader
        if (isLabEnvironment()) {
            labOverride = true
            log(module) { "island gates: none on this device, treated as open for the lab" }
        }
        hookLoader(module, param.defaultClassLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { pluginLoader ->
            hookLoader(module, pluginLoader)
        }
    }

    /**
     * Single source of truth for whether an island can actually be displayed on this device.
     * Heads-ups are held and proxy notifications are posted only when this returns true.
     */
    fun canShowIsland(context: Context? = null): Boolean {
        val result = availability.evaluate(
            gatesHooked = gatesHooked,
            labOverride = labOverride,
            nowMs = SystemClock.elapsedRealtime(),
        ) {
            probeDeviceSupport(context)
        }
        if (result.warnUnreadable) {
            moduleRef?.let {
                logWarn(it, "failed to read island support flags; treating island as unavailable")
            }
        }
        return result.available
    }

    /** For the status report; [detail] only names our own checks. */
    data class Status(val open: Boolean, val hooked: Boolean, val detail: String)

    fun status(context: Context): Status {
        val probe = probeDeviceSupport(context)
        return Status(
            open = canShowIsland(context),
            hooked = gatesHooked || labOverride,
            detail = "gates[$gateStates] window=${probe.hasWindowViewCreator} " +
                "feature=${probe.islandFeature} property=${readIslandProperty()} protocol=${probe.focusProtocol} lab=$labOverride",
        )
    }

    /**
     * A virtual phone has none of HyperOS's gates, so the message flow would never start there.
     * Only a debug build with the lab property enabled, on a non-HyperOS system, may use lab mode.
     */
    internal fun isLabEnvironment(): Boolean = BuildConfig.LAB && runCatching {
        val get = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
        get.invoke(null, LAB_PROPERTY) == "1" && (get.invoke(null, HYPEROS_PROPERTY) as? String).isNullOrEmpty()
    }.getOrDefault(false)

    /** What the phone itself says about the island; "unset" means HyperOS's default, which is on. */
    private fun readIslandProperty(): String = runCatching {
        val get = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
        (get.invoke(null, ISLAND_PROPERTY) as? String).orEmpty().ifEmpty { "unset" }
    }.getOrDefault("unknown")

    private fun probeDeviceSupport(context: Context?): IslandAvailability.Probe {
        val pluginLoader = pluginLoaderRef?.get()
        val hasCreator = pluginLoader != null && hasClass(pluginLoader, WINDOW_VIEW_CREATOR_CLASS)
        // Do not fall back to persist.sys.feature.island (which defaults to true): without the
        // plugin's DynamicFeatureConfig class, the island itself does not exist on the device.
        val islandFeature = if (pluginLoader != null && hasCreator) {
            readPluginIslandFeature(pluginLoader)
        } else {
            false
        }
        val ctx = context ?: defaultLoaderRef?.let { HookUtils.getContext(it) }
        val focusProtocol = if (ctx == null) {
            null
        } else {
            runCatching {
                Settings.System.getInt(ctx.contentResolver, SETTING_FOCUS_PROTOCOL, 0)
            }.getOrNull()
        }
        return IslandAvailability.Probe(
            hasWindowViewCreator = hasCreator,
            islandFeature = islandFeature,
            focusProtocol = focusProtocol,
        )
    }

    private fun hasClass(loader: ClassLoader, className: String): Boolean = try {
        Class.forName(className, false, loader)
        true
    } catch (_: Throwable) {
        false
    }

    private fun readPluginIslandFeature(loader: ClassLoader): Boolean? {
        val clazz = try {
            Class.forName(DYNAMIC_FEATURE_CONFIG_CLASS, false, loader)
        } catch (_: ClassNotFoundException) {
            return false
        } catch (_: Throwable) {
            return null
        }
        return runCatching {
            val instance = clazz.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
            clazz.getMethod("getFEATURE_DYNAMIC_ISLAND").invoke(instance) as? Boolean
        }.getOrNull()
    }

    private fun hookLoader(module: XposedModule, loader: ClassLoader) {
        synchronized(hookedLoaders) {
            if (!hookedLoaders.add(loader)) return
        }

        val focusGate = hookGate(module, loader, FOCUS_UTILS_CLASS, "canShowFocus") { args ->
            val notifications = args.filterIsInstance<StatusBarNotification>()
            if (notifications.isNotEmpty()) {
                notifications.any(::isOwnNotification)
            } else {
                // HyperOS 3 asks with nothing but the package name and the user id.
                args.any { it is String && isAllowedPackage(it) }
            }
        }
        val settingsGate = hookGate(module, loader, SETTINGS_MANAGER_CLASS, "canShowFocus", ::isOwnOrAllowed)
        val customGate = hookGate(module, loader, SETTINGS_MANAGER_CLASS, "canCustomFocus", ::isOwnOrAllowed)
        val signatureGate = hookGate(module, loader, SIGNATURE_CHECKER_CLASS, "checkSignatures") { args ->
            (args.firstOrNull() as? String)?.let(::isAllowedPackage) == true
        }

        val gates = listOf(focusGate, settingsGate, customGate, signatureGate)
        if (gates.all { it == Gate.MISSING }) {
            // Not the plugin's class loader; it may be asked again once the plugin is loaded.
            hookedLoaders.remove(loader)
            return
        }
        pluginLoaderRef = WeakReference(loader)
        // FocusNotifUtils has the last word. Older plugins without it ask the settings manager directly.
        if (focusGate == Gate.HOOKED || (focusGate == Gate.MISSING && settingsGate == Gate.HOOKED)) {
            gatesHooked = true
        }
        gateStates = "focus=$focusGate settings=$settingsGate custom=$customGate signature=$signatureGate"
        log(module) {
            "island gates: $gateStates gatesHooked=$gatesHooked available=${canShowIsland()}"
        }
    }

    private enum class Gate { HOOKED, MISSING, FAILED }

    private fun hookGate(
        module: XposedModule,
        loader: ClassLoader,
        className: String,
        methodName: String,
        allows: (List<Any?>) -> Boolean,
    ): Gate {
        val clazz = try {
            Class.forName(className, false, loader)
        } catch (_: ClassNotFoundException) {
            return Gate.MISSING
        } catch (e: Throwable) {
            logWarn(module, "$className unavailable: ${e.brief()}")
            return Gate.FAILED
        }
        return try {
            val methods = clazz.declaredMethods.filter {
                it.name == methodName && it.returnType == Boolean::class.javaPrimitiveType
            }
            if (methods.isEmpty()) return Gate.MISSING
            methods.forEach { method ->
                // A child loader finds the same class again through its parent.
                if (!hookedMethods.add(method)) return@forEach
                module.profiledHook("OwnIslandGateHook", method).intercept { chain ->
                    val allow = runCatching { allows(chain.args) }.getOrDefault(false)
                    if (allow) true else chain.proceed()
                }
            }
            Gate.HOOKED
        } catch (e: Throwable) {
            logWarn(module, "$className.$methodName hook failed: ${e.brief()}")
            Gate.FAILED
        }
    }

    private fun isOwnOrAllowed(args: List<Any?>): Boolean = args.any { arg ->
        (arg is StatusBarNotification && isOwnNotification(arg)) ||
            (arg is String && isAllowedPackage(arg))
    }

    private fun isOwnNotification(sbn: StatusBarNotification): Boolean {
        val notif = sbn.notification ?: return false
        val extras = notif.extras
        if (extras?.getString(EXTRA_OWNER) == OWNER_MARKER) return true
        if (sbn.packageName == SYSTEM_UI_PKG) {
            val ch = notif.channelId
            if (ch == IslandDispatchContract.CHANNEL_ID ||
                ch == IslandDispatchContract.SILENT_CHANNEL_ID
            ) {
                return true
            }
        }
        return false
    }

    private fun isAllowedPackage(pkg: String): Boolean {
        if (pkg == SYSTEM_UI_PKG) return true
        return pkg in allowedPackages()
    }

    private fun allowedPackages(): Set<String> {
        cachedAllowedPackages?.let { return it }
        val parsed = ConfigManager.getString("pref_generic_whitelist")
            .split(',')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        cachedAllowedPackages = parsed
        return parsed
    }
}
