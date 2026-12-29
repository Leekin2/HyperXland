package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections

/**
 * Makes the Wi-Fi tile only disconnect, the way the Bluetooth tile of HyperOS does.
 *
 * The stock [MiuiWifiTile] switches the radio off. With this hook the first tap keeps Wi-Fi on, disconnects it and
 * stops it from joining networks by itself; the second tap undoes that. Saved networks are not touched, and the pause
 * ends by itself when the user picks a network or restarts the phone.
 *
 * 1. `newTileState()` returns a `RestrictState`, the only state that Control Center draws in the grey of the
 *    Bluetooth tile (the Wi-Fi tile normally uses a plain `BooleanState`).
 * 2. `handleClick()` pauses or resumes Wi-Fi. While Wi-Fi is off, the stock click switches it on.
 * 3. `handleUpdateState()` draws the paused tile.
 */
object WifiTileDisconnectHook : BaseHook() {

    private const val TAG = "HyperIsland[WifiTileDisconnect]"
    internal const val PREF_ENABLED = "pref_wifi_tile_disconnect_only"

    /** MiuiWifiTile 在 jadx 中显示为 p055qs，但真实 dex 类名为 qs。按优先级尝试。 */
    private val TILE_CLASS_CANDIDATES = listOf(
        "com.android.systemui.qs.tiles.MiuiWifiTile",
        "com.android.systemui.p055qs.tiles.MiuiWifiTile",
    )
    private const val STATE_INACTIVE = 1
    /** 参考 MiuiBluetoothTile.handleUpdateState：restricted 用 activeBgColor=3 渲染灰底。 */
    private const val ACTIVE_BG_COLOR_RESTRICTED = 3
    private const val WIFI_OFF_ICON_NAME = "ic_qs_wifi_off"
    private const val SYSTEMUI_PACKAGE = "com.android.systemui"

    @Volatile private var hooked = false
    @Volatile private var contextField: Field? = null
    @Volatile private var maybeLoadIconMethod: Method? = null
    @Volatile private var tileLabelMethod: Method? = null
    @Volatile private var restrictStateClass: Class<*>? = null
    @Volatile private var restrictStateCtor: Constructor<*>? = null

    private val fieldCache = Collections.synchronizedMap(mutableMapOf<String, Field?>())

    /** Wi-Fi is on, but it is disconnected and does not join a network by itself. */
    @Volatile private var paused = false
    /** The link is really gone, so the next connection comes from the user. */
    @Volatile private var sawDisconnected = false
    @Volatile private var startChecked = false
    private val mainHandler = SafeHandler(TAG)

    override fun getTag() = TAG

    override val configChangeKey = PREF_ENABLED

    /** Switched off during a pause: Wi-Fi comes back at once, not only when Control Center is opened. */
    override fun onConfigChanged() {
        mainHandler.post {
            val context = HookUtils.getContext(ClassLoader.getSystemClassLoader())
            if (paused && !enabled() && context != null) resume(context, reconnect = true)
        }
    }

    private fun enabled() = ConfigManager.getBoolean(PREF_ENABLED, false)

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (hooked) return
        val classLoader = param.defaultClassLoader

        val tileClass = TILE_CLASS_CANDIDATES.firstNotNullOfOrNull { name ->
            runCatching { Class.forName(name, false, classLoader) }.getOrNull()
        }
        if (tileClass == null) {
            logError(module, "MiuiWifiTile not found, candidates=$TILE_CLASS_CANDIDATES")
            return
        }

        contextField = findField(tileClass, "mContext")
        maybeLoadIconMethod = runCatching {
            tileClass.getMethod("maybeLoadResourceIcon", Int::class.javaPrimitiveType)
        }.getOrNull()
        tileLabelMethod = runCatching { tileClass.getMethod("getTileLabel") }.getOrNull()

