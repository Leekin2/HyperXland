package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Build
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.GenericProgressHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandRequest
import io.github.leekin2.xhyperisland.xposed.utils.AppStart
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.Executor

/**
 * Displays a Super Island while the personal Wi-Fi hotspot is enabled, showing connected client
 * count, session data usage, or live speed.
 *
 * Privacy: NEVER reads or logs SSID, passphrase, SoftApConfiguration, or client MAC addresses.
 * Reliability: reads existing hotspot state when enabled mid-session or after System UI restart,
 * pauses traffic polling while screen is off or when traffic is not displayed, renews silently
 * every 50 minutes before the 1-hour HyperOS timeout, respects user dismissal for the current
 * hotspot session, avoids duplicating a ROM-native hotspot island, and cleanly unregisters all
 * callbacks and cancels its island when disabled.
 */
object HotspotIslandHook : BaseHook() {

    private const val TAG = "HyperIsland[HotspotIsland]"
    internal const val PREF_ENABLED = "pref_hotspot_island"
    internal const val PREF_SHOW_ZERO = "pref_hotspot_island_show_zero"
    internal const val PREF_ICON_COLOR = "pref_hotspot_island_icon_color"
    internal const val PREF_LEFT_MODE = "pref_hotspot_island_left_mode"
    internal const val PREF_RIGHT_MODE = "pref_hotspot_island_right_mode"

    internal const val NOTIF_ID = 0x48494853 // "HIHS"
    private const val WIFI_AP_STATE_ENABLED = 13
    private const val POLL_INTERVAL_MS = 2_000L
    private const val NETSTATS_QUERY_INTERVAL_MS = 12_000L
    private const val RENEWAL_INTERVAL_MS = 50L * 60L * 1_000L

    private val workerThread by lazy { HandlerThread("HyperIslandHotspot").apply { start() } }
    private val worker by lazy { SafeHandler(TAG, workerThread.looper) }
    private val workerExecutor = Executor { runnable -> worker.post(runnable) }

    // Accessed strictly on [worker]:
    private var appContext: Context? = null
    private var moduleRef: XposedModule? = null
    private var callbacksRegistered = false
    private var softApCallbackProxy: Any? = null
    private var tetheringCallbackProxy: Any? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var screenInteractive = true
    private var hotspotActive = false
    private var dismissedForSession = false
    private var connectedClients: Int? = null
    private var activeTetherIface: String? = null
    private var sessionStartMonoMs: Long = 0L
    private var lastNetStatsQueryMonoMs: Long = 0L
    private var lastPostedMonoMs: Long = 0L
    private var lastPostedKey: String? = null
    private var islandVisible = false
    private val meter = HotspotTrafficMeter()

    private val pollRunnable = Runnable {
        safely(TAG) {
            pollTrafficOnWorker()
        }
    }

    private val renewRunnable = Runnable {
        safely(TAG) {
            renewIslandOnWorker()
        }
    }

