package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.HandlerThread
import android.os.SystemClock
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandRequest
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam

object BluetoothIslandHook : BaseHook() {

    private const val TAG = "HyperIsland[BluetoothIsland]"
    private const val PREF_ENABLED = "pref_bluetooth_island"
    private const val PREF_SHOW_DEVICE_NAME = "pref_bluetooth_island_show_device_name"
    private const val PREF_DISPLAY_DURATION_SECONDS = "pref_bluetooth_island_display_duration_seconds"
    private const val PREF_OUTER_GLOW = "pref_bluetooth_island_outer_glow"
    private const val PREF_OUTER_GLOW_COLOR = "pref_bluetooth_island_outer_glow_color"
    private const val PREF_WHITELIST_ENABLED = "pref_bluetooth_island_whitelist_enabled"
    private const val PREF_WHITELIST_ADDRESSES = "pref_bluetooth_island_whitelist_addresses"
    private const val PREF_EVENTS = "pref_bluetooth_island_events"
    private const val EVENT_CONNECT = "connect"
    private const val EVENT_DISCONNECT = "disconnect"
    private const val EVENT_UPDATE = "update"
    private const val DEFAULT_EVENTS = "$EVENT_CONNECT,$EVENT_DISCONNECT,$EVENT_UPDATE"
    private const val NOTIF_ID = 0x48494254
    private const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
    private const val DEFAULT_DISPLAY_DURATION_SECS = 2
    /** How long a connection without a name waits for the first battery level. */
    private const val BATTERY_WAIT_MS = 3_000L
    private const val GENERIC_NAME = "Bluetooth"

    private class PendingBattery(val address: String, val nameShown: Boolean, val show: Runnable)

    @Volatile private var moduleRef: XposedModule? = null
    private val mainHandler = SafeHandler(TAG)
    private val batteryLevel by lazy { hiddenGetter("getBatteryLevel") }
    private val connection by lazy { hiddenGetter("isConnected") }