        val newStateMethod = tileClass.declaredMethods.firstOrNull {
            it.name == "newTileState" && it.parameterCount == 0
        }
        val clickMethod = tileClass.declaredMethods.firstOrNull {
            it.name == "handleClick" && it.parameterCount == 1
        }
        val updateMethod = tileClass.declaredMethods.firstOrNull {
            it.name == "handleUpdateState" && it.parameterCount == 2
        }
        if (newStateMethod == null || clickMethod == null || updateMethod == null) {
            logError(
                module,
                "MiuiWifiTile methods missing: new=$newStateMethod " +
                    "click=$clickMethod update=$updateMethod",
            )
            return
        }

        // Derive RestrictState from the state type used by this SystemUI build instead
        // of hard-coding an obfuscated plugin package name.
        restrictStateClass = findRestrictStateClass(classLoader, updateMethod.parameterTypes[0])

        restrictStateCtor = restrictStateClass?.declaredConstructors?.firstOrNull()
            ?.apply { isAccessible = true }

        if (restrictStateClass == null || restrictStateCtor == null) {
            logWarn(module, "RestrictState unavailable for ${updateMethod.parameterTypes[0].name}")
        }

        // Once System UI runs, its tiles exist with the plain state, and a tile must not mix the two kinds.
        if (restrictStateClass != null && HookUtils.getContext(ClassLoader.getSystemClassLoader()) == null) {
            module.profiledHook("WifiTileDisconnectHook", newStateMethod).intercept { chain ->
                runCatching { restrictStateCtor?.newInstance() }.getOrNull() ?: chain.proceed()
            }
        }

        module.profiledHook("WifiTileDisconnectHook", clickMethod).intercept { chain ->
            val handled = runCatching {
                handleWifiClick(module, chain.thisObject)
            }.getOrElse {
                logError(module, "handleClick failed: ${it.brief()}")
                false
            }
            if (handled) null else chain.proceed()
        }

        module.profiledHook("WifiTileDisconnectHook", updateMethod).intercept { chain ->
            val result = chain.proceed()
            runCatching {
                overrideState(chain.thisObject, chain.args.getOrNull(0))
            }.onFailure {
                logError(module, "overrideState failed: ${it.brief()}")
            }
            result
        }