    override fun getTag() = TAG

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        if (param.packageName != "com.android.systemui") return
        AppStart.onReady(TAG) { app ->
            worker.post {
                safely(TAG) {
                    appContext = app.applicationContext ?: app
                    moduleRef = module
                    if (isEnabled()) {
                        startTrackingOnWorker()
                    }
                }
            }
        }
    }

    override fun onConfigChanged() {
        worker.post {
            safely(TAG) {
                val ctx = appContext ?: return@safely
                if (!isEnabled()) {
                    stopTrackingOnWorker(ctx)
                } else {
                    if (!callbacksRegistered) {
                        startTrackingOnWorker()
                    } else if (!dismissedForSession) {
                        updateIslandOnWorker(force = true)
                        syncTimersOnWorker(immediatePoll = false)
                    }
                }
            }
        }
    }

    /** Called by [GenericProgressHook] or [IslandSwipeActionHook] when the user swipes/cancels our hotspot island. */
    internal fun onUserDismissed() {
        worker.post {
            safely(TAG) {
                if (!hotspotActive && !islandVisible) return@safely
                dismissedForSession = true
                islandVisible = false
                lastPostedKey = null
                lastPostedMonoMs = 0L
                worker.removeCallbacks(pollRunnable)
                worker.removeCallbacks(renewRunnable)
                appContext?.let { IslandDispatcher.cancel(it, NOTIF_ID) }
            }
        }
    }

    /** Called when a ROM-native hotspot island appears or disappears so we react without polling. */
    internal fun onNativeHotspotChanged() {
        if (!callbacksRegistered) return
        worker.post {
            safely(TAG) {
                if (!hotspotActive || !isEnabled() || dismissedForSession) return@safely
                updateIslandOnWorker(force = false)
                syncTimersOnWorker(immediatePoll = false)
            }
        }
    }

    private fun isEnabled(): Boolean = ConfigManager.getBoolean(PREF_ENABLED, false)

    private fun needsTrafficDisplay(): Boolean {
        val leftMode = HotspotSideMode.fromStored(ConfigManager.getString(PREF_LEFT_MODE, HotspotSideMode.CLIENTS.storedValue))
        val rightMode = HotspotSideMode.fromStored(ConfigManager.getString(PREF_RIGHT_MODE, HotspotSideMode.SPEED.storedValue))
        return leftMode.needsTraffic() || rightMode.needsTraffic()
    }

    private fun runOnWorker(action: () -> Unit) {
        if (Looper.myLooper() === workerThread.looper) {
            safely(TAG, action)
        } else {
            worker.post { safely(TAG, action) }
        }
    }

    private fun startTrackingOnWorker() {
        val ctx = appContext ?: return
        val mod = moduleRef ?: return
        if (callbacksRegistered) return
        dismissedForSession = false
        IslandDispatcher.register(ctx, mod)
        val pm = runCatching { ctx.getSystemService(PowerManager::class.java) }.getOrNull()
        screenInteractive = pm?.isInteractive ?: true
        registerScreenReceiverOnWorker(ctx)
        registerSoftApCallbackOnWorker(ctx)
        registerTetheringCallbackOnWorker(ctx)
        callbacksRegistered = true

        // Read existing AP state immediately so enabling mid-session or after System UI restart works.
        if (readInitialWifiApEnabled(ctx) && !hotspotActive) {
            onHotspotStateChangedOnWorker(enabled = true)
        }
    }

    private fun stopTrackingOnWorker(ctx: Context) {
        worker.removeCallbacks(pollRunnable)
        worker.removeCallbacks(renewRunnable)
        if (callbacksRegistered) {
            unregisterSoftApCallbackOnWorker(ctx)
            unregisterTetheringCallbackOnWorker(ctx)
            unregisterScreenReceiverOnWorker(ctx)
            callbacksRegistered = false
        }
        hotspotActive = false
        dismissedForSession = false
        connectedClients = null
        activeTetherIface = null
        sessionStartMonoMs = 0L
        lastNetStatsQueryMonoMs = 0L
        lastPostedMonoMs = 0L
        meter.reset()
        cancelIslandOnWorker(ctx)
    }

    private fun registerScreenReceiverOnWorker(ctx: Context) {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = safely(TAG) {
                val action = intent?.action ?: return@safely
                worker.post {
                    safely(TAG) {
                        when (action) {
                            Intent.ACTION_SCREEN_OFF -> {
                                screenInteractive = false
                                worker.removeCallbacks(pollRunnable)
                            }
                            Intent.ACTION_SCREEN_ON -> {
                                screenInteractive = true
                                syncTimersOnWorker(immediatePoll = true)
                            }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                ctx.registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        }.onFailure { e ->
            moduleRef?.let { logWarn(it, "screen receiver failed: ${e.brief()}") }
        }
    }

    private fun unregisterScreenReceiverOnWorker(ctx: Context) {
        val receiver = screenReceiver ?: return
        screenReceiver = null
        runCatching { ctx.unregisterReceiver(receiver) }
    }

    private fun registerSoftApCallbackOnWorker(ctx: Context) {
        runCatching {
            val wifiManager = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val callbackInterface = Class.forName("android.net.wifi.WifiManager\$SoftApCallback")
            val proxy = createCallbackProxy(callbackInterface, "SoftApCallback") { method, args ->
                when (method.name) {
                    "onStateChanged" -> {
                        val state = readSoftApState(args?.getOrNull(0)) ?: return@createCallbackProxy
                        runOnWorker {
                            onHotspotStateChangedOnWorker(enabled = state == WIFI_AP_STATE_ENABLED)
                        }
                    }
                    "onConnectedClientsChanged" -> {
                        val count = readTotalClients(args) ?: return@createCallbackProxy
                        runOnWorker {
                            onConnectedClientsChangedOnWorker(count)
                        }
                    }
                }
            }
            val registerMethod = wifiManager.javaClass.getMethod(
                "registerSoftApCallback",
                Executor::class.java,
                callbackInterface,
            )
            registerMethod.invoke(wifiManager, workerExecutor, proxy)
            softApCallbackProxy = proxy
        }.onFailure { e ->
            moduleRef?.let { logWarn(it, "SoftApCallback unavailable: ${e.brief()}") }
        }
    }

    /**
     * Android first calls `onConnectedClientsChanged(SoftApInfo, List)` for each changed band, then always
     * `onConnectedClientsChanged(List)` with everyone. Counting a single band would show too few devices,
     * or close the island for a moment when the last device of one band leaves.
     * Privacy: reads ONLY list.size; never inspects WifiClient or MAC addresses.
     */
    internal fun readTotalClients(args: Array<out Any?>?): Int? = (args?.singleOrNull() as? List<*>)?.size

    /**
     * Older Android calls `onStateChanged(int, int)`, newer Android `onStateChanged(SoftApState)`.
     * The interface's default method that turns the second into the first never runs on a proxy.
     */
    internal fun readSoftApState(value: Any?): Int? = when (value) {
        null -> null
        is Number -> value.toInt()
        else -> runCatching { (value.javaClass.getMethod("getState").invoke(value) as? Number)?.toInt() }
            .onFailure { e -> moduleRef?.let { logWarn(it, "SoftApState unreadable: ${e.brief()}") } }
            .getOrNull()
    }

    private fun unregisterSoftApCallbackOnWorker(ctx: Context) {
        val proxy = softApCallbackProxy ?: return
        softApCallbackProxy = null
        runCatching {
            val wifiManager = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val callbackInterface = Class.forName("android.net.wifi.WifiManager\$SoftApCallback")
            val unregisterMethod = wifiManager.javaClass.getMethod("unregisterSoftApCallback", callbackInterface)
            unregisterMethod.invoke(wifiManager, proxy)
        }
    }

    private fun registerTetheringCallbackOnWorker(ctx: Context) {
        runCatching {
            val tmClass = Class.forName("android.net.TetheringManager")
            val tm = ctx.getSystemService(tmClass) ?: return
            val cbInterface = Class.forName("android.net.TetheringManager\$TetheringEventCallback")
            val proxy = createCallbackProxy(cbInterface, "TetheringEventCallback") { method, args ->
                when (method.name) {
                    "onTetheredInterfacesChanged",
                    "onTetheredInterfacePairsChanged",
                    -> {
                        val raw = args?.getOrNull(0) as? Collection<*>
                        val iface = pickWifiTetherIface(raw)
                        runOnWorker {
                            activeTetherIface = iface
                        }
                    }
                }
            }
            val registerMethod = tmClass.getMethod("registerTetheringEventCallback", Executor::class.java, cbInterface)
            registerMethod.invoke(tm, workerExecutor, proxy)
            tetheringCallbackProxy = proxy
        }.onFailure { e ->
            moduleRef?.let { logWarn(it, "TetheringEventCallback unavailable: ${e.brief()}") }
        }
    }

    private fun unregisterTetheringCallbackOnWorker(ctx: Context) {
        val proxy = tetheringCallbackProxy ?: return
        tetheringCallbackProxy = null
        runCatching {
            val tmClass = Class.forName("android.net.TetheringManager")
            val tm = ctx.getSystemService(tmClass) ?: return
            val cbInterface = Class.forName("android.net.TetheringManager\$TetheringEventCallback")
            val unregisterMethod = tmClass.getMethod("unregisterTetheringEventCallback", cbInterface)
            unregisterMethod.invoke(tm, proxy)
        }
    }

    /**
     * Builds a dynamic proxy with identity-based `equals`, `hashCode`, and `toString` so Android
     * system services (`TetheringManager` ArrayMap/HashMap, `WifiManager` callback lists) can
     * register, look up, and unregister the proxy without NPEs or leaks.
     */
    internal fun createCallbackProxy(
        callbackInterface: Class<*>,
        label: String,
        onInvoke: (Method, Array<out Any?>?) -> Unit,
    ): Any = Proxy.newProxyInstance(
        callbackInterface.classLoader,
        arrayOf(callbackInterface),
    ) { proxy, method, args ->
        if (method.declaringClass == Any::class.java) {
            return@newProxyInstance when (method.name) {
                "equals" -> proxy === args?.getOrNull(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Hotspot$label@${Integer.toHexString(System.identityHashCode(proxy))}"
                else -> null
            }
        }
        safely(TAG) {
            onInvoke(method, args)
        }
        defaultReturnValue(method.returnType)
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
        Boolean::class.javaPrimitiveType -> false
        Byte::class.javaPrimitiveType -> 0.toByte()
        Short::class.javaPrimitiveType -> 0.toShort()
        Char::class.javaPrimitiveType -> '\u0000'
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        else -> null
    }

    private fun readInitialWifiApEnabled(ctx: Context): Boolean = runCatching {
        val wifiManager = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return@runCatching false
        val state = wifiManager.javaClass.getMethod("getWifiApState").invoke(wifiManager) as? Int
        state == WIFI_AP_STATE_ENABLED
    }.getOrDefault(false)

    private fun pickWifiTetherIface(items: Collection<*>?): String? {
        if (items.isNullOrEmpty()) return null
        val names = items.mapNotNull { entry ->
            when (entry) {
                is String -> entry
                null -> null
                else -> runCatching {
                    val type = entry.javaClass.getMethod("getType").invoke(entry) as? Int
                    if (type == 0) entry.javaClass.getMethod("getInterface").invoke(entry) as? String
                    else null
                }.getOrNull()
            }
        }
        return names.firstOrNull {
            it.startsWith("wlan") || it.startsWith("ap") || it.startsWith("swlan") || it.startsWith("softap")
        } ?: names.firstOrNull()
    }

    private fun onHotspotStateChangedOnWorker(enabled: Boolean) {
        if (!isEnabled()) return
        if (enabled) {
            if (!hotspotActive) {
                hotspotActive = true
                dismissedForSession = false
                // The callback reports clients only when they change, so no report yet means none.
                connectedClients = if (softApCallbackProxy != null) 0 else null
                sessionStartMonoMs = SystemClock.elapsedRealtime()
                lastNetStatsQueryMonoMs = 0L
                lastPostedMonoMs = 0L
                meter.reset()
            }
            if (!dismissedForSession) {
                updateIslandOnWorker(force = true)
                syncTimersOnWorker(immediatePoll = false)
            }
        } else {
            hotspotActive = false
            dismissedForSession = false
            connectedClients = null
            sessionStartMonoMs = 0L
            lastNetStatsQueryMonoMs = 0L
            lastPostedMonoMs = 0L
            meter.reset()
            worker.removeCallbacks(pollRunnable)
            worker.removeCallbacks(renewRunnable)
            appContext?.let(::cancelIslandOnWorker)
        }
    }

    private fun onConnectedClientsChangedOnWorker(count: Int) {
        if (!isEnabled()) return
        val safeCount = count.coerceAtLeast(0)
        if (!hotspotActive) {
            val ctx = appContext ?: return
            if (safeCount <= 0 || !readInitialWifiApEnabled(ctx)) return
            hotspotActive = true
            dismissedForSession = false
            sessionStartMonoMs = SystemClock.elapsedRealtime()
            lastNetStatsQueryMonoMs = 0L
            lastPostedMonoMs = 0L
            meter.reset()
        }
        connectedClients = safeCount
        if (dismissedForSession) return
        updateIslandOnWorker(force = false)
        syncTimersOnWorker(immediatePoll = false)
    }

    private fun syncTimersOnWorker(immediatePoll: Boolean) {
        worker.removeCallbacks(pollRunnable)
        worker.removeCallbacks(renewRunnable)
        if (!hotspotActive || dismissedForSession || !isEnabled()) return
        if (islandVisible) {
            val elapsed = if (lastPostedMonoMs > 0L) {
                (SystemClock.elapsedRealtime() - lastPostedMonoMs).coerceAtLeast(0L)
            } else {
                0L
            }
            val delay = (RENEWAL_INTERVAL_MS - elapsed).coerceAtLeast(1_000L)
            worker.postDelayed(renewRunnable, delay)
        }
        if (screenInteractive && needsTrafficDisplay()) {
            if (immediatePoll) worker.post(pollRunnable)
            else worker.postDelayed(pollRunnable, POLL_INTERVAL_MS)
        }
    }

    private fun pollTrafficOnWorker() {
        if (!hotspotActive || dismissedForSession || !screenInteractive || !isEnabled()) return
        if (!needsTrafficDisplay()) return
        val ctx = appContext ?: return
        val nowMono = SystemClock.elapsedRealtime()
        val netStatsBytes = if (
            lastNetStatsQueryMonoMs == 0L ||
            nowMono - lastNetStatsQueryMonoMs >= NETSTATS_QUERY_INTERVAL_MS
        ) {
            lastNetStatsQueryMonoMs = nowMono
            queryTetheringStatsBytes(ctx, nowMono)
        } else {
            -1L
        }
        val ifaceBytes = queryIfaceBytes(activeTetherIface)
        meter.recordSample(netStatsBytes, ifaceBytes, nowMono)
        val renewalDue = islandVisible && lastPostedMonoMs > 0L &&
            nowMono - lastPostedMonoMs >= RENEWAL_INTERVAL_MS
        updateIslandOnWorker(force = renewalDue, renewal = renewalDue)
        syncTimersOnWorker(immediatePoll = false)
    }

    private fun renewIslandOnWorker() {
        if (!hotspotActive || dismissedForSession || !isEnabled() || !islandVisible) return
        updateIslandOnWorker(force = true, renewal = true)
        syncTimersOnWorker(immediatePoll = false)
    }

    private fun queryTetheringStatsBytes(ctx: Context, nowMonoMs: Long): Long {
        if (sessionStartMonoMs <= 0L) return -1L
        val elapsedMs = (nowMonoMs - sessionStartMonoMs).coerceAtLeast(0L)
        val nowWallMs = System.currentTimeMillis()
        val startWallMs = (nowWallMs - elapsedMs).coerceAtLeast(0L)
        if (nowWallMs <= startWallMs) return 0L
        return runCatching {
            val nsm = ctx.getSystemService(NetworkStatsManager::class.java) ?: return@runCatching -1L
            var total = 0L
            var queried = false
            @Suppress("DEPRECATION")
            for (netType in intArrayOf(ConnectivityManager.TYPE_MOBILE, ConnectivityManager.TYPE_WIFI)) {
                runCatching {
                    nsm.querySummary(netType, null, startWallMs, nowWallMs)?.use { stats ->
                        queried = true
                        val bucket = NetworkStats.Bucket()
                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket)
                            if (bucket.uid == NetworkStats.Bucket.UID_TETHERING) {
                                total += (bucket.txBytes + bucket.rxBytes).coerceAtLeast(0L)
                            }
                        }
                    }
                }
            }
            if (queried) total else -1L
        }.getOrDefault(-1L)
    }

    private fun queryIfaceBytes(iface: String?): Long {
        val candidates = if (!iface.isNullOrBlank()) {
            listOf(iface)
        } else {
            listOf("wlan2", "ap0", "swlan0", "wlan1")
        }
        for (name in candidates) {
            val tx = runCatching { TrafficStats.getTxBytes(name) }.getOrDefault(TrafficStats.UNSUPPORTED.toLong())
            val rx = runCatching { TrafficStats.getRxBytes(name) }.getOrDefault(TrafficStats.UNSUPPORTED.toLong())
            if (tx >= 0L && rx >= 0L && (tx > 0L || rx > 0L || name == iface)) {
                return tx + rx
            }
        }
        return -1L
    }

    private fun updateIslandOnWorker(force: Boolean, renewal: Boolean = false) {
        val ctx = appContext ?: return
        if (dismissedForSession) return
        val nativePresent = GenericProgressHook.hasActiveNativeHotspotIsland(NOTIF_ID)
        val snapshot = HotspotSnapshot(
            active = hotspotActive,
            connectedClients = connectedClients,
            sessionBytes = meter.currentSessionBytes(),
            speedBytesPerSec = meter.currentSpeedBytesPerSec(),
            counterAdvanced = meter.hasCounterAdvanced(),
            nativeIslandPresent = nativePresent,
        )
        val showZero = ConfigManager.getBoolean(PREF_SHOW_ZERO, false)
        if (!HotspotTrafficMeter.shouldShowIsland(isEnabled(), snapshot, showZero)) {
            cancelIslandOnWorker(ctx)
            return
        }
        val leftMode = HotspotSideMode.fromStored(ConfigManager.getString(PREF_LEFT_MODE, HotspotSideMode.CLIENTS.storedValue))
        val rightMode = HotspotSideMode.fromStored(ConfigManager.getString(PREF_RIGHT_MODE, HotspotSideMode.SPEED.storedValue))
        val mc = ctx.moduleContext()
        val hotspotLabel = mc.getString(R.string.hotspot_island_short)
        val unknownLabel = "—"
        val (leftText, rightText) = HotspotTrafficMeter.resolveSideTexts(
            leftMode = leftMode,
            rightMode = rightMode,
            snapshot = snapshot,
            hotspotLabel = hotspotLabel,
            unknownLabel = unknownLabel,
            formatClients = { count -> mc.resources.getQuantityString(R.plurals.hotspot_clients_count, count, count) },
        )
        val iconColorHex = ConfigManager.getString(PREF_ICON_COLOR).trim()
        val renderKey = "$leftText|$rightText|$iconColorHex"
        if (!force && islandVisible && renderKey == lastPostedKey) return

        val tintColor = parseColorOrNull(iconColorHex) ?: 0xFF34C759.toInt()
        val icon = Icon.createWithResource(mc, R.drawable.ic_hotspot_island).apply {
            setTint(tintColor)
        }
        val request = IslandRequest(
            title = leftText,
            content = rightText,
            icon = icon,
            notifId = NOTIF_ID,
            timeoutSecs = 3600,
            firstFloat = false,
            enableFloat = false,
            showNotification = false,
            isOngoing = true,
            updatable = true,
            notificationOnlyAlertOnce = true,
            notificationSilent = true,
            cleanupAfterTimeout = false,
            takesFront = !islandVisible && !renewal,
        )
        if (IslandDispatcher.post(ctx, request)) {
            islandVisible = true
            lastPostedKey = renderKey
            lastPostedMonoMs = SystemClock.elapsedRealtime()
        }
    }

    private fun cancelIslandOnWorker(ctx: Context) {
        if (!islandVisible && lastPostedKey == null) return
        islandVisible = false
        lastPostedKey = null
        lastPostedMonoMs = 0L
        worker.removeCallbacks(renewRunnable)
        IslandDispatcher.cancel(ctx, NOTIF_ID)
    }

    private fun parseColorOrNull(raw: String): Int? {
        if (raw.isEmpty()) return null
        if (!raw.matches(Regex("^#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$"))) return null
        return runCatching { Color.parseColor(raw) }.getOrNull()
    }
}