    // Main thread only.
    private var registered = false
    private val tracker = BluetoothDeviceTracker()
    private var pendingBattery: PendingBattery? = null

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        AppStart.onReady(TAG) { app -> registerReceiver(app, module) }
    }

    private fun registerReceiver(context: Context, module: XposedModule) {
        moduleRef = module
        if (registered) return
        val appContext = context.applicationContext ?: context
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(ACTION_BATTERY_LEVEL_CHANGED)
        }
        // Every signal asks the Bluetooth service for details; it may answer late while it starts or stops.
        val worker = SafeHandler(TAG, HandlerThread("HyperIslandBluetooth").apply { start() }.looper)
        appContext.registerReceiver(receiver, filter, null, worker, Context.RECEIVER_EXPORTED)
        registered = true
        IslandDispatcher.register(appContext, module)
        log(module) { "bluetooth receiver registered, enabled=${ConfigManager.getBoolean(PREF_ENABLED, false)}" }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            safely(TAG) {
                val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    ?: return@safely
                val signal = readSignal(intent, device) ?: return@safely
                val icon = if (signal.paired) {
                    BluetoothIslandIcon.forDevice(device, signal.name.orEmpty())
                } else {
                    BluetoothIslandIcon.BLUETOOTH
                }
                mainHandler.post { onSignal(context, signal, icon) }
            }
        }
    }

    private fun readSignal(intent: Intent, device: BluetoothDevice): BluetoothSignal? {
        val kind = when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> BluetoothSignal.Kind.LINK_UP
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> BluetoothSignal.Kind.LINK_DOWN
            ACTION_BATTERY_LEVEL_CHANGED -> BluetoothSignal.Kind.BATTERY
            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (state != BluetoothDevice.BOND_BONDED) return null
                BluetoothSignal.Kind.PAIRED
            }
            else -> return null
        }
        val battery = if (kind == BluetoothSignal.Kind.BATTERY) {
            intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
        } else {
            batteryLevel?.let { runCatching { it.invoke(device) as? Int }.getOrNull() } ?: -1
        }
        return BluetoothSignal(
            kind = kind,
            address = device.address ?: return null,
            name = runCatching { device.alias ?: device.name }.getOrNull()?.takeIf { it.isNotBlank() },
            paired = kind == BluetoothSignal.Kind.PAIRED ||
                runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false),
            transport = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, 0),
            linked = connection?.let { runCatching { it.invoke(device) as? Boolean }.getOrNull() },
            battery = battery.takeIf { it in 0..100 },
        )
    }

    private fun hiddenGetter(name: String) =
        runCatching { BluetoothDevice::class.java.getMethod(name) }.getOrNull()

    private fun onSignal(context: Context, signal: BluetoothSignal, icon: BluetoothIslandIcon) {
        val news = tracker.onSignal(signal, SystemClock.elapsedRealtime())
        val shown = news != null && ConfigManager.getBoolean(PREF_ENABLED, false) &&
            isDeviceAllowedByWhitelist(signal.address)
        moduleRef?.let {
            log(it) {
                "signal=${signal.kind} radio=${signal.transport} paired=${signal.paired} linked=${signal.linked} " +
                    "battery=${signal.battery} named=${signal.name != null} news=$news shown=$shown"
            }
        }
        if (news == null || !shown) return
        when (news) {
            BluetoothDeviceTracker.News.CONNECTED -> onConnected(context, signal.address, icon)
            BluetoothDeviceTracker.News.DISCONNECTED -> onDisconnected(context, signal.address, icon)
            BluetoothDeviceTracker.News.BATTERY -> onBattery(context, signal.address, icon)
        }
    }

    private fun onConnected(context: Context, address: String, icon: BluetoothIslandIcon) {
        dropPendingBattery()
        if (!isEventEnabled(EVENT_CONNECT)) return
        val title = context.moduleContext().getString(R.string.bluetooth_connected)
        val duration = getDisplayDurationSecs()
        val showName = showsDeviceName()
        if (showName) {
            // The battery takes over after half of this time.
            post(context, title, deviceName(address), icon, timeoutSecs = duration * 2, fresh = true)
        } else {
            batteryText(context, address)?.let {
                post(context, title, it, icon, timeoutSecs = duration, fresh = true)
                return
            }
        }
        val show = Runnable {
            safely(TAG) {
                pendingBattery = null
                val battery = batteryText(context, address)
                when {
                    battery != null -> post(context, title, battery, icon, timeoutSecs = duration, fresh = !showName)
                    showName -> IslandDispatcher.cancel(context, NOTIF_ID)
                    else -> post(context, title, GENERIC_NAME, icon, timeoutSecs = duration, fresh = true)
                }
            }
        }
        pendingBattery = PendingBattery(address, showName, show)
        mainHandler.postDelayed(show, if (showName) duration * 1000L else BATTERY_WAIT_MS)
    }

    private fun onDisconnected(context: Context, address: String, icon: BluetoothIslandIcon) {
        val wasNew = pendingBattery?.address == address
        dropPendingBattery()
        if (isEventEnabled(EVENT_DISCONNECT)) {
            val title = context.moduleContext().getString(R.string.bluetooth_disconnected)
            post(context, title, shownName(address), icon, timeoutSecs = getDisplayDurationSecs(), fresh = true)
        } else if (wasNew) {
            IslandDispatcher.cancel(context, NOTIF_ID)
        }
    }

    private fun onBattery(context: Context, address: String, icon: BluetoothIslandIcon) {
        val pending = pendingBattery?.takeIf { it.address == address }
        if (pending != null) {
            // The level belongs to the connection that is being shown.
            if (!pending.nameShown) {
                dropPendingBattery()
                pending.show.run()
            }
            return
        }
        if (!isEventEnabled(EVENT_UPDATE)) return
        val battery = batteryText(context, address) ?: return
        post(context, shownName(address), battery, icon, timeoutSecs = getDisplayDurationSecs(), fresh = false)
    }

    private fun dropPendingBattery() {
        pendingBattery?.let { mainHandler.removeCallbacks(it.show) }
        pendingBattery = null
    }

    private fun deviceName(address: String): String = tracker.name(address) ?: GENERIC_NAME

    private fun shownName(address: String): String =
        if (showsDeviceName()) deviceName(address) else GENERIC_NAME

    private fun batteryText(context: Context, address: String): String? {
        val level = tracker.battery(address) ?: return null
        val moduleContext = context.moduleContext()
        return moduleContext.getString(
            R.string.bluetooth_battery,
            moduleContext.getString(R.string.island_progress_percent, level),
        )
    }

    private fun showsDeviceName(): Boolean = ConfigManager.getBoolean(PREF_SHOW_DEVICE_NAME, true)

    private fun getDisplayDurationSecs(): Int =
        ConfigManager.getInt(PREF_DISPLAY_DURATION_SECONDS, DEFAULT_DISPLAY_DURATION_SECS).coerceIn(1, 86400)

    /**
     * 判断某个事件是否允许弹出岛。
     *
     * 空串表示用户在设置里把三个选项全部取消 —— 任何事件都不弹，不能回退成默认全开，
     * 否则「全不选」会被误当成「没配置」。
     */
    private fun isEventEnabled(event: String): Boolean {
        val raw = ConfigManager.getString(PREF_EVENTS, DEFAULT_EVENTS).trim()
        if (raw.isEmpty()) return false
        return raw.split(',').any { it.trim().equals(event, ignoreCase = true) }
    }

    private fun isDeviceAllowedByWhitelist(deviceAddress: String): Boolean {
        if (!ConfigManager.getBoolean(PREF_WHITELIST_ENABLED, false)) return true
        // 解析 JSON 数组，例如 ["AA:BB:CC:DD:EE:FF","11:22:33:44:55:66"]
        return ConfigManager.getString(PREF_WHITELIST_ADDRESSES, "")
            .trim().removeSurrounding("[", "]")
            .split(",")
            .any { it.trim().removeSurrounding("\"", "\"").equals(deviceAddress, ignoreCase = true) }
    }

    /** [fresh] opens a new island; otherwise the one on screen only changes its content. */
    private fun post(
        context: Context,
        title: String,
        content: String,
        icon: BluetoothIslandIcon,
        timeoutSecs: Int,
        fresh: Boolean,
    ) {
        val outerGlow = ConfigManager.getBoolean(PREF_OUTER_GLOW, false)
        val outerGlowColor = ConfigManager.getString(PREF_OUTER_GLOW_COLOR, "")
        IslandDispatcher.post(
            context,
            IslandRequest(
                title = title,
                content = content,
                icon = icon.icon,
                notifId = NOTIF_ID,
                timeoutSecs = timeoutSecs,
                firstFloat = false,
                enableFloat = false,
                isOngoing = true,
                showNotification = false,
                preserveStatusBarSmallIcon = false,
                outerGlow = outerGlow,
                islandOuterGlow = outerGlow,
                outEffectColor = outerGlowColor,
                islandOuterGlowColor = outerGlowColor,
                sourcePackage = "com.android.systemui",
                sourceChannelId = "bluetooth",
                clearBeforePost = fresh,
                cleanupAfterTimeout = true,
            ),
        )
    }
}