        hooked = true
        log(module) { "hooked ${tileClass.name} (wifi disconnect-only, restrictState=${restrictStateClass != null})" }
    }

    /** Returns false when the stock click should run, which also switches Wi-Fi on while it is off. */
    private fun handleWifiClick(module: XposedModule, tile: Any?): Boolean {
        if (tile == null || !enabled()) return false
        val context = tileContext(tile) ?: return false
        val wifi = wifiManager(context) ?: return false
        if (!wifi.isWifiEnabled) return false
        if (paused) {
            resume(context, reconnect = true)
        } else if (!pause(context, wifi, connected = readBoolean(tile, "isConnected"))) {
            logWarn(module, "allowAutojoinGlobal is not available, the stock tile stays in charge")
            return false
        }
        log(module) { "paused=$paused" }
        refreshTile(module, tile)
        return true
    }

    @Suppress("DEPRECATION")
    private fun pause(context: Context, wifi: WifiManager, connected: Boolean): Boolean {
        if (!allowJoining(wifi, false)) return false
        sawDisconnected = !connected
        paused = true
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                wifiLink,
                mainHandler,
            )
        }
        wifi.disconnect()
        return true
    }

    @Suppress("DEPRECATION")
    private fun resume(context: Context, reconnect: Boolean) {
        paused = false
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(wifiLink) }
        val wifi = wifiManager(context) ?: return
        allowJoining(wifi, true)
        if (reconnect) wifi.reconnect()
    }

    /** A system API, so it is not in the SDK. It changes no saved network and is forgotten when the phone restarts. */
    private fun allowJoining(wifi: WifiManager, allowed: Boolean): Boolean = runCatching {
        WifiManager::class.java.getMethod("allowAutojoinGlobal", Boolean::class.javaPrimitiveType).invoke(wifi, allowed)
    }.isSuccess

    /** Ends the pause when the user connects to a network, also while Control Center is closed. */
    private val wifiLink = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) = safely(TAG) { sawDisconnected = true }

        override fun onAvailable(network: Network) = safely(TAG) {
            val context = HookUtils.getContext(ClassLoader.getSystemClassLoader())
            if (paused && sawDisconnected && context != null) resume(context, reconnect = false)
        }
    }

    /** Draws the paused tile like the restricted Bluetooth tile. */
    private fun overrideState(tile: Any?, state: Any?) {
        if (state == null || tile == null) return
        val context = tileContext(tile) ?: return
        val wifi = wifiManager(context) ?: return
        if (!startChecked) {
            // System UI may have restarted during a pause, which only the Wi-Fi service remembers.
            startChecked = true
            allowJoining(wifi, true)
        }
        if (paused && !wifi.isWifiEnabled) resume(context, reconnect = false)

        // The plain state looks like a tile that is off; the grey one comes with the next start of System UI.
        val restricted = restrictStateClass?.isInstance(state) == true
        if (restricted) {
            // Written on every update, so that nothing of the paused look is left behind.
            setBooleanField(state, "isRestricted", paused)
            // 关键：模仿蓝牙 restricted 状态，让控制中心绘制灰底
            setIntField(state, "activeBgColor", if (paused) ACTIVE_BG_COLOR_RESTRICTED else 0)
        }
        if (!paused) return

        setIntField(state, "state", STATE_INACTIVE)
        setBooleanField(state, "value", false)
        setBooleanField(state, "isTransient", false)
        setBooleanField(state, "dualTarget", true)
        buildOffIcon(context, tile)?.let { setObjectField(state, "icon", it) }
        safeTileLabel(tile)?.let { setObjectField(state, "label", it) }
    }

    private fun wifiManager(context: Context): WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private fun buildOffIcon(ctx: Context, tile: Any): Any? {
        val resId = runCatching {
            ctx.resources.getIdentifier(WIFI_OFF_ICON_NAME, "drawable", SYSTEMUI_PACKAGE)
                .takeIf { it != 0 }
                ?: ctx.resources.getIdentifier(WIFI_OFF_ICON_NAME, "drawable", ctx.packageName)
        }.getOrDefault(0)
        if (resId == 0) return null
        return runCatching { maybeLoadIconMethod?.invoke(tile, resId) }.getOrNull()
    }

    private fun safeTileLabel(tile: Any): Any? =
        runCatching { tileLabelMethod?.invoke(tile) }.getOrNull()

    private fun refreshTile(module: XposedModule, tile: Any) {
        runCatching {
            tile.javaClass.getMethod("refreshState", Any::class.java).invoke(tile, null)
        }.onFailure {
            logError(module, "refreshState failed: ${it.brief()}")
        }
    }

    private fun tileContext(tile: Any): Context? =
        runCatching { contextField?.get(tile) as? Context }.getOrNull()

    private fun findRestrictStateClass(classLoader: ClassLoader, stateClass: Class<*>): Class<*>? {
        val stateName = stateClass.name
        val stateSuffix = "\$State"
        if (!stateName.endsWith(stateSuffix)) return null
        return runCatching {
            classLoader.loadClass(stateName.removeSuffix(stateSuffix) + "\$RestrictState")
        }.getOrNull()
    }

    private fun readBoolean(target: Any, name: String): Boolean =
        runCatching { fieldOf(target.javaClass, name)?.getBoolean(target) ?: false }
            .getOrDefault(false)

    private fun setIntField(target: Any, name: String, value: Int) {
        runCatching { fieldOf(target.javaClass, name)?.setInt(target, value) }
    }

    private fun setBooleanField(target: Any, name: String, value: Boolean) {
        runCatching { fieldOf(target.javaClass, name)?.setBoolean(target, value) }
    }

    private fun setObjectField(target: Any, name: String, value: Any?) {
        runCatching { fieldOf(target.javaClass, name)?.set(target, value) }
    }

    private fun fieldOf(clazz: Class<*>, name: String): Field? {
        val key = "${clazz.name}#$name"
        return fieldCache[key] ?: findField(clazz, name)?.also { fieldCache[key] = it }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                return current.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }
}
