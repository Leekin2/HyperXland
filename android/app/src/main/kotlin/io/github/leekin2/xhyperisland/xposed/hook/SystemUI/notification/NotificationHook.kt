package io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification

import io.github.leekin2.xhyperisland.xposed.diagnostics.profiledHook

import android.R
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.view.View
import io.github.leekin2.xhyperisland.R as ModuleR
import io.github.leekin2.xhyperisland.core.data.ChannelAliases
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import io.github.leekin2.xhyperisland.utils.getAppIcon
import io.github.leekin2.xhyperisland.utils.resolveDynamicHighlightColor
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.diagnostics.StatusLog
import io.github.leekin2.xhyperisland.xposed.hook.ActiveIslandDismissHook
import io.github.leekin2.xhyperisland.xposed.hook.BaseHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.OpenCardHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HotspotIslandHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.HotspotNativeDetector
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.outline.IslandOuterGlowHook
import io.github.leekin2.xhyperisland.xposed.hook.MarqueeHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.data.NotificationCountTracker
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.MediaIslandController
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.proxy.ProxySourceHeadsUpSuppressHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.ButtonIsland
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.message.CallChronometerAnchor
import io.github.leekin2.xhyperisland.xposed.message.CallDetector
import io.github.leekin2.xhyperisland.xposed.message.CodeCopyButtonFilter
import io.github.leekin2.xhyperisland.xposed.message.CodeFinder
import io.github.leekin2.xhyperisland.xposed.message.TitleOnlyText
import io.github.leekin2.xhyperisland.xposed.message.DownloadEtaTracker
import io.github.leekin2.xhyperisland.xposed.message.DownloadProgressText
import io.github.leekin2.xhyperisland.xposed.message.IslandRemovalTracker
import io.github.leekin2.xhyperisland.xposed.message.IslandTime
import io.github.leekin2.xhyperisland.xposed.message.LockscreenPrivacyPolicy
import io.github.leekin2.xhyperisland.xposed.message.MediaKind
import io.github.leekin2.xhyperisland.xposed.message.MessageContent
import io.github.leekin2.xhyperisland.xposed.message.MessageGate
import io.github.leekin2.xhyperisland.xposed.message.MessageText
import io.github.leekin2.xhyperisland.xposed.message.NotificationReader
import io.github.leekin2.xhyperisland.xposed.message.NotificationText
import io.github.leekin2.xhyperisland.xposed.message.PersistentIslandManager
import io.github.leekin2.xhyperisland.xposed.message.PostLedger
import io.github.leekin2.xhyperisland.xposed.message.ProgressState
import io.github.leekin2.xhyperisland.xposed.message.ProgressWords
import io.github.leekin2.xhyperisland.xposed.message.ProxyTracker
import io.github.leekin2.xhyperisland.xposed.message.RankingCache
import io.github.leekin2.xhyperisland.xposed.message.RecentMessageHistory
import io.github.leekin2.xhyperisland.xposed.utils.LocalNumbers
import java.util.Locale
import io.github.leekin2.xhyperisland.xposed.reply.ChatIdentity
import io.github.leekin2.xhyperisland.xposed.reply.IslandActionMode
import io.github.leekin2.xhyperisland.xposed.reply.ReplyAction
import io.github.leekin2.xhyperisland.xposed.reply.CurrentReply
import io.github.leekin2.xhyperisland.xposed.reply.ReplyExtractor
import io.github.leekin2.xhyperisland.xposed.reply.ReplySelector
import io.github.leekin2.xhyperisland.xposed.reply.ResolvedReply
import io.github.leekin2.xhyperisland.xposed.reply.SmallWindow
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons.ImageTextWithButtonsRenderer
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons_wrap.ImageTextWithButtonsWrapRenderer
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_right_text_button.ImageTextWithRightTextButtonRenderer
import io.github.leekin2.xhyperisland.xposed.renderer.islandColor
import io.github.leekin2.xhyperisland.xposed.template.core.TemplateRegistry
import io.github.leekin2.xhyperisland.xposed.template.core.filters.KeywordFilter
import io.github.leekin2.xhyperisland.xposed.template.core.models.NotifData
import io.github.leekin2.xhyperisland.xposed.template.core.models.pickIcon
import io.github.leekin2.xhyperisland.xposed.templates.NotificationCountIslandNotification
import io.github.leekin2.xhyperisland.xposed.utils.SceneBehavior
import io.github.leekin2.xhyperisland.xposed.templates.AINotificationIslandNotification
import io.github.leekin2.xhyperisland.xposed.templates.NotificationIslandNotification
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.describeError
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 通用通知 Hook — 在 SystemUI 进程内 Hook MiuiBaseNotifUtil.generateInnerNotifBean()。
 *
 * 调用链：
 *   onNotificationPosted(sbn)
 *     → mBgHandler.post（后台线程）
 *         → generateInnerNotifBean(sbn)   ← ★ 此处最先读取 extras，快照进 InnerNotifBean
 *         → mMainExecutor.execute
 *             → extras.putParcelable("inner_notif_bean", innerNotifBean)
 *             → NotificationHandler.onNotificationPosted（最终分发）
 *
 * 必须在 generateInnerNotifBean 之前（intercept 中先处理再 proceed）写入 island extras，
 * 否则 bean 已经用原始 extras 创建完毕，后续修改不影响岛的触发判断。
 */
object GenericProgressHook : BaseHook() {

    private const val TAG = "HyperIsland[Generic]"
    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"
    private const val EFFECT_SRC = "outer_glow"
    private const val FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY = 1 shl 16
    private const val FLAG_SILENT = 1 shl 17
    private const val SYSTEM_UI_PKG = "com.android.systemui"
    private const val NOTIF_ID_RANGE_MASK = 0x70000000
    /** Own id ranges: 0x2 for keep-until-read messages, 0x3 for live/call islands, 0x4..0x7 for shared/other/counters/previews. */
    private const val KEEP_NOTIF_ID_BASE = 0x20000000
    private const val KEEP_NOTIF_ID_MASK = 0x0fffffff
    private const val LIVE_NOTIF_ID_BASE = 0x30000000
    private const val LIVE_NOTIF_ID_MASK = 0x0fffffff
    private const val SUMMARY_FALLBACK_DELAY_MS = 700L

    /** How long a message waits for the summary that decides whether it makes a sound. */
    private const val SUMMARY_WAIT_MS = 350L
    private val LIVE_CATEGORIES = setOf("navigation", "stopwatch", "workout")

    private sealed class PersistentPayload {
        data class Call(
            val sbn: StatusBarNotification,
            val sourcePkg: String,
            val sourceChannelId: String,
            val avatar: Icon?,
        ) : PersistentPayload()

        data class KeepMessage(
            val sbn: StatusBarNotification,
            val sourcePkg: String,
            val sourceChannelId: String,
            val content: MessageContent,
            val avatar: Icon?,
            val template: String,
            val focusNotif: String,
            val restoreLockscreen: String,
            val readText: NotificationText?,
            val replyChat: Long = 0L,
        ) : PersistentPayload()
    }

    override fun getTag() = TAG

    override fun onConfigChanged() {
        clearAllCaches()
        ReplyAction.onConfigChanged()
        if (!ConfigManager.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false)) {
            recentMessages.clear()
        }
        if (persistentManager.hasCallState && !ConfigManager.getBoolean(CorePrefKeys.PREF_CALL_ISLAND, false)) {
            persistentManager.onSettingDisabled(PersistentIslandManager.Kind.CALL)
        }
        if (persistentManager.hasKeepState) {
            val module = lastModuleRef
            val whitelist = if (module != null) loadWhitelist(module) else null
            persistentManager.pruneDisabled(PersistentIslandManager.Kind.KEEP_UNTIL_READ) { _, rawPayload ->
                val payload = rawPayload as? PersistentPayload.KeepMessage ?: return@pruneDisabled false
                if (whitelist != null) {
                    val allowed = whitelist[payload.sourcePkg] ?: return@pruneDisabled false
                    if (allowed.isNotEmpty() && payload.sourceChannelId !in allowed) return@pruneDisabled false
                }
                val focusNotif = resolveFocusNotif(payload.sourcePkg, payload.sourceChannelId)
                focusNotif == "off" &&
                    resolveStayPreferenceFor(payload.sourcePkg, payload.sourceChannelId).keepUntilRead
            }
        }
    }

    @Volatile private var cachedWhitelist: Map<String, Set<String>>? = null

    /**
     * LRU 缓存：accessOrder=true 时，get/put 都会将被访问的条目移到尾部，
     * 超过容量时自动淘汰头部（最久未访问）的条目，无需整清空。
     */
    private val cachedTemplates = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, String>?,
            ): Boolean = size > MAX_TEMPLATES_SIZE
        },
    )
    private val cachedChannelSettings = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, String>?,
            ): Boolean = size > MAX_CHANNEL_SETTINGS_SIZE
        },
    )

    private val messageGate = MessageGate()
    private val postLedger = PostLedger()
    private val recentMessages = RecentMessageHistory()
    /** System UI's own listener; it may clear whatever the user can clear in the panel. */
    @Volatile private var listenerRef: WeakReference<NotificationListenerService>? = null
    private val lastProgressCache = ConcurrentHashMap<String, Int>()
    private val nativeHotspotKeys = ConcurrentHashMap.newKeySet<String>()
    private val downloadEtaTracker = DownloadEtaTracker()
    private val proxyTracker = ProxyTracker(MAX_TRACKED_PROXIES)
    private val removalTracker = IslandRemovalTracker()
    private val pendingIslands = ConcurrentHashMap<String, ScheduledFuture<*>>()
    /** Islands of jobs that can no longer follow their job, waiting for the end of their normal time. */
    private val retiringIslands = ConcurrentHashMap<String, ScheduledFuture<*>>()
    // Owned exclusively by [islandExecutor]'s single thread via [persistentManager]:
    private var registeredUnlockReceiver: BroadcastReceiver? = null
    private var registeredUnlockCtx: Context? = null
    @Volatile private var appContextRef: WeakReference<Context>? = null
    @Volatile private var lastModuleRef: XposedModule? = null
    @Volatile private var lastClassLoaderRef: WeakReference<ClassLoader>? = null
    private val islandExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "xHyperIsland-DelayedIsland").apply { isDaemon = true }
    }
    private val persistentScheduler = object : PersistentIslandManager.Scheduler {
        override fun enqueue(task: Runnable) {
            islandExecutor.execute { safely(TAG) { task.run() } }
        }

        override fun schedule(
            delay: Long,
            unit: TimeUnit,
            task: Runnable,
        ): PersistentIslandManager.Cancellable {
            val future = islandExecutor.schedule({ safely(TAG) { task.run() } }, delay, unit)
            return object : PersistentIslandManager.Cancellable {
                override fun cancel() {
                    future.cancel(false)
                }
            }
        }
    }
    private val persistentCallbacks = object : PersistentIslandManager.Callbacks<PersistentPayload> {
        override fun isKindEnabled(kind: PersistentIslandManager.Kind): Boolean = when (kind) {
            PersistentIslandManager.Kind.CALL ->
                ConfigManager.getBoolean(CorePrefKeys.PREF_CALL_ISLAND, false)
            PersistentIslandManager.Kind.KEEP_UNTIL_READ -> true
        }

        override fun isScreenInteractive(): Boolean {
            val ctx = resolvePersistentContext() ?: return true
            return isScreenInteractive(ctx)
        }

        override fun isKeyguardLocked(): Boolean {
            val ctx = resolvePersistentContext() ?: return false
            val module = lastModuleRef
            return if (module != null) isKeyguardLocked(ctx, module) else runCatching {
                ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
            }.getOrDefault(false)
        }

        override fun registerUnlockReceiver(): Boolean {
            if (registeredUnlockReceiver != null) return true
            val ctx = resolvePersistentContext() ?: return false
            val appCtx = runCatching { ctx.applicationContext }.getOrNull() ?: ctx
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, intent: Intent?) = safely(TAG) {
                    val fromUserPresent = intent?.action == Intent.ACTION_USER_PRESENT
                    persistentManager.onUnlockBroadcast(fromUserPresent)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
            }
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    // System protected broadcasts require RECEIVER_EXPORTED on newer Android builds.
                    appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    appCtx.registerReceiver(receiver, filter)
                }
                registeredUnlockReceiver = receiver
                registeredUnlockCtx = appCtx
                lastModuleRef?.let { m -> log(m) { "persistent unlock receiver registered" } }
                true
            }.getOrElse { e ->
                lastModuleRef?.let { m -> logError(m, "persistent unlock receiver register failed: ${e.brief()}") }
                false
            }
        }

        override fun unregisterUnlockReceiver() {
            val receiver = registeredUnlockReceiver ?: return
            val ctx = registeredUnlockCtx
            registeredUnlockReceiver = null
            registeredUnlockCtx = null
            if (ctx != null) {
                runCatching { ctx.unregisterReceiver(receiver) }
            }
        }

        override fun onRenew(
            entry: PersistentIslandManager.ActiveEntry<PersistentPayload>,
        ): PersistentIslandManager.RenewalOutcome<PersistentPayload> = when (entry.kind) {
            PersistentIslandManager.Kind.CALL -> renewActiveCallOnThread(entry)
            PersistentIslandManager.Kind.KEEP_UNTIL_READ -> renewKeepMessageOnThread(entry)
        }

        override fun onReevaluateBlocked(entry: PersistentIslandManager.PendingEntry<PersistentPayload>) {
            reevaluateBlockedOnThread(entry)
        }

        override fun onDropIsland(key: String, kind: PersistentIslandManager.Kind, reason: String) {
            val now = System.currentTimeMillis()
            val mono = SystemClock.elapsedRealtime()
            if (kind == PersistentIslandManager.Kind.CALL) {
                CallDetector.clearProbe(key)
                messageGate.onLiveEnded(key, now = now, mono = mono)
            }
            messageGate.onIslandDropped(key)
            val ctx = resolvePersistentContext()
            if (ctx != null) {
                cancelIslandOf(key, ctx, lastModuleRef)
            }
        }

        override fun onCancelVisibleOnly(key: String, kind: PersistentIslandManager.Kind) {
            messageGate.onIslandDropped(key)
            val ctx = resolvePersistentContext()
            if (ctx != null) {
                cancelIslandOf(key, ctx, lastModuleRef)
            }
        }
    }
    private val persistentManager: PersistentIslandManager<PersistentPayload> =
        PersistentIslandManager<PersistentPayload>(
            scheduler = persistentScheduler,
            callbacks = persistentCallbacks,
        )
    private val cachedMediaEnabled = ConcurrentHashMap<String, Boolean>()
    private val hookedMediaFilterClasses = Collections.synchronizedMap(
        WeakHashMap<Class<*>, Boolean>(),
    )

    /** LRU 缓存上限（超限自动淘汰最久未访问的条目） */
    private const val MAX_TEMPLATES_SIZE = 5000
    private const val MAX_CHANNEL_SETTINGS_SIZE = 5000
    /** 非 LRU 缓存上限（超限时整体清空再写入） */
    private const val MAX_PROGRESS_CACHE_SIZE = 500
    private const val MAX_TRACKED_PROXIES = 500
    private const val MAX_MEDIA_ENABLED_CACHE_SIZE = 500

    // 状态栏小图标开关取值，必须与 compose 侧 ChannelSettings.STATUS_BAR_ICON_* 保持一致
    private const val STATUS_BAR_ICON_DEFAULT = 0
    private const val STATUS_BAR_ICON_SHOW = 1
    private const val STATUS_BAR_ICON_HIDE = 2
    private const val STATUS_BAR_ICON_SYSTEM = 3

    private fun loadChannelStringSetting(cacheKey: String, prefKey: String, default: String): String {
        cachedChannelSettings[cacheKey]?.let { return it }
        val value = ConfigManager.getString(prefKey, default).takeIf { it.isNotBlank() } ?: default
        cachedChannelSettings[cacheKey] = value
        return value
    }

    private fun loadBooleanSetting(cacheKey: String, prefKey: String, default: Boolean): Boolean {
        cachedChannelSettings[cacheKey]?.let { return it == "1" }
        val value = ConfigManager.getBoolean(prefKey, default)
        cachedChannelSettings[cacheKey] = if (value) "1" else "0"
        return value
    }

    private fun loadIntSetting(cacheKey: String, prefKey: String, default: Int): Int {
        cachedChannelSettings[cacheKey]?.let { return it.toIntOrNull() ?: default }
        val value = ConfigManager.getInt(prefKey, default)
        cachedChannelSettings[cacheKey] = value.toString()
        return value
    }

    /** 把渠道 int 配置解析为最终模式："on" 强制显示 / "off" 强制不显示 / "system" 完全不动。 */
    private fun resolveStatusBarIconMode(channelValue: Int, globalDefault: Int): String =
        when (if (channelValue == STATUS_BAR_ICON_DEFAULT) globalDefault else channelValue) {
            STATUS_BAR_ICON_SHOW -> "on"
            STATUS_BAR_ICON_HIDE -> "off"
            else -> "system"
        }

    private fun resolveTriStateBoolean(global: Boolean, channelValue: String): Boolean {
        return when (channelValue) {
            "on" -> true
            "off" -> false
            else -> global
        }
    }

    private fun resolveTriOpt(channelValue: String, globalDefault: Boolean): String =
        when (channelValue) {
            "on"  -> "on"
            "off" -> "off"
            else  -> if (globalDefault) "on" else "off"
        }

    private fun resolveGlowMode(channelValue: String, globalDefault: String): String =
        when (channelValue) {
            "on", "off", "follow_dynamic" -> channelValue
            else -> globalDefault
        }

    private fun isMediaEnabled(pkg: String): Boolean {
        cachedMediaEnabled[pkg]?.let { return it }
        if (cachedMediaEnabled.size >= MAX_MEDIA_ENABLED_CACHE_SIZE) {
            cachedMediaEnabled.clear()
        }
        return cachedMediaEnabled.computeIfAbsent(pkg) {
            ConfigManager.getBoolean("pref_media_island_enabled_$pkg", true)
        }
    }

    /** Drops cached settings only. What is on screen stays tracked, otherwise its island could never be removed. */
    private fun clearAllCaches() {
        cachedWhitelist = null
        cachedTemplates.clear()
        cachedChannelSettings.clear()
        cachedMediaEnabled.clear()
        NotificationCountTracker.retain { scope ->
            val resolved = settingsChannel(scope.pkg, scope.channelId)
            loadChannelTemplate(scope.pkg, resolved) == NotificationCountIslandNotification.TEMPLATE_ID
        }
    }

    /** Maps a renamed channel id back to its saved channel id when one unambiguous match exists. */
    private fun settingsChannel(pkg: String, channelId: String, module: XposedModule? = null): String {
        if (pkg.isEmpty() || channelId.isEmpty()) return channelId
        val allowed = loadWhitelist(module)[pkg]
        if (!allowed.isNullOrEmpty()) {
            return ChannelAliases.match(pkg, channelId, allowed) ?: channelId
        }
        val configured = ConfigManager.configuredChannelIds(pkg)
        if (configured.isNotEmpty()) {
            return ChannelAliases.match(pkg, channelId, configured) ?: channelId
        }
        return channelId
    }

    fun loadChannelTemplate(pkg: String, channelId: String): String {
        val cacheKey = "$pkg/$channelId"
        cachedTemplates[cacheKey]?.let { return it }
        val key = "pref_channel_template_${pkg}_$channelId"
        val template = ConfigManager.getString(key)
            .takeIf { it.isNotBlank() } ?: ConfigStorageSchema.defaultChannelTemplate(pkg)
        cachedTemplates[cacheKey] = template
        return template
    }

    private fun loadWhitelist(module: XposedModule? = null): Map<String, Set<String>> {
        cachedWhitelist?.let { return it }
        val csv = ConfigManager.getString("pref_generic_whitelist")
        val map = csv.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .associate { pkg ->
                val channelCsv = ConfigManager.getString("pref_channels_$pkg")
                val channels = if (channelCsv.isBlank()) emptySet()
                else channelCsv.split(",").filter { it.isNotBlank() }.toSet()
                pkg to channels
            }
        if (map.isNotEmpty()) cachedWhitelist = map
        module?.let { log(it) { "whitelist loaded (${map.size} apps): ${map.keys}" } }
        return map
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        val classLoader = param.defaultClassLoader
        lastModuleRef = module
        lastClassLoaderRef = WeakReference(classLoader)

        // 连接/重连后从系统快照重建计数，避免 SystemUI 重启后遗漏旧通知。
        runCatching {
            val listener = classLoader.loadClass("android.service.notification.NotificationListenerService")
            val connected = listener.getDeclaredMethod("onListenerConnected")
            module.profiledHook("NotificationHook", connected).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    val active = listener.getMethod("getActiveNotifications").invoke(chain.thisObject) as? Array<*>
                    NotificationCountTracker.reconcile(
                        active = active,
                        channelResolver = { activeSbn ->
                            settingsChannel(activeSbn.packageName, activeSbn.notification?.channelId.orEmpty(), module)
                        },
                        templateResolver = { activeSbn ->
                            val resolved = settingsChannel(activeSbn.packageName, activeSbn.notification?.channelId.orEmpty(), module)
                            loadChannelTemplate(activeSbn.packageName, resolved)
                        },
                    )
                }
                result
            }
        }.onFailure { logError(module, "notification count snapshot hook failed: ${it.brief()}") }

        // SystemUI 实际使用的监听器覆写了基类方法，必须 Hook 具体实现类。
        runCatching {
            val rankingMap = classLoader.loadClass("android.service.notification.NotificationListenerService\$RankingMap")
            val listenerClass = classLoader.loadClass("com.android.systemui.statusbar.notification.MiuiNotificationListener")
            val connected = listenerClass.getDeclaredMethod("onListenerConnected")
            module.profiledHook("NotificationHook", connected).intercept { chain ->
                val result = chain.proceed()
                runCatching {
                    rememberListener(chain.thisObject)
                    val active = listenerClass.getMethod("getActiveNotifications").invoke(chain.thisObject) as? Array<*>
                    handleListenerConnected(active, module, classLoader)
                }
                result
            }
            val posted = listenerClass.getDeclaredMethod("onNotificationPosted", StatusBarNotification::class.java, rankingMap)
            module.profiledHook("NotificationHook", posted).intercept { chain ->
                val sbn = chain.args.firstOrNull() as? StatusBarNotification
                val rMap = chain.args.getOrNull(1) as? NotificationListenerService.RankingMap
                rememberListener(chain.thisObject)
                handleNotificationPosted(sbn, rMap, module)
                chain.proceed()
            }
            val removed = listenerClass.getDeclaredMethod("onNotificationRemoved", StatusBarNotification::class.java, rankingMap, Int::class.javaPrimitiveType!!)
            module.profiledHook("NotificationHook", removed).intercept { chain ->
                val result = chain.proceed()
                val reason = (chain.args.getOrNull(2) as? Int) ?: -1
                handleNotificationRemoved(chain.args[0] as? StatusBarNotification, module, classLoader, reason)
                result
            }
            log(module) { "hooked MiuiNotificationListener notification lifecycle" }
        }.onFailure { logError(module, "MiuiNotificationListener lifecycle hook failed: ${it.brief()}") }

        hookMediaNotificationFilter(module, classLoader)
        hookMediaIslandVisibility(module, classLoader)
        HookUtils.hookDynamicClassLoaders(module, ClassLoader.getSystemClassLoader()) { pluginClassLoader ->
            hookMediaNotificationFilter(module, pluginClassLoader)
        }

        // Hook generateInnerNotifBean (before)
        try {
            val clazz = classLoader.loadClass("com.miui.systemui.notification.MiuiBaseNotifUtil")
            val method = clazz.getDeclaredMethod("generateInnerNotifBean", StatusBarNotification::class.java)
            module.profiledHook("NotificationHook", method).intercept { chain ->
                val sbn = chain.args[0] as? StatusBarNotification
                if (sbn != null) handleSbn(sbn, module, classLoader)
                chain.proceed()
            }
            log(module) { "hooked MiuiBaseNotifUtil.generateInnerNotifBean" }
        } catch (e: Throwable) {
            logError(module, "hook failed: ${e.brief()}")
        }
    }

    internal fun rememberListener(listener: Any?) {
        if (listener is NotificationListenerService && listenerRef?.get() !== listener) {
            listenerRef = WeakReference(listener)
            runCatching {
                val active = listener.activeNotifications
                nativeHotspotKeys.clear()
                active?.forEach { sbn ->
                    if (HotspotNativeDetector.isNativeHotspotIsland(sbn, HotspotIslandHook.NOTIF_ID)) {
                        nativeHotspotKeys.add(sbn.key)
                    }
                }
            }
        }
    }

    /** An app's notification as it was when the user decided what to do with it. */
    internal class Seen(val key: String, val postTime: Long?)

    internal fun seen(key: String) = Seen(key, postLedger.latestPost(key))

    /** Clears it as a swipe in the panel would, unless something newer has come in the meantime. */
    internal fun clear(seen: Seen): Boolean {
        if (seen.postTime == null || postLedger.latestPost(seen.key) != seen.postTime) return false
        val listener = listenerRef?.get() ?: return false
        return runCatching { listener.cancelNotification(seen.key) }.isSuccess
    }

    /** The notification as it is now, or null when it is gone. */
    internal fun activeNotification(key: String): StatusBarNotification? {
        val listener = listenerRef?.get() ?: return null
        val byKey = runCatching { listener.getActiveNotifications(arrayOf(key)) }.getOrNull()
            ?.firstOrNull { it.key == key }
        if (byKey != null) return byKey
        return runCatching { listener.activeNotifications }.getOrNull()
            ?.firstOrNull { it.key == key }
    }

    /** Asks the system, because an app can change its notification without anything new for the island. */
    internal fun currentReply(
        context: Context,
        key: String,
        chat: ChatIdentity,
        postTime: Long,
    ): CurrentReply<ResolvedReply> {
        val active = runCatching { listenerRef?.get()?.getActiveNotifications(arrayOf(key)) }.getOrNull()
            ?: return CurrentReply.Unknown
        val sbn = active.firstOrNull { it.key == key } ?: return CurrentReply.Gone
        val notif = sbn.notification ?: return CurrentReply.Gone
        val reply = ReplyExtractor.extract(notif)
        val sameChat = sbn.postTime == postTime ||
            chatOf(context, sbn).isSameChatAs(chat) ?: return CurrentReply.Unknown
        return when {
            !sameChat -> CurrentReply.OtherChat(reply)
            reply == null -> CurrentReply.NoButton
            else -> CurrentReply.Button(reply)
        }
    }

    private fun chatOf(context: Context, sbn: StatusBarNotification): ChatIdentity {
        val read = NotificationReader.read(context, sbn)
        val content = MessageText.resolve(read.text) { kind -> mediaLabel(context, kind) }
        return ChatIdentity(
            shortcutId = sbn.notification?.shortcutId,
            name = content?.let { MessageText.chatName(read.text, it) }.orEmpty(),
        )
    }

    internal fun handleListenerConnected(
        active: Array<*>?,
        module: XposedModule,
        classLoader: ClassLoader,
    ) {
        NotificationCountTracker.reconcile(
            active = active,
            channelResolver = { activeSbn ->
                settingsChannel(activeSbn.packageName, activeSbn.notification?.channelId.orEmpty(), module)
            },
            templateResolver = { activeSbn ->
                val resolved = settingsChannel(activeSbn.packageName, activeSbn.notification?.channelId.orEmpty(), module)
                loadChannelTemplate(activeSbn.packageName, resolved)
            },
        )
        cancelOrphanIslands(active, module, classLoader)
        rememberActive(active, module, classLoader)
    }

    /** What is on screen when System UI starts is no news, even if its app sends it again later. */
    private fun rememberActive(active: Array<*>?, module: XposedModule, classLoader: ClassLoader) {
        val context = HookUtils.getContext(classLoader) ?: return
        val chosen = loadWhitelist(module)
        val now = System.currentTimeMillis()
        val mono = SystemClock.elapsedRealtime()
        active.orEmpty().filterIsInstance<StatusBarNotification>()
            .filter { it.packageName in chosen }
            .forEach { sbn ->
                runCatching {
                    val notif = sbn.notification ?: return@runCatching
                    if (isMediaNotification(notif, notif.extras)) return@runCatching
                    if ((notif.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE)) != 0) {
                        return@runCatching
                    }
                    val read = NotificationReader.read(context, sbn)
                    val content = MessageText.resolve(read.text) { kind -> mediaLabel(context, kind) }
                        ?: return@runCatching
                    messageGate.remember(
                        MessageGate.Post(
                            key = sbn.key,
                            groupKey = sbn.groupKey,
                            signature = MessageText.signature(content),
                            messageTime = content.time,
                            messageCount = read.text.chat.size,
                            lines = MessageText.lineKeys(read.text.chat),
                            whenTime = notif.`when`,
                            postTime = sbn.postTime,
                            now = now,
                            mono = mono,
                            groupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
                            groupAlertBehavior = notif.groupAlertBehavior,
                        ),
                    )
                }
            }
    }

    internal fun handleNotificationPosted(
        sbn: StatusBarNotification?,
        rankingMap: NotificationListenerService.RankingMap?,
        module: XposedModule,
    ) {
        if (sbn == null) return
        postLedger.posted(sbn.key, sbn.postTime)
        val isNativeHotspot = HotspotNativeDetector.isNativeHotspotIsland(sbn, HotspotIslandHook.NOTIF_ID)
        val nativeChanged = if (isNativeHotspot) nativeHotspotKeys.add(sbn.key) else nativeHotspotKeys.remove(sbn.key)
        if (nativeChanged) HotspotIslandHook.onNativeHotspotChanged()
        if (rankingMap != null) RankingCache.put(sbn.key, rankingMap)
        val resolvedChannel = settingsChannel(sbn.packageName, sbn.notification?.channelId.orEmpty(), module)
        NotificationCountTracker.posted(sbn, loadChannelTemplate(sbn.packageName, resolvedChannel), resolvedChannel)
    }

    internal fun processNotification(
        sbn: StatusBarNotification,
        module: XposedModule,
        classLoader: ClassLoader,
    ) = handleSbn(sbn, module, classLoader)

    internal fun handleNotificationRemoved(
        sbn: StatusBarNotification?,
        module: XposedModule,
        classLoader: ClassLoader,
        reason: Int = -1,
    ) {
        sbn ?: return
        val isOwnIsland = sbn.packageName == SYSTEM_UI_PKG &&
            sbn.notification?.extras?.getString(EXTRA_OWNER) == OWNER_MARKER
        val removedPostTime = maxOf(sbn.postTime, postLedger.latestPost(sbn.key) ?: Long.MIN_VALUE)
        val isLatestPost = postLedger.removed(sbn.key, sbn.postTime)
        val context = HookUtils.getContext(classLoader)
        if (context != null) {
            appContextRef = WeakReference(context.applicationContext ?: context)
        }
        val isUserCancel = reason == NotificationListenerService.REASON_CANCEL ||
            reason == NotificationListenerService.REASON_CANCEL_ALL
        if (isOwnIsland && isUserCancel && sbn.id == HotspotIslandHook.NOTIF_ID) {
            HotspotIslandHook.onUserDismissed()
        }
        if (isLatestPost && nativeHotspotKeys.remove(sbn.key)) {
            HotspotIslandHook.onNativeHotspotChanged()
        }
        if (isOwnIsland && (persistentManager.hasCallState || persistentManager.hasKeepState)) {
            val sourceKey = sbn.notification?.extras?.getString(IslandDispatchContract.EXTRA_SOURCE_KEY)
            if (isUserCancel && sourceKey != null) {
                val activeKind = persistentManager.activeKind(sourceKey)
                if (activeKind != null) {
                    persistentManager.markUserDismissed(sourceKey, activeKind, "", SystemClock.elapsedRealtime())
                    proxyTracker.removeForSource(sourceKey)
                }
            }
        }
        if (isLatestPost && !isOwnIsland) {
            removalTracker.onRemoved(sbn.key, reason, SystemClock.elapsedRealtime())?.let { gone ->
                StatusLog.current.decision(gone.packageName, gone.kind, "GONE", gone.reason)
            }
        }
        if (isLatestPost) forgetSource(sbn.key, removedPostTime, removalReason = reason)
        MarqueeHook.onNotificationRemoved(sbn)
        if (context == null) return
        log(module) { "count-trace removed key=${sbn.key}" }
        IslandOuterGlowHook.removeMediaGlowRequest(sbn.packageName, sbn.key)
        val removal = NotificationCountTracker.remove(sbn)
        if (removal.stale) {
            log(module) { "count-trace stale removed ignored key=${sbn.key}" }
            return
        }
        val removed = removal.entry
        if (removed != null) {
            val scope = removed.scope
            val remaining = NotificationCountTracker.count(scope)
            val representative = NotificationCountTracker.representative(scope)
            if (remaining > 0 && representative != null) handleSbn(representative, module, classLoader, true)
            else if (remaining == 0) {
                NotificationCountIslandNotification.reset(scope)
                IslandDispatcher.cancel(context, NotificationCountTracker.notificationId(scope))
            }
            proxyTracker.removeForSource(sbn.key)
            return
        }
        if (isLatestPost) {
            cancelIslandOf(sbn.key, context, module)
        } else {
            log(module) { "count-trace stale proxy removal ignored key=${sbn.key}" }
        }
    }

    private fun forgetSource(key: String, removedPostTime: Long = Long.MAX_VALUE, removalReason: Int = -1) {
        val now = System.currentTimeMillis()
        val mono = SystemClock.elapsedRealtime()
        messageGate.onRemoved(key, now = now, mono = mono)
        lastProgressCache.remove(key)
        AINotificationIslandNotification.forgetSummary(key)
        downloadEtaTracker.remove(key)
        pendingIslands.remove(key)?.cancel(false)
        retiringIslands.remove(key)?.cancel(false)
        if (persistentManager.hasCallState || persistentManager.hasKeepState) {
            persistentManager.onSourceRemoved(key, postTime = removedPostTime)
        }
        if (persistentManager.hasCallState || ConfigManager.getBoolean(CorePrefKeys.PREF_CALL_ISLAND, false)) {
            CallDetector.clearProbe(key)
        }
        if (ConfigManager.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)) {
            ReplyAction.onSourceNotificationRemoved(key)
        }
        val isAppCancel = removalReason == NotificationListenerService.REASON_APP_CANCEL ||
            removalReason == NotificationListenerService.REASON_APP_CANCEL_ALL
        if (isAppCancel) {
            recentMessages.softRemove(key, nowMonoMs = mono)
            islandExecutor.schedule(
                { safely(TAG) { recentMessages.expireSoftRemoval(key, mono) } },
                RecentMessageHistory.SOFT_DELETE_WINDOW_MS + 100L,
                TimeUnit.MILLISECONDS,
            )
        } else {
            recentMessages.remove(key)
        }
    }

    internal fun clearRecentMessages(key: String) {
        recentMessages.remove(key)
    }

    private fun resolvePersistentContext(): Context? =
        appContextRef?.get() ?: lastClassLoaderRef?.get()?.let(HookUtils::getContext)

    /** True when the ROM itself is currently showing a native Hotspot Super Island (O(1), zero Binder IPC). */
    internal fun hasActiveNativeHotspotIsland(ownNotifId: Int): Boolean {
        return nativeHotspotKeys.isNotEmpty()
    }

    private fun loadAppTimeoutSetting(pkg: String): String = loadChannelStringSetting(
        "app_timeout:$pkg",
        "pref_app_timeout_$pkg",
        "default",
    )

    private fun hasExplicitFocusOn(pkg: String, channelId: String): Boolean {
        val channelFocus = loadChannelStringSetting("focus:$pkg/$channelId", "pref_channel_focus_${pkg}_$channelId", "default")
        if (channelFocus == "on" || channelFocus == "off") return channelFocus == "on"
        return loadChannelStringSetting("app_focus:$pkg", "pref_app_focus_$pkg", "default") == "on"
    }

    private fun resolveFocusNotif(pkg: String, channelId: String): String {
        val channelFocus = loadChannelStringSetting("focus:$pkg/$channelId", "pref_channel_focus_${pkg}_$channelId", "default")
        if (channelFocus == "on" || channelFocus == "off") return channelFocus
        val appFocus = loadChannelStringSetting("app_focus:$pkg", "pref_app_focus_$pkg", "default")
        if (appFocus == "on" || appFocus == "off") return appFocus
        val defaultFocusNotif = loadBooleanSetting("global:default_focus_notif", "pref_default_focus_notif", false)
        return if (defaultFocusNotif) "on" else "off"
    }

    private fun resolveStayPreferenceFor(pkg: String, channelId: String): IslandTime.StayPreference {
        val channelTimeout = loadChannelStringSetting(
            "timeout:$pkg/$channelId",
            "pref_channel_timeout_${pkg}_$channelId",
            "default",
        )
        val channelKeep = loadChannelStringSetting(
            "keep_until_read:$pkg/$channelId",
            "pref_channel_keep_until_read_${pkg}_$channelId",
            "default",
        )
        val appTimeout = loadAppTimeoutSetting(pkg)
        val appKeep = loadChannelStringSetting(
            "app_keep_until_read:$pkg",
            "pref_app_keep_until_read_$pkg",
            "default",
        )
        val defaultKeep = loadBooleanSetting(
            "global:default_keep_until_read",
            CorePrefKeys.PREF_DEFAULT_KEEP_UNTIL_READ,
            false,
        )
        return IslandTime.resolveStayPreference(
            channelTimeout = channelTimeout,
            channelKeepUntilRead = channelKeep,
            appTimeout = appTimeout,
            appKeepUntilRead = appKeep,
            defaultKeepUntilRead = defaultKeep,
        )
    }

    /** Called by IslandSwipeActionHook when the user manually dismisses a keep-until-read island. */
    internal fun onKeepUntilReadIslandDismissed(sourceKey: String, dismissedProxyId: Int? = null) {
        if (sourceKey.isBlank()) return
        val activeKind = persistentManager.activeKind(sourceKey)
        if (activeKind == PersistentIslandManager.Kind.KEEP_UNTIL_READ) {
            persistentManager.markUserDismissed(
                key = sourceKey,
                kind = PersistentIslandManager.Kind.KEEP_UNTIL_READ,
                signature = "",
                monoMs = SystemClock.elapsedRealtime(),
            )
            resolvePersistentContext()?.let { ctx ->
                cancelIslandOf(sourceKey, ctx, lastModuleRef)
            }
            return
        }
        // After a process restart persistentManager is empty, yet an orphan keep-until-read proxy
        // island may still sit on screen; cancel only that exact keep proxy without touching CALL
        // or normal message islands.
        if (activeKind == null && dismissedProxyId != null && dismissedProxyId == keepNotifId(sourceKey)) {
            resolvePersistentContext()?.let { ctx ->
                IslandDispatcher.cancel(ctx, dismissedProxyId)
            }
        }
    }

    private fun dropActiveCall(key: String, context: Context, module: XposedModule) {
        persistentManager.onNonCallNotification(key, dropIsland = false)
        CallDetector.clearProbe(key)
        messageGate.onLiveEnded(key, now = System.currentTimeMillis(), mono = SystemClock.elapsedRealtime())
        messageGate.onIslandDropped(key)
        cancelIslandOf(key, context, module)
    }

    private fun reevaluateBlockedOnThread(entry: PersistentIslandManager.PendingEntry<PersistentPayload>) {
        val ctx = resolvePersistentContext() ?: return
        val module = lastModuleRef ?: return
        val classLoader = lastClassLoaderRef?.get() ?: return
        if (postLedger.isGone(entry.key, entry.postTime)) {
            persistentManager.onSourceRemoved(entry.key, postTime = entry.postTime, dropIsland = true)
            return
        }
        val fallbackSbn = when (val p = entry.payload) {
            is PersistentPayload.Call -> p.sbn
            is PersistentPayload.KeepMessage -> p.sbn
        }
        val liveSbn = if (listenerRef?.get() != null) {
            activeNotification(entry.key)
        } else {
            fallbackSbn
        }
        if (liveSbn == null) {
            persistentManager.onSourceRemoved(entry.key, postTime = entry.postTime, dropIsland = true)
            return
        }
        val existingProxy = proxyTracker.proxyIdOf(entry.key)
        log(module) { "persistent unlock reeval kind=${entry.kind} existingProxy=$existingProxy" }
        if (existingProxy == null) {
            handleSbn(liveSbn, module, classLoader)
        }
    }

    private fun renewActiveCallOnThread(
        entry: PersistentIslandManager.ActiveEntry<PersistentPayload>,
    ): PersistentIslandManager.RenewalOutcome<PersistentPayload> {
        val payload = entry.payload as? PersistentPayload.Call
            ?: return PersistentIslandManager.RenewalOutcome.Dropped
        val ctx = resolvePersistentContext() ?: return PersistentIslandManager.RenewalOutcome.RetryTemporary
        val module = lastModuleRef ?: return PersistentIslandManager.RenewalOutcome.RetryTemporary
        if (!ConfigManager.getBoolean(CorePrefKeys.PREF_CALL_ISLAND, false)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        if (postLedger.isGone(entry.key, entry.postTime)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val activeSbn = if (listenerRef?.get() != null) {
            activeNotification(entry.key) ?: return PersistentIslandManager.RenewalOutcome.Dropped
        } else {
            payload.sbn
        }
        val pkg = activeSbn.packageName ?: return PersistentIslandManager.RenewalOutcome.Dropped
        if (pkg !in loadWhitelist(module)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val locked = isKeyguardLocked(ctx, module)
        if (locked || !isScreenInteractive(ctx)) {
            return PersistentIslandManager.RenewalOutcome.DeferUntilUnlock(dropVisibleIsland = locked)
        }
        val islandAvailable = OwnIslandGateHook.canShowIsland(ctx)
        if (!islandAvailable) {
            return PersistentIslandManager.RenewalOutcome.RetryTemporary
        }

        val now = System.currentTimeMillis()
        val mono = SystemClock.elapsedRealtime()
        val freshVerdict = CallDetector.inspect(
            context = ctx,
            sbn = activeSbn,
            nowWallClock = now,
            fallbackOngoingStatus = { callOngoingStatus(ctx) },
        ) as? CallDetector.CallVerdict.Ongoing
            ?: return PersistentIslandManager.RenewalOutcome.Dropped

        val rawShowChrono = activeSbn.notification?.extras
            ?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) == true
        val rawWhen = activeSbn.notification?.`when` ?: 0L
        val (adjustedWhen, updatedAnchor) = CallChronometerAnchor.resolve(
            previousAnchor = entry.callAnchor,
            showChronometer = rawShowChrono,
            rawWhen = rawWhen,
            plausibleWhen = freshVerdict.timerWhen,
            nowWallClock = now,
            monoMs = mono,
        )
        val refreshedVerdict = freshVerdict.copy(
            timerWhen = adjustedWhen,
            timerSystemCurrent = if (adjustedWhen != null) now else null,
        )
        val bodyText = refreshedVerdict.statusText.ifEmpty { callOngoingStatus(ctx) }
        if (KeywordFilter.shouldBlock(pkg, payload.sourceChannelId, refreshedVerdict.caller, bodyText)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val freshScene = SceneBehavior.resolve(
            context = ctx,
            surface = SceneBehavior.Surface.GENERIC_NOTIFICATION,
            sourcePackage = payload.sourcePkg,
            channelId = payload.sourceChannelId,
        )
        if (freshScene.shouldSuppress) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val freshAvatar = CallDetector.extractCallPersonIcon(activeSbn.notification)
            ?: NotificationReader.read(ctx, activeSbn).avatar
            ?: payload.avatar
        val callContent = MessageContent(
            title = refreshedVerdict.caller,
            body = bodyText,
            time = 0L,
            isChat = false,
            isGroup = false,
            sender = "",
            fromSelf = false,
        )
        val posted = dispatchToTemplate(
            sbn = activeSbn,
            module = module,
            context = ctx,
            extras = Bundle(),
            sourcePkg = payload.sourcePkg,
            sourceChannelId = payload.sourceChannelId,
            content = callContent,
            avatar = freshAvatar,
            kind = MessageGate.Kind.LIVE,
            progressPercent = -1,
            liveFinished = false,
            template = NotificationIslandNotification.TEMPLATE_ID,
            focusNotif = "off",
            sceneDecision = freshScene,
            now = now,
            mono = mono,
            isFallback = true,
            islandAvailable = islandAvailable,
            isRunningJob = true,
            ongoingCall = refreshedVerdict,
            renewal = true,
        )
        if (!posted) {
            return PersistentIslandManager.RenewalOutcome.RetryTemporary
        }
        if (dropIfGone(activeSbn, ctx, module)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        return PersistentIslandManager.RenewalOutcome.Renewed(
            payload = payload.copy(sbn = activeSbn, avatar = freshAvatar),
            postTime = activeSbn.postTime,
            signature = buildCallSignature(refreshedVerdict),
            callAnchor = updatedAnchor,
        )
    }

    private fun renewKeepMessageOnThread(
        entry: PersistentIslandManager.ActiveEntry<PersistentPayload>,
    ): PersistentIslandManager.RenewalOutcome<PersistentPayload> {
        val payload = entry.payload as? PersistentPayload.KeepMessage
            ?: return PersistentIslandManager.RenewalOutcome.Dropped
        val ctx = resolvePersistentContext() ?: return PersistentIslandManager.RenewalOutcome.RetryTemporary
        val module = lastModuleRef ?: return PersistentIslandManager.RenewalOutcome.RetryTemporary
        if (payload.focusNotif != "off") {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        if (resolveFocusNotif(payload.sourcePkg, payload.sourceChannelId) != "off") {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        if (postLedger.isGone(entry.key, entry.postTime)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val activeSbn = if (listenerRef?.get() != null) {
            activeNotification(entry.key) ?: return PersistentIslandManager.RenewalOutcome.Dropped
        } else {
            payload.sbn
        }
        val activeNotif = activeSbn.notification ?: return PersistentIslandManager.RenewalOutcome.Dropped
        val activeExtras = activeNotif.extras
        val activeOngoing = (activeNotif.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val activeProgressMax = if (activeExtras != null) readProgressMax(activeExtras) else 0
        if (activeOngoing || activeProgressMax > 0) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val pkg = activeSbn.packageName ?: return PersistentIslandManager.RenewalOutcome.Dropped
        val allowedChannels = loadWhitelist(module)[pkg] ?: return PersistentIslandManager.RenewalOutcome.Dropped
        val ch = payload.sourceChannelId
        if (allowedChannels.isNotEmpty() && ch !in allowedChannels) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        if (!resolveStayPreferenceFor(pkg, ch).keepUntilRead) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val locked = payload.restoreLockscreen == "on" && isKeyguardLocked(ctx, module)
        if (locked || !isScreenInteractive(ctx)) {
            return PersistentIslandManager.RenewalOutcome.DeferUntilUnlock(dropVisibleIsland = locked)
        }
        if (ReplyAction.isReplyOpenFor(entry.key) || OpenCardHook.isHeld(keepNotifId(entry.key))) {
            return PersistentIslandManager.RenewalOutcome.RetryTemporary
        }
        val islandAvailable = OwnIslandGateHook.canShowIsland(ctx)
        if (!islandAvailable) {
            return PersistentIslandManager.RenewalOutcome.RetryTemporary
        }
        val freshScene = SceneBehavior.resolve(
            context = ctx,
            surface = SceneBehavior.Surface.GENERIC_NOTIFICATION,
            sourcePackage = payload.sourcePkg,
            channelId = ch,
        )
        if (freshScene.shouldSuppress) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val read = NotificationReader.read(ctx, activeSbn)
        val freshContent = MessageText.resolve(read.text) { kind -> mediaLabel(ctx, kind) }
            ?: payload.content
        if (ConfigManager.getBoolean(CorePrefKeys.PREF_COPY_CODE, false) &&
            CodeFinder.find(freshContent.title, freshContent.body) != null
        ) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        if (KeywordFilter.shouldBlock(pkg, ch, freshContent.title, freshContent.body)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        val now = System.currentTimeMillis()
        val mono = SystemClock.elapsedRealtime()
        val freshAvatar = read.avatar ?: payload.avatar
        val renewalRecentLines = if (ConfigManager.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false)) {
            val activeTemplate = activeExtras?.getString(Notification.EXTRA_TEMPLATE).orEmpty()
            val renewalHasMessaging = freshContent.isChat ||
                activeTemplate.contains("MessagingStyle", ignoreCase = true)
            val renewalIsChat = freshContent.isChat ||
                ReplySelector.isChatNotification(pkg, activeNotif.category, renewalHasMessaging)
            val renewalIdentity = ChatIdentity(activeNotif.shortcutId, MessageText.chatName(read.text, freshContent))
            recentMessages.record(
                key = activeSbn.key,
                packageName = pkg,
                identity = renewalIdentity,
                input = read.text,
                content = freshContent,
                mediaLabel = { mediaKind -> mediaLabel(ctx, mediaKind) },
                isChat = renewalIsChat,
                postTime = activeSbn.postTime,
                gateRepeated = true,
                nowMonoMs = mono,
            ).cardLines
        } else {
            emptyList()
        }
        val posted = dispatchToTemplate(
            sbn = activeSbn,
            module = module,
            context = ctx,
            extras = Bundle(),
            sourcePkg = payload.sourcePkg,
            sourceChannelId = ch,
            content = freshContent,
            avatar = freshAvatar,
            kind = MessageGate.Kind.MESSAGE,
            progressPercent = -1,
            liveFinished = false,
            template = payload.template,
            focusNotif = "off",
            sceneDecision = freshScene,
            now = now,
            mono = mono,
            isFallback = true,
            islandAvailable = islandAvailable,
            replyChat = payload.replyChat,
            readText = read.text,
            restoreLockscreen = payload.restoreLockscreen,
            renewal = true,
            recentCardLines = renewalRecentLines,
        )
        if (!posted) {
            return PersistentIslandManager.RenewalOutcome.RetryTemporary
        }
        if (dropIfGone(activeSbn, ctx, module)) {
            return PersistentIslandManager.RenewalOutcome.Dropped
        }
        return PersistentIslandManager.RenewalOutcome.Renewed(
            payload = payload.copy(
                sbn = activeSbn,
                content = freshContent,
                avatar = freshAvatar,
                readText = read.text,
            ),
            postTime = activeSbn.postTime,
            signature = MessageText.signature(freshContent),
        )
    }

    /**
     * The island of a job shows a state that has passed, and the new one may not be shown. It goes at once
     * when nobody can see it, otherwise after the time a message gets; an update that is shown keeps it.
     */
    private fun retireIsland(key: String, delaySecs: Int, context: Context, module: XposedModule) {
        if (proxyTracker.proxyIdOf(key) == null || retiringIslands.containsKey(key)) return
        fun drop() {
            messageGate.onIslandDropped(key)
            cancelIslandOf(key, context, module)
        }
        if (delaySecs <= 0) {
            drop()
            return
        }
        retiringIslands[key] = islandExecutor.schedule({
            try {
                if (retiringIslands.remove(key) != null) drop()
            } catch (e: Throwable) {
                logError(module, "retiring island error: ${describeError(e)}")
            }
        }, delaySecs.toLong(), TimeUnit.SECONDS)
    }

    /** This update came too soon after the one on the island. It is shown a little later unless a newer one comes. */
    private fun retryLater(sbn: StatusBarNotification, delayMs: Long, module: XposedModule, classLoader: ClassLoader) {
        val key = sbn.key
        pendingIslands.remove(key)?.cancel(false)
        pendingIslands[key] = islandExecutor.schedule({
            try {
                pendingIslands.remove(key)
                if (postLedger.isCurrent(key, sbn.postTime)) handleSbn(sbn, module, classLoader)
            } catch (e: Throwable) {
                logError(module, "late update error: ${describeError(e)}")
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun normalIslandSecs(): Int = ConfigManager.getInt("pref_default_timeout", 5).coerceAtLeast(1)

    /** Removes the island that shows this source, unless another source has taken the island over. */
    private fun cancelIslandOf(key: String, context: Context, module: XposedModule? = null) {
        val trackedProxyId = proxyTracker.proxyIdOf(key) ?: return
        val cancelledProxyId = proxyTracker.removeForSource(key)
        if (cancelledProxyId != null) {
            IslandDispatcher.cancel(context, cancelledProxyId)
        } else {
            module?.let { log(it) { "count-trace proxy removal skipped key=$key proxyId=$trackedProxyId (superseded)" } }
        }
    }

    /**
     * Removals are reported on another thread and can overtake us. Returns true, and cleans up, when the
     * notification has already left the screen.
     */
    private fun dropIfGone(sbn: StatusBarNotification, context: Context, module: XposedModule): Boolean {
        if (!postLedger.isGone(sbn.key, sbn.postTime)) return false
        forgetSource(sbn.key, sbn.postTime)
        cancelIslandOf(sbn.key, context, module)
        return true
    }

    private fun noteSummary(sbn: StatusBarNotification) {
        val notif = sbn.notification ?: return
        messageGate.noteSummary(
            key = sbn.key,
            groupKey = sbn.groupKey,
            postTime = sbn.postTime,
            alerts = notif.groupAlertBehavior != Notification.GROUP_ALERT_CHILDREN && !isFlaggedSilent(notif),
            onlyAlertOnce = (notif.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0,
            now = System.currentTimeMillis(),
            mono = SystemClock.elapsedRealtime(),
        )
    }

    /** The download manager has no percentage for a file of unknown size, but it is the same kind of job. */
    private fun isRunningDownload(pkg: String, notif: Notification): Boolean =
        pkg == ConfigStorageSchema.DOWNLOADS_PACKAGE &&
            (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0 &&
            notif.extras?.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) == true

    private fun isFlaggedSilent(notif: Notification): Boolean =
        (notif.flags and FLAG_SILENT) != 0 ||
            (notif.flags and FLAG_LIFETIME_EXTENDED_BY_DIRECT_REPLY) != 0 ||
            (notif.group == "silent" && notif.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY)

    /** The message stays an ordinary notification; a held group summary may have to speak for it. */
    private fun noteUnshown(sbn: StatusBarNotification, isGroupSummary: Boolean) {
        val notif = sbn.notification ?: return
        if (isGroupSummary) return
        messageGate.noteUnshown(
            sbn.groupKey,
            notif.groupAlertBehavior,
            now = System.currentTimeMillis(),
            mono = SystemClock.elapsedRealtime(),
        )
    }

    /** Islands posted before a System UI restart have nobody left to remove them. */
    private fun cancelOrphanIslands(active: Array<*>?, module: XposedModule, classLoader: ClassLoader) {
        val context = HookUtils.getContext(classLoader) ?: return
        val counters = NotificationCountTracker.activeNotificationIds()
        active.orEmpty().filterIsInstance<StatusBarNotification>()
            .filter { sbn ->
                sbn.packageName == SYSTEM_UI_PKG &&
                    sbn.notification?.extras?.getString(EXTRA_OWNER) == OWNER_MARKER &&
                    isMessageIslandId(sbn.id) &&
                    sbn.id !in counters &&
                    !proxyTracker.isActiveProxyId(sbn.id)
            }
            .forEach { sbn ->
                log(module) { "removing orphan island id=${sbn.id}" }
                IslandDispatcher.cancel(context, sbn.id)
            }
    }

    private fun isMessageIslandId(id: Int): Boolean =
        id == IslandDispatchContract.NOTIF_ID ||
            (id and NOTIF_ID_RANGE_MASK) == KEEP_NOTIF_ID_BASE ||
            (id and NOTIF_ID_RANGE_MASK) == LIVE_NOTIF_ID_BASE ||
            (id and NOTIF_ID_RANGE_MASK) == NotificationCountTracker.NOTIF_ID_BASE

    private fun handleSbn(sbn: StatusBarNotification, module: XposedModule, classLoader: ClassLoader, forceRefresh: Boolean = false) {
        try {
            val pkg = sbn.packageName ?: return
            val notif = sbn.notification ?: return
            val extras = notif.extras ?: return
            val rawChannelId = notif.channelId ?: ""
            val isDispatcherChannel =
                rawChannelId == IslandDispatcher.CHANNEL_ID ||
                    rawChannelId == IslandDispatcher.SILENT_CHANNEL_ID
            val isHyperIslandProxy =
                extras.getString(EXTRA_OWNER) == OWNER_MARKER ||
                    (isDispatcherChannel && pkg == SYSTEM_UI_PKG)

            // Notification instances may be reused by apps; clear our own stale heads-up marker.
            if (!isHyperIslandProxy && extras.containsKey(IslandDispatchContract.EXTRA_SUPPRESS_SOURCE_HEADS_UP)) {
                extras.remove(IslandDispatchContract.EXTRA_SUPPRESS_SOURCE_HEADS_UP)
            }

            if (pkg == SYSTEM_UI_PKG &&
                isDispatcherChannel &&
                !isHyperIslandProxy) return

            val context = HookUtils.getContext(classLoader)
            if (context != null) {
                appContextRef = WeakReference(context.applicationContext ?: context)
            }
            lastModuleRef = module
            lastClassLoaderRef = WeakReference(classLoader)
            val isMedia = isMediaNotification(notif, extras)
            val callIslandEnabled = !isHyperIslandProxy &&
                loadBooleanSetting("global:call_island", CorePrefKeys.PREF_CALL_ISLAND, false)
            val callVerdict = if (callIslandEnabled && !isMedia && context != null && pkg in loadWhitelist(module)) {
                CallDetector.inspect(
                    context = context,
                    sbn = sbn,
                    nowWallClock = System.currentTimeMillis(),
                    fallbackOngoingStatus = { callOngoingStatus(context) },
                )
            } else {
                CallDetector.CallVerdict.NotCall
            }
            val ongoingCall = callVerdict as? CallDetector.CallVerdict.Ongoing

            // Dismiss an open reply box immediately on any incoming call, alarm, or full-screen alert.
            // Verified ongoing call updates (when call island is enabled) must not dismiss an open reply box.
            if (ReplyAction.hasActiveBox() && ongoingCall == null) {
                val urgentCategory = notif.category?.lowercase().orEmpty()
                val urgentTemplate = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
                val isUrgent = callVerdict is CallDetector.CallVerdict.IncomingOrInterruptive ||
                    notif.fullScreenIntent != null ||
                    urgentCategory == Notification.CATEGORY_CALL ||
                    urgentCategory == Notification.CATEGORY_ALARM ||
                    urgentTemplate.contains("CallStyle", ignoreCase = true)
                if (isUrgent) {
                    ReplyAction.dismissActiveBox()
                }
            }

            if (context == null) return
            val islandAvailable = OwnIslandGateHook.canShowIsland(context)
            val channelId = if (isHyperIslandProxy) rawChannelId else settingsChannel(pkg, rawChannelId, module)

            val sourcePkg = extras.getString("hyperisland_source_pkg") ?: pkg
            val sourceChannelId = extras.getString("hyperisland_source_channel") ?: channelId
            if (
                isHyperIslandProxy &&
                (extras.containsKey("miui.focus.param") ||
                    extras.containsKey("miui.focus.param.custom"))
            ) {
                return
            }

            // If this key previously showed, deferred, or dismissed an ongoing call and is now non-ongoing,
            // clear ONLY its call state so a future call on the same key opens without touching KEEP_UNTIL_READ.
            if (ongoingCall == null &&
                (persistentManager.activeKind(sbn.key) == PersistentIslandManager.Kind.CALL ||
                    persistentManager.isCallDismissed(sbn.key) ||
                    persistentManager.isCallPending(sbn.key))
            ) {
                val hadActiveCall = persistentManager.activeKind(sbn.key) == PersistentIslandManager.Kind.CALL
                persistentManager.onNonCallNotification(sbn.key, dropIsland = hadActiveCall)
            }
            if (ongoingCall != null && persistentManager.isCallDismissed(sbn.key)) {
                return
            }

            if (callVerdict is CallDetector.CallVerdict.UnverifiedTelegram) {
                StatusLog.current.decision(sourcePkg, "CALL", "LEAVE", "call_unverified")
                log(module) { "call unverified pkg=$pkg id=${sbn.id}" }
                return
            }
            if (callVerdict is CallDetector.CallVerdict.TelegramPlaceholder) {
                StatusLog.current.decision(sourcePkg, "CALL", "LEAVE", "call_placeholder")
                return
            }

            if (isMedia) {
                if (!islandAvailable) return
                handleMediaNotification(pkg, channelId, sbn.id, sbn.key, notif, extras, context, module)
                return
            }

            val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
            var channelChosen = false
            if (!isHyperIslandProxy) {
                val allowedChannels = loadWhitelist(module)[pkg] ?: return
                if (isGroupSummary) noteSummary(sbn) else messageGate.noteChild(sbn.key, sbn.groupKey)
                if (dropIfGone(sbn, context, module)) return
                if (ongoingCall == null && allowedChannels.isNotEmpty() && channelId !in allowedChannels) {
                    noteStatus(sourcePkg, "channel_not_chosen")
                    noteUnshown(sbn, isGroupSummary)
                    return
                }
                channelChosen = ongoingCall != null || (allowedChannels.isNotEmpty() && channelId in allowedChannels)
            }

            val sceneDecision = SceneBehavior.resolve(
                context = context,
                surface = SceneBehavior.Surface.GENERIC_NOTIFICATION,
                sourcePackage = sourcePkg,
                channelId = sourceChannelId,
            )
            if (sceneDecision.shouldSuppress) {
                noteStatus(sourcePkg, "scene")
                if (!isHyperIslandProxy) {
                    noteUnshown(sbn, isGroupSummary)
                    // An island that is already out would stay at its last state.
                    if (ongoingCall != null) dropActiveCall(sbn.key, context, module)
                    else retireIsland(sbn.key, 0, context, module)
                }
                return
            }

            // Apps that draw their own card send "param.custom" instead; HyperOS makes an island of both.
            if ((extras.containsKey("miui.focus.param") && !forceRefresh) ||
                extras.getString("miui.focus.param.custom")?.contains("param_island") == true
            ) {
                noteStatus(sourcePkg, "own_island")
                return
            }

            val read = NotificationReader.read(context, sbn)
            val content = if (ongoingCall != null) {
                MessageContent(
                    title = ongoingCall.caller,
                    body = ongoingCall.statusText.ifEmpty { callOngoingStatus(context) },
                    time = 0L,
                    isChat = false,
                    isGroup = false,
                    sender = "",
                    fromSelf = false,
                )
            } else {
                MessageText.resolve(read.text) { kind -> mediaLabel(context, kind) }
            }
            val resolvedAvatar = if (ongoingCall != null) {
                CallDetector.extractCallPersonIcon(notif) ?: read.avatar
            } else {
                read.avatar
            }

            val template = if (ongoingCall != null) {
                NotificationIslandNotification.TEMPLATE_ID
            } else {
                loadChannelTemplate(pkg, channelId)
            }
            val focusNotif = if (ongoingCall != null) "off" else resolveFocusNotif(pkg, channelId)
            val defaultRestoreLockscreen = loadBooleanSetting("global:default_restore_lockscreen", "pref_default_restore_lockscreen", true)
            val restoreLockscreenRaw = loadChannelStringSetting("restore_lockscreen:$pkg/$channelId", "pref_channel_restore_lockscreen_${pkg}_$channelId", "default")
            val restoreLockscreen = if (ongoingCall != null) "on" else resolveTriOpt(restoreLockscreenRaw, defaultRestoreLockscreen)

            // With the screen off an island is only useful for the text on the always-on display.
            val interactive = isScreenInteractive(context)
            val aodWanted = if (ongoingCall != null) {
                false
            } else {
                resolveTriOpt(
                    loadChannelStringSetting("aod_text:$pkg/$channelId", "pref_channel_aod_text_${pkg}_$channelId", "default"),
                    loadBooleanSetting("global:default_aod_text", "pref_default_aod_text", false),
                ) == "on"
            }
            val islandOff = ongoingCall == null && focusNotif == "off" && (interactive || !aodWanted) &&
                loadChannelStringSetting(
                    "island_enabled:$pkg/$channelId",
                    "pref_channel_island_enabled_${pkg}_$channelId",
                    "true",
                ) == "false"
            if (content == null || islandOff ||
                KeywordFilter.shouldBlock(pkg, channelId, content.title, content.body)
            ) {
                noteStatus(sourcePkg, if (content == null) "no_text" else if (islandOff) "island_off" else "filtered")
                // Decided before the gate, so that neither this message nor its group summary is held for nothing.
                noteUnshown(sbn, isGroupSummary)
                if (ongoingCall != null) dropActiveCall(sbn.key, context, module)
                if (lastProgressCache.remove(sbn.key) != null) cancelIslandOf(sbn.key, context, module)
                downloadEtaTracker.remove(sbn.key)
                return
            }

            val progressMax = readProgressMax(extras)
            val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
            val hasProgressBar = progressMax > 0 && !indeterminate
            val progressRaw = if (hasProgressBar) extras.getInt(Notification.EXTRA_PROGRESS, -1) else -1
            val hasValidProgressBar = hasProgressBar && progressRaw >= 0
            val hadProgress = lastProgressCache.containsKey(sbn.key)
            val hasActiveLive = hadProgress ||
                proxyTracker.isActiveLiveSource(sbn.key) ||
                messageGate.isActiveLive(sbn.key)
            val isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0
            val isForegroundService = (notif.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
            val liveFinished = hasActiveLive && !hasValidProgressBar && !isOngoing && !isForegroundService

            val progressPercent = when {
                hasValidProgressBar -> (progressRaw * 100L / progressMax).toInt().coerceIn(0, 100)
                liveFinished -> -1
                else -> lastProgressCache[sbn.key] ?: -1
            }

            // A summary never becomes a focus card or a counter; it is only held next to its own messages.
            val isCountTemplate = template == NotificationCountIslandNotification.TEMPLATE_ID
            val isJob = ongoingCall != null || hasValidProgressBar || isOngoing || isForegroundService || hasActiveLive
            val kind = when {
                ongoingCall != null -> MessageGate.Kind.LIVE
                (focusNotif == "on" || isCountTemplate) && !isGroupSummary -> MessageGate.Kind.RESTYLE
                isJob -> MessageGate.Kind.LIVE
                else -> MessageGate.Kind.MESSAGE
            }
            // The card of a job belongs together with its island; that of a message goes on without it.
            val isMessageCard = kind == MessageGate.Kind.RESTYLE && !isJob && !isCountTemplate
            // Asking for a card or a hidden notification on the page of a quiet channel is a choice of that channel, too.
            val cardChosen = isMessageCard && (hasExplicitFocusOn(pkg, channelId) || showNotification(pkg, channelId) == "off")

            val category = notif.category?.lowercase().orEmpty()
            // "Installing..." after "99 %": the bar only runs back and forth now, but it is still the same job.
            val liveAllowed = ongoingCall != null || hasValidProgressBar || liveFinished || category in LIVE_CATEGORIES ||
                (hasActiveLive && indeterminate) || isRunningDownload(pkg, notif)
            val notifTemplate = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
            val interruptive = if (ongoingCall != null) {
                false
            } else {
                callVerdict is CallDetector.CallVerdict.IncomingOrInterruptive ||
                    notif.fullScreenIntent != null ||
                    category == Notification.CATEGORY_CALL ||
                    category == Notification.CATEGORY_ALARM ||
                    notifTemplate.contains("CallStyle", ignoreCase = true)
            }
            val promoted = (notif.flags and Notification.FLAG_PROMOTED_ONGOING) != 0
            val flaggedSilent = isFlaggedSilent(notif)
            val remoteInputRebuilt = isSystemUiRemoteInputRebuild(extras)

            val replyEnabled = islandAvailable &&
                !isHyperIslandProxy &&
                ConfigManager.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)
            val recentEnabled = islandAvailable &&
                !isHyperIslandProxy &&
                ConfigManager.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false)
            val isLiveNotif = kind == MessageGate.Kind.LIVE ||
                hasValidProgressBar || isOngoing || isForegroundService || hadProgress
            val chatIdentity = ChatIdentity(notif.shortcutId, MessageText.chatName(read.text, content))

            val lockedForGate = restoreLockscreen == "on" && isKeyguardLocked(context, module)
            val screenOn = interactive || aodWanted
            val ranking = RankingCache.get(sbn.key)
            val dndBlocked = ranking != null && (
                !ranking.matchesInterruptionFilter ||
                    (ranking.suppressedVisualEffects and NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK) != 0
            )
            val dndRuleChosen = ConfigManager.getString("pref_scene_dnd", SceneBehavior.ACTION_DEFAULT)
                .trim()
                .lowercase()
                .let { it.isNotEmpty() && it != SceneBehavior.ACTION_DEFAULT }
            val canHold = ongoingCall == null && islandAvailable && ProxySourceHeadsUpSuppressHook.canSuppress()
            // A running job may wait for the status bar to come back, a message may not.
            val islandHidden = islandAvailable && kind != MessageGate.Kind.LIVE &&
                !(firstFloat(pkg, channelId, sceneDecision) == "on" && enableFloat(pkg, channelId, sceneDecision) == "on") &&
                SceneBehavior.isIslandHidden(context)
            val now = System.currentTimeMillis()
            val mono = SystemClock.elapsedRealtime()
            val (effectiveOngoingCall, callAnchor) = if (ongoingCall != null) {
                val rawShowChrono = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
                val (resolvedWhen, nextAnchor) = CallChronometerAnchor.resolve(
                    previousAnchor = persistentManager.callChronometerAnchor(sbn.key),
                    showChronometer = rawShowChrono,
                    rawWhen = notif.`when`,
                    plausibleWhen = ongoingCall.timerWhen,
                    nowWallClock = now,
                    monoMs = mono,
                )
                ongoingCall.copy(
                    timerWhen = resolvedWhen,
                    timerSystemCurrent = if (resolvedWhen != null) now else null,
                ) to nextAnchor
            } else {
                null to null
            }
            val hasMessagingStyle = content.isChat ||
                notifTemplate.contains("MessagingStyle", ignoreCase = true)
            val isChatNotif = content.isChat ||
                ReplySelector.isChatNotification(pkg, notif.category, hasMessagingStyle)
            val baseSignature = MessageText.signature(content)
            if (effectiveOngoingCall == null && persistentManager.hasKeepState) {
                persistentManager.onNewMessageSignature(sbn.key, baseSignature)
                if (resolveStayPreferenceFor(pkg, channelId).keepUntilRead &&
                    persistentManager.isKeepDismissed(sbn.key, baseSignature)
                ) {
                    val dismissedRecent = if (recentEnabled && !isGroupSummary && !isLiveNotif) {
                        recentMessages.record(
                            key = sbn.key,
                            packageName = pkg,
                            identity = chatIdentity,
                            input = read.text,
                            content = content,
                            mediaLabel = { mediaKind -> mediaLabel(context, mediaKind) },
                            isChat = isChatNotif,
                            postTime = sbn.postTime,
                            gateRepeated = true,
                            nowMonoMs = mono,
                        )
                    } else {
                        null
                    }
                    if (replyEnabled && !isGroupSummary && !isLiveNotif) {
                        val extractedReply = ReplyExtractor.extract(notif)
                        ReplyAction.onSourceNotificationUpdated(
                            key = sbn.key,
                            packageName = pkg,
                            chatTitle = content.title,
                            sender = content.sender,
                            lastMessage = content.body,
                            isGroup = content.isGroup,
                            reply = extractedReply,
                            contentIntent = notif.contentIntent,
                            avatar = read.avatar ?: extractLargeIcon(extras),
                            fromSelf = content.fromSelf,
                            remoteInputRebuilt = remoteInputRebuilt,
                            user = sbn.user,
                            identity = chatIdentity,
                            postTime = sbn.postTime,
                            recentLines = dismissedRecent?.boxLines.orEmpty(),
                        )
                    }
                    return
                }
            }
            val gateSignature = when {
                effectiveOngoingCall != null -> buildCallSignature(effectiveOngoingCall)
                kind == MessageGate.Kind.LIVE -> "$baseSignature\u0000p=$progressPercent\u0000f=$liveFinished"
                else -> baseSignature
            }
            val hasRemoteInput = hasAnyRemoteInput(notif)
            val hasCopyableCode = effectiveOngoingCall == null &&
                ConfigManager.getBoolean(CorePrefKeys.PREF_COPY_CODE, false) &&
                CodeFinder.find(content.title, content.body) != null
            val isJobResultNotif = effectiveOngoingCall == null && !hasCopyableCode && MessageGate.isJobResult(
                isChat = isChatNotif,
                isGroupSummary = isGroupSummary,
                kind = if (isMessageCard) MessageGate.Kind.MESSAGE else kind,
                title = content.title,
                body = content.body,
                hasRemoteInput = hasRemoteInput,
                category = notif.category,
            )

            val decision = messageGate.decide(
                MessageGate.Post(
                    key = sbn.key,
                    groupKey = sbn.groupKey,
                    packageName = pkg,
                    kind = kind,
                    signature = gateSignature,
                    contentSignature = baseSignature,
                    messageTime = content.time,
                    messageCount = read.text.chat.size,
                    lines = MessageText.lineKeys(read.text.chat),
                    whenTime = notif.`when`,
                    postTime = sbn.postTime,
                    now = now,
                    mono = mono,
                    fromSelf = content.fromSelf,
                    remoteInputRebuilt = remoteInputRebuilt,
                    promoted = promoted,
                    interruptive = interruptive,
                    locked = lockedForGate,
                    screenOn = screenOn,
                    flaggedSilent = flaggedSilent,
                    groupSummary = isGroupSummary,
                    groupAlertBehavior = notif.groupAlertBehavior,
                    onlyAlertOnce = (notif.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0,
                    importance = ranking?.importance,
                    dndBlocked = dndBlocked,
                    dndRuleChosen = dndRuleChosen,
                    channelChosen = channelChosen || cardChosen,
                    liveAllowed = liveAllowed,
                    liveFinished = liveFinished,
                    terminalResult = isJobResultNotif,
                    canHold = canHold,
                    islandAvailable = islandAvailable,
                    islandHidden = islandHidden,
                    opensForNews = isMessageCard,
                ),
            )
            if (!isHyperIslandProxy) {
                val status = when {
                    ongoingCall != null -> "CALL"
                    isGroupSummary -> "SUMMARY"
                    else -> kind.name
                }
                StatusLog.current.decision(sourcePkg, status, decision.action.name, decision.reason)
            }
            log(module) { "gate pkg=$pkg ch=$channelId kind=$kind action=${decision.action} reason=${decision.reason}" }
            if (decision.retryAfterMs > 0L) retryLater(sbn, decision.retryAfterMs, module, classLoader)

            val recentGateRepeated = decision.repeated ||
                remoteInputRebuilt ||
                decision.reason == "silent" ||
                decision.reason == "remote_input_rebuilt"
            val recentSnapshot = if (recentEnabled && !isGroupSummary && !isLiveNotif && ongoingCall == null) {
                recentMessages.record(
                    key = sbn.key,
                    packageName = pkg,
                    identity = chatIdentity,
                    input = read.text,
                    content = content,
                    mediaLabel = { mediaKind -> mediaLabel(context, mediaKind) },
                    isChat = isChatNotif,
                    postTime = sbn.postTime,
                    gateRepeated = recentGateRepeated,
                    nowMonoMs = mono,
                )
            } else {
                null
            }
            val replyChat = if (replyEnabled && !isGroupSummary && !isLiveNotif) {
                val extractedReply = ReplyExtractor.extract(notif)
                ReplyAction.onSourceNotificationUpdated(
                    key = sbn.key,
                    packageName = pkg,
                    chatTitle = content.title,
                    sender = content.sender,
                    lastMessage = content.body,
                    isGroup = content.isGroup,
                    reply = extractedReply,
                    contentIntent = notif.contentIntent,
                    avatar = read.avatar ?: extractLargeIcon(extras),
                    fromSelf = content.fromSelf,
                    remoteInputRebuilt = remoteInputRebuilt,
                    user = sbn.user,
                    identity = chatIdentity,
                    postTime = sbn.postTime,
                    recentLines = recentSnapshot?.boxLines.orEmpty(),
                )
            } else {
                0L
            }

            // While our reply box is open for this chat, live-update the box and suppress both island and heads-up.
            val replyOpen = replyEnabled && !isGroupSummary && ReplyAction.isReplyOpenFor(sbn.key)
            if (replyOpen) {
                if (islandAvailable && !content.fromSelf && !remoteInputRebuilt) {
                    extras.putBoolean(IslandDispatchContract.EXTRA_SUPPRESS_SOURCE_HEADS_UP, true)
                }
                if (decision.action == MessageGate.Action.SHOW || decision.awaitSummary) {
                    messageGate.onShown(sbn.key, sbn.groupKey, now = now, mono = mono)
                }
                pendingIslands.remove(sbn.key)?.cancel(false)
                if (!isMessageCard || decision.action != MessageGate.Action.SHOW) return
            }
            val cardOnly = decision.cardOnly || replyOpen

            // The same content again, on its own and a little later than the notification itself.
            fun showLater(delayMs: Long, stillWanted: () -> Boolean) = scheduleIsland(
                sbn = sbn,
                module = module,
                classLoader = classLoader,
                content = content,
                avatar = read.avatar,
                template = template,
                restoreLockscreen = restoreLockscreen,
                sceneDecision = sceneDecision,
                showWithScreenOff = aodWanted,
                replyChat = replyChat,
                recentCardLines = recentSnapshot?.cardLines.orEmpty(),
                delayMs = delayMs,
                stillWanted = stillWanted,
            )

            when (decision.action) {
                MessageGate.Action.LEAVE -> {
                    if (decision.awaitSummary) {
                        showLater(SUMMARY_WAIT_MS) { messageGate.isAnnounced(sbn.key, sbn.groupKey, mono) }
                    }
                    if (effectiveOngoingCall != null && (decision.reason == "locked" || decision.reason == "screen_off")) {
                        persistentManager.deferUntilUnlock(
                            key = sbn.key,
                            kind = PersistentIslandManager.Kind.CALL,
                            postTime = sbn.postTime,
                            signature = gateSignature,
                            payload = PersistentPayload.Call(
                                sbn = sbn,
                                sourcePkg = sourcePkg,
                                sourceChannelId = sourceChannelId,
                                avatar = resolvedAvatar,
                            ),
                        )
                    } else if (effectiveOngoingCall != null && (decision.reason == "promoted" || decision.reason == "island_unavailable")) {
                        dropActiveCall(sbn.key, context, module)
                    } else if (liveFinished || promoted) {
                        // Finished while locked, or HyperOS took it over: our island must not stay at its last state.
                        messageGate.onLiveEnded(sbn.key, now = now, mono = mono)
                        lastProgressCache.remove(sbn.key)
                        downloadEtaTracker.remove(sbn.key)
                        cancelIslandOf(sbn.key, context, module)
                    } else if (decision.outdated) {
                        val visible = screenOn && !lockedForGate
                        retireIsland(sbn.key, if (visible) normalIslandSecs() else 0, context, module)
                    }
                    return
                }
                MessageGate.Action.HOLD -> {
                    if (islandAvailable) {
                        extras.putBoolean(IslandDispatchContract.EXTRA_SUPPRESS_SOURCE_HEADS_UP, true)
                    }
                    if (decision.scheduleFallback) {
                        showLater(SUMMARY_FALLBACK_DELAY_MS) { messageGate.needsFallback(sbn.key, sbn.groupKey, mono) }
                    }
                    return
                }
                // An older message of this chat may still be waiting; it must not cover the new one.
                MessageGate.Action.SHOW -> if (!decision.repeated) {
                    pendingIslands.remove(sbn.key)?.cancel(false)
                    retiringIslands.remove(sbn.key)?.cancel(false)
                }
            }

            if (liveFinished) {
                lastProgressCache.remove(sbn.key)
                downloadEtaTracker.remove(sbn.key)
            } else if (hasValidProgressBar) {
                if (lastProgressCache.size >= MAX_PROGRESS_CACHE_SIZE) lastProgressCache.clear()
                lastProgressCache[sbn.key] = progressPercent
            }

            val dispatched = dispatchToTemplate(
                sbn = sbn,
                module = module,
                context = context,
                extras = extras,
                sourcePkg = sourcePkg,
                sourceChannelId = sourceChannelId,
                content = content,
                avatar = resolvedAvatar,
                kind = kind,
                progressPercent = progressPercent,
                liveFinished = liveFinished,
                template = template,
                focusNotif = focusNotif,
                // A restyled notification has no other way to be seen in full screen than its opened card.
                sceneDecision = if (islandHidden && !cardOnly) {
                    sceneDecision.copy(action = SceneBehavior.ACTION_EXPAND)
                } else {
                    sceneDecision
                },
                now = now,
                mono = mono,
                isFallback = false,
                islandAvailable = islandAvailable,
                isTerminalResult = decision.liveResult,
                cardOnly = cardOnly,
                isRunningJob = isJob && liveAllowed,
                replyChat = replyChat,
                readText = read.text,
                progressRaw = progressRaw,
                progressMax = progressMax,
                progressIndeterminate = indeterminate,
                ongoingCall = effectiveOngoingCall,
                callAnchor = callAnchor,
                restoreLockscreen = restoreLockscreen,
                recentCardLines = recentSnapshot?.cardLines.orEmpty(),
            )
            // The card is there already; its island follows if the group summary makes a sound for this message.
            if (decision.awaitSummary && !replyOpen) {
                showLater(SUMMARY_WAIT_MS) { messageGate.isAnnounced(sbn.key, sbn.groupKey, mono) }
            }
            dropIfGone(sbn, context, module)
        } catch (e: Throwable) {
            logError(module, "handleSbn error: ${e.brief()}")
        }
    }

    /** Shows this notification after [delayMs], always as a separate island, if it is [stillWanted] by then. */
    private fun scheduleIsland(
        sbn: StatusBarNotification,
        module: XposedModule,
        classLoader: ClassLoader,
        content: MessageContent,
        avatar: Icon?,
        template: String,
        restoreLockscreen: String,
        sceneDecision: SceneBehavior.Decision,
        showWithScreenOff: Boolean,
        replyChat: Long,
        recentCardLines: List<String> = emptyList(),
        delayMs: Long,
        stillWanted: () -> Boolean,
    ) {
        val key = sbn.key
        pendingIslands.remove(key)?.cancel(false)
        val future = islandExecutor.schedule({
            try {
                pendingIslands.remove(key)
                if (!stillWanted()) return@schedule
                val ctx = HookUtils.getContext(classLoader) ?: return@schedule
                val islandAvailable = OwnIslandGateHook.canShowIsland(ctx)
                if (!islandAvailable) return@schedule
                if (restoreLockscreen == "on" && isKeyguardLocked(ctx, module)) return@schedule
                if (!showWithScreenOff && !isScreenInteractive(ctx)) return@schedule
                val fallbackNow = System.currentTimeMillis()
                val fallbackMono = SystemClock.elapsedRealtime()
                val fallbackPkg = sbn.packageName.orEmpty()
                val fallbackChannel = settingsChannel(fallbackPkg, sbn.notification?.channelId.orEmpty(), module)
                dispatchToTemplate(
                    sbn = sbn,
                    module = module,
                    context = ctx,
                    extras = Bundle(),
                    sourcePkg = fallbackPkg,
                    sourceChannelId = fallbackChannel,
                    content = content,
                    avatar = avatar,
                    kind = MessageGate.Kind.MESSAGE,
                    progressPercent = -1,
                    liveFinished = false,
                    template = template.takeUnless { it == NotificationCountIslandNotification.TEMPLATE_ID }
                        ?: NotificationIslandNotification.TEMPLATE_ID,
                    focusNotif = "off",
                    sceneDecision = sceneDecision,
                    now = fallbackNow,
                    mono = fallbackMono,
                    isFallback = true,
                    islandAvailable = islandAvailable,
                    replyChat = replyChat,
                    recentCardLines = recentCardLines,
                )
                dropIfGone(sbn, ctx, module)
            } catch (e: Throwable) {
                logError(module, "delayed island error: ${describeError(e)}")
            }
        }, delayMs, TimeUnit.MILLISECONDS)
        pendingIslands[key] = future
    }

    private fun dispatchToTemplate(
        sbn: StatusBarNotification,
        module: XposedModule,
        context: Context,
        extras: Bundle,
        sourcePkg: String,
        sourceChannelId: String,
        content: MessageContent,
        avatar: Icon?,
        kind: MessageGate.Kind,
        progressPercent: Int,
        liveFinished: Boolean,
        template: String,
        focusNotif: String,
        sceneDecision: SceneBehavior.Decision,
        now: Long,
        mono: Long,
        isFallback: Boolean,
        islandAvailable: Boolean,
        isTerminalResult: Boolean = false,
        cardOnly: Boolean = false,
        isRunningJob: Boolean = false,
        replyChat: Long = 0L,
        readText: NotificationText? = null,
        progressRaw: Int = -1,
        progressMax: Int = 0,
        progressIndeterminate: Boolean = false,
        ongoingCall: CallDetector.CallVerdict.Ongoing? = null,
        callAnchor: CallChronometerAnchor? = null,
        restoreLockscreen: String = "on",
        renewal: Boolean = false,
        recentCardLines: List<String> = emptyList(),
    ): Boolean {
        val pkg = sbn.packageName ?: return false
        val notif = sbn.notification ?: return false
        if (!islandAvailable) return false
        val isCall = ongoingCall != null
        val channelId = settingsChannel(pkg, notif.channelId ?: "", module)
        val isIslandOnly = focusNotif == "off"
        val isLive = kind == MessageGate.Kind.LIVE
        val isOngoing = isCall || (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0

        val title = content.title
        val subtitle = content.body
        val replyEnabled = ConfigManager.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)
        val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isLiveNotif = isLive || isOngoing ||
            (notif.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
            progressPercent >= 0
        val isCountTemplate = template == NotificationCountIslandNotification.TEMPLATE_ID
        val mayHoldCode = when (kind) {
            MessageGate.Kind.MESSAGE -> true
            MessageGate.Kind.RESTYLE -> !isLiveNotif && !isCountTemplate
            MessageGate.Kind.LIVE -> false
        }
        val detectedCode = if (mayHoldCode &&
            !isTerminalResult &&
            ConfigManager.getBoolean(CorePrefKeys.PREF_COPY_CODE, false)
        ) {
            CodeFinder.find(title, subtitle)
        } else {
            null
        }
        val stayPref = resolveStayPreferenceFor(pkg, channelId)
        val job = when {
            isCall -> IslandTime.Job.ACTIVITY
            liveFinished || isCountTemplate -> IslandTime.Job.NONE
            isLiveNotif && notif.category?.lowercase().orEmpty() in LIVE_CATEGORIES -> IslandTime.Job.ACTIVITY
            progressPercent in 0 until 100 || isRunningDownload(pkg, notif) -> IslandTime.Job.PROGRESS
            else -> IslandTime.Job.NONE
        }
        val keepUntilReadEligible = isIslandOnly &&
            !isCall &&
            !isOngoing &&
            job == IslandTime.Job.NONE &&
            detectedCode == null &&
            !isTerminalResult &&
            !liveFinished &&
            !isCountTemplate &&
            !isGroupSummary &&
            !cardOnly &&
            (template == NotificationIslandNotification.TEMPLATE_ID ||
                template == AINotificationIslandNotification.TEMPLATE_ID)
        val keepUntilReadRequested = keepUntilReadEligible && stayPref.keepUntilRead
        val proxyNotifId = when {
            isLive -> liveNotifId(sbn.key)
            keepUntilReadRequested -> keepNotifId(sbn.key)
            else -> IslandDispatchContract.NOTIF_ID
        }
        val buttonIsland = ButtonIsland(sbn.key, proxyNotifId, restyled = !isIslandOnly, chat = replyChat)
        // A restyled notification has only its card to show the message in the panel, so that keeps the whole text.
        val displaySubtitle = if (isIslandOnly) detectedCode ?: subtitle else subtitle
        val extractedReply = if (replyEnabled && detectedCode == null && !isLiveNotif && !isTerminalResult && !isGroupSummary && !isCountTemplate) {
            ReplyExtractor.extract(notif)
        } else {
            null
        }
        val hasMessagingStyle = content.isChat ||
            extras.getString(Notification.EXTRA_TEMPLATE).orEmpty().contains("MessagingStyle", ignoreCase = true)
        val isChat = ReplySelector.isChatNotification(pkg, notif.category, hasMessagingStyle)
        val supportsSmallWindow = replyEnabled &&
            detectedCode == null &&
            !isLiveNotif &&
            !isTerminalResult &&
            !isGroupSummary &&
            !isCountTemplate &&
            extractedReply == null &&
            isChat &&
            SmallWindow.isSupported(context, pkg)
        val actionMode = ReplySelector.decideActionMode(
            replyFeatureEnabled = replyEnabled && !isCountTemplate && !isTerminalResult,
            detectedCode = detectedCode != null,
            isLive = isLiveNotif,
            isGroupSummary = isGroupSummary,
            hasReply = extractedReply != null,
            isChat = isChat,
            supportsSmallWindow = supportsSmallWindow,
        )

        val actions: List<Notification.Action> = when {
            ongoingCall != null -> CallDetector.buildActions(
                notif = notif,
                verdict = ongoingCall,
                hangUpFallbackLabel = callHangUpLabel(context),
                muteFallbackLabel = callMuteLabel(context),
            )
            isTerminalResult -> emptyList()
            detectedCode != null -> resolveCodeIslandActions(context, module, notif, detectedCode, buttonIsland)
            actionMode == IslandActionMode.REPLY -> listOfNotNull(
                ReplyAction.buildReplyAction(context, module, buttonIsland),
                validIslandActions(notif).firstOrNull(),
            )
            actionMode == IslandActionMode.SMALL_WINDOW -> listOfNotNull(
                ReplyAction.buildSmallWindowAction(context, module, buttonIsland),
                validIslandActions(notif).firstOrNull(),
            )
            isIslandOnly -> resolveIslandActions(notif)
            else -> resolveNotificationActions(context, pkg, notif)
        }

        if (!isIslandOnly) {
            extras.putString("hyperisland_source_pkg", sourcePkg)
            extras.putString("hyperisland_channel_id", sourceChannelId)
            if (template == NotificationCountIslandNotification.TEMPLATE_ID) {
                extras.remove(EXTRA_OWNER)
            } else {
                extras.putString(EXTRA_OWNER, OWNER_MARKER)
            }
        }

        NotificationCountTracker.ensureTracked(sbn, template)
        val notificationCount = if (template == NotificationCountIslandNotification.TEMPLATE_ID) {
            NotificationCountTracker.count(NotificationCountTracker.Scope(pkg, channelId)).coerceAtLeast(1)
        } else 1
        log(module) { "count-trace source pkg=$pkg channel=$channelId key=${sbn.key} template=$template count=$notificationCount" }

        val appIconRaw = context.packageManager.getAppIcon(pkg)
        val largeIcon = avatar ?: extractLargeIcon(extras)

        val iconMode = loadChannelStringSetting("icon:$pkg/$channelId", "pref_channel_icon_${pkg}_$channelId", "auto")
        val defaultMarquee = loadBooleanSetting(
            "global:default_marquee",
            "pref_default_marquee",
            FeatureDefaults.DEFAULT_MARQUEE,
        )
        val defaultAodText = loadBooleanSetting("global:default_aod_text", "pref_default_aod_text", false)
        val defaultDynamicHighlightColor = loadBooleanSetting("global:default_dynamic_highlight_color", "pref_default_dynamic_highlight_color", false)
        val defaultOuterGlow = ConfigManager.getString("pref_default_outer_glow", "off")
        val defaultIslandOuterGlow = ConfigManager.getString(
            "pref_default_island_outer_glow",
            "off",
        )
        val defaultStatusBarIcon = loadIntSetting("global:default_status_bar_icon", "pref_default_status_bar_icon", STATUS_BAR_ICON_SYSTEM)
        val defaultShowIslandIcon = loadBooleanSetting("global:default_show_island_icon", "pref_default_show_island_icon", true)

        val showNotification = showNotification(pkg, channelId)
        val statusBarIconMode = resolveStatusBarIconMode(
            loadIntSetting(
                "status_bar_icon:$pkg/$channelId",
                "pref_channel_status_bar_icon_${pkg}_$channelId",
                STATUS_BAR_ICON_DEFAULT,
            ),
            defaultStatusBarIcon,
        )
        val showIslandIcon = resolveTriOpt(
            loadChannelStringSetting("show_island_icon:$pkg/$channelId", "pref_channel_show_island_icon_${pkg}_$channelId", "default"),
            defaultShowIslandIcon,
        )
        // An island that is still on screen for an older message must not open for what is no news.
        // A completed result of a job whose island was already shown stays in the small island
        // instead of auto-expanding the card a second time; failed results and explicit ACTION_EXPAND
        // rules keep their auto-expand behavior.
        val isFailedResult = ProgressWords.detect(title) == ProgressState.FAILED ||
            ProgressWords.detect(subtitle) == ProgressState.FAILED
        val suppressAutoExpand = cardOnly ||
            renewal ||
            ((isTerminalResult || liveFinished) && !isFailedResult && sceneDecision.action != SceneBehavior.ACTION_EXPAND)
        val effectiveFirstFloat = if (suppressAutoExpand) "off" else firstFloat(pkg, channelId, sceneDecision)
        val effectiveEnableFloat = if (suppressAutoExpand) "off" else enableFloat(pkg, channelId, sceneDecision)
        val marqueeEnabled = resolveTriOpt(
            loadChannelStringSetting(
                "marquee:$pkg/$channelId",
                "pref_channel_marquee_${pkg}_$channelId",
                "default",
            ),
            defaultMarquee,
        ) == "on"
        val marqueeAutoHide = loadChannelStringSetting(
            "marquee_auto_hide:$pkg/$channelId",
            "pref_channel_marquee_auto_hide_${pkg}_$channelId",
            "default",
        ).let { value ->
            if (value == "default") {
                ConfigManager.getString("pref_default_marquee_auto_hide", "off")
            } else {
                value
            }
        }
        val stay = IslandTime.stay(
            channel = if (isCall) "default" else stayPref.effectiveTimeout,
            appTimeout = "default",
            normal = normalIslandSecs(),
            job = job,
            states = if (job == IslandTime.Job.NONE || isCall) {
                emptyList()
            } else {
                listOfNotNull(ProgressWords.detect(title), ProgressWords.detect(subtitle))
            },
            marqueeEnabled = !isCall && marqueeEnabled,
            marqueeAutoHide = marqueeAutoHide,
            isOngoing = isOngoing,
            isCounter = isCountTemplate,
            hasText = title.isNotBlank() || subtitle.isNotBlank(),
            marqueeHookReady = MarqueeHook.isReady,
            marqueeText = IslandTime.widerText(title, detectedCode ?: subtitle),
            marqueeSpeedDpPerSec = currentMarqueeSpeedDpPerSec(context),
            marqueeFontScale = context.resources.configuration.fontScale,
            keepUntilRead = keepUntilReadRequested,
            autoExpand = effectiveFirstFloat == "on",
            updateExpand = effectiveEnableFloat == "on",
        )
        val islandTimeout = stay.timeoutSecs
        val textStaySecs = stay.textStaySecs ?: 0
        val keepUntilRead = stay.keepUntilRead
        val effectiveProxyNotifId = if (isLive) proxyNotifId else if (keepUntilRead) keepNotifId(sbn.key) else IslandDispatchContract.NOTIF_ID
        val expandedTimeSecs = stay.expandedTimeSecs
        val autoExpandMarqueePass = stay.autoExpandMarqueePass
        val autoExpandPlainMessage = effectiveFirstFloat == "on" &&
            !keepUntilRead &&
            job == IslandTime.Job.NONE &&
            !isOngoing &&
            !isCountTemplate
        val autoExpandCardSecs = if (
            !keepUntilRead &&
            job == IslandTime.Job.NONE &&
            !isOngoing &&
            !isCountTemplate &&
            (effectiveFirstFloat == "on" || effectiveEnableFloat == "on")
        ) {
            (expandedTimeSecs ?: 0).coerceAtLeast(0)
        } else {
            0
        }
        if (!isIslandOnly) {
            if (textStaySecs > 0) extras.putInt(IslandTime.EXTRA_TEXT_STAY_SECS, textStaySecs)
            else extras.remove(IslandTime.EXTRA_TEXT_STAY_SECS)
            if (keepUntilRead) extras.putBoolean(IslandTime.EXTRA_KEEP_UNTIL_READ, true)
            else extras.remove(IslandTime.EXTRA_KEEP_UNTIL_READ)
            if (autoExpandPlainMessage) extras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND, true)
            else extras.remove(IslandTime.EXTRA_AUTO_EXPAND)
            if (autoExpandMarqueePass) extras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE, true)
            else extras.remove(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE)
            if (autoExpandCardSecs > 0) extras.putInt(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS, autoExpandCardSecs)
            else extras.remove(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS)
        }
        val renderer = loadChannelStringSetting(
            "renderer:$pkg/$channelId", "pref_channel_renderer_${pkg}_$channelId", "image_text_with_buttons_4",
        )
        val focusCustomizationJson = loadChannelStringSetting(
            "focus_custom:$pkg/$channelId",
            "pref_channel_focus_custom_${pkg}_$channelId",
            "",
        ).takeIf { it.isNotBlank() }
        val islandCustomizationJson = loadChannelStringSetting(
            "island_custom:$pkg/$channelId",
            "pref_channel_island_custom_${pkg}_$channelId",
            "",
        ).takeIf { it.isNotBlank() }
        val aodText = if (isCall) {
            "off"
        } else {
            loadChannelStringSetting(
                "aod_text:$pkg/$channelId",
                "pref_channel_aod_text_${pkg}_$channelId",
                "default",
            ).let { resolveTriOpt(it, defaultAodText) }
        }
        val aodCustomizationJson = loadChannelStringSetting(
            "aod_custom:$pkg/$channelId",
            "pref_channel_aod_custom_${pkg}_$channelId",
            "",
        ).takeIf { it.isNotBlank() }

        // An island of this message that is still on screen may go on until its time is up.
        val dismissIsland = cardOnly && !ActiveIslandDismissHook.isShown(sbn.key)
        val islandEnabled = if (isCall) {
            true
        } else {
            !dismissIsland && loadChannelStringSetting(
                "island_enabled:$pkg/$channelId",
                "pref_channel_island_enabled_${pkg}_$channelId",
                "true",
            ) != "false"
        }
        val highlightColor = loadChannelStringSetting(
            "highlight_color:$pkg/$channelId", "pref_channel_highlight_color_${pkg}_$channelId", "",
        ).takeIf { it.isNotBlank() }
        val dynamicHighlightColorRaw = loadChannelStringSetting(
            "dynamic_highlight_color:$pkg/$channelId",
            "pref_channel_dynamic_highlight_color_${pkg}_$channelId",
            "default",
        )
        val dynamicHighlightColorMode = when (dynamicHighlightColorRaw) {
            "on", "off", "dark", "darker" -> dynamicHighlightColorRaw
            else -> if (defaultDynamicHighlightColor) "on" else "off"
        }
        val resolvedHighlightColor = resolveHighlightColor(
            context = context,
            iconMode = iconMode,
            notifIcon = notif.smallIcon,
            largeIcon = largeIcon,
            appIconRaw = appIconRaw,
            manualHighlightColor = highlightColor,
            dynamicMode = dynamicHighlightColorMode,
        )
        val showLeftHighlight = loadChannelStringSetting(
            "show_left_highlight:$pkg/$channelId", "pref_channel_show_left_highlight_${pkg}_$channelId", "off",
        ) == "on"
        val showRightHighlight = loadChannelStringSetting(
            "show_right_highlight:$pkg/$channelId", "pref_channel_show_right_highlight_${pkg}_$channelId", "off",
        ) == "on"
        val showLeftNarrowFont = loadChannelStringSetting(
            "show_left_narrow_font:$pkg/$channelId", "pref_channel_show_left_narrow_font_${pkg}_$channelId", "off",
        ) == "on"
        val showRightNarrowFont = loadChannelStringSetting(
            "show_right_narrow_font:$pkg/$channelId", "pref_channel_show_right_narrow_font_${pkg}_$channelId", "off",
        ) == "on"
        val outerGlowRaw = loadChannelStringSetting(
            "outer_glow:$pkg/$channelId", "pref_channel_outer_glow_${pkg}_$channelId", "default",
        )
        val resolvedOuterGlowMode = resolveGlowMode(outerGlowRaw, defaultOuterGlow)
        val islandOuterGlowRaw = loadChannelStringSetting(
            "island_outer_glow:$pkg/$channelId",
            "pref_channel_island_outer_glow_${pkg}_$channelId",
            "default",
        )
        val resolvedIslandOuterGlowMode = resolveGlowMode(islandOuterGlowRaw, defaultIslandOuterGlow)
        val islandOuterGlowColor = loadChannelStringSetting(
            "island_outer_glow_color:$pkg/$channelId",
            "pref_channel_island_outer_glow_color_${pkg}_$channelId",
            ConfigManager.getString("pref_default_island_outer_glow_color", ""),
        ).takeIf { it.isNotBlank() }
        val outEffectColor = loadChannelStringSetting(
            "out_effect_color:$pkg/$channelId",
            "pref_channel_out_effect_color_${pkg}_$channelId",
            ConfigManager.getString("pref_default_out_effect_color", ""),
        ).takeIf { it.isNotBlank() }
        val glowDynamicColor = if (
            resolvedOuterGlowMode == "follow_dynamic" ||
            resolvedIslandOuterGlowMode == "follow_dynamic"
        ) {
            resolveHighlightColor(
                context = context,
                iconMode = iconMode,
                notifIcon = notif.smallIcon,
                largeIcon = largeIcon,
                appIconRaw = appIconRaw,
                manualHighlightColor = null,
                dynamicMode = "on",
            )
        } else {
            null
        }
        val resolvedOutEffectColor = when (resolvedOuterGlowMode) {
            "follow_dynamic" -> glowDynamicColor ?: resolvedHighlightColor
            else -> outEffectColor
        }
        val resolvedIslandOuterGlowColor = when (resolvedIslandOuterGlowMode) {
            "follow_dynamic" -> glowDynamicColor ?: resolvedHighlightColor
            else -> islandOuterGlowColor
        }

        if (!isIslandOnly) {
            islandColor(resolvedOutEffectColor)?.let { extras.putString("hyperisland_focus_out_effect_color", it) }
            islandColor(resolvedIslandOuterGlowColor)?.let { extras.putString("hyperisland_island_outer_glow_color", it) }
            glowDynamicColor?.let { extras.putString("hyperisland_dynamic_glow_color", it) }

            if (resolvedIslandOuterGlowMode != "off") {
                extras.putString("miui.bigIsland.effect.src", EFFECT_SRC)
            } else {
                extras.remove("miui.bigIsland.effect.src")
            }
            if (resolvedOuterGlowMode != "off") {
                extras.putString("miui.effect.src", EFFECT_SRC)
            } else {
                extras.remove("miui.effect.src")
            }
            extras.remove("hyperisland_hide_status_bar_small_icon")
        } else if (!isFallback && !isCall) {
            if (statusBarIconMode == "off" && showNotification != "off") {
                extras.putBoolean("hyperisland_hide_status_bar_small_icon", true)
            } else if (extras.containsKey("hyperisland_hide_status_bar_small_icon")) {
                extras.remove("hyperisland_hide_status_bar_small_icon")
            }
        }

        log(module) {
            "$pkg/$channelId | titleLen=${title.length} | code=${detectedCode != null} | " +
                "template=$template | kind=$kind | live=$isLive"
        }

        val dispatchTargetExtras = if (isIslandOnly) Bundle() else extras

        val cardContent = if (isCall) {
            null
        } else {
            resolveDownloadCardContent(
                context = context,
                sbn = sbn,
                notif = notif,
                pkg = pkg,
                title = title,
                subtitle = displaySubtitle,
                readText = readText,
                progressPercent = progressPercent,
                progressRaw = progressRaw,
                progressMax = progressMax,
                indeterminate = progressIndeterminate,
                isCountTemplate = isCountTemplate,
                isGroupSummary = isGroupSummary,
                isTerminalResult = isTerminalResult,
                liveFinished = liveFinished,
                mono = mono,
            )
        }

        val hasAnyOtpCode = detectedCode != null || CodeFinder.find(title, subtitle) != null
        val hideMultiLineOnLockscreen = LockscreenPrivacyPolicy.shouldHideMultiLineContent(
            context = context,
            notificationVisibility = notif.visibility,
            restoreLockscreenOn = restoreLockscreen == "on",
        )
        val useMultiLineCard = !isCall &&
            !hasAnyOtpCode &&
            !isLiveNotif &&
            !isTerminalResult &&
            !isCountTemplate &&
            !isGroupSummary &&
            !hideMultiLineOnLockscreen &&
            isMultiLineCardSupported(renderer, focusCustomizationJson) &&
            recentCardLines.size >= 2
        val effectiveCardContent = if (useMultiLineCard) {
            RecentMessageHistory.formatCardHtml(recentCardLines)
        } else {
            cardContent
        }

        val (shownTitle, shownSubtitle) = if (
            detectedCode == null && !isLiveNotif && !isTerminalResult && !isCountTemplate
        ) {
            TitleOnlyText.resolve(title, displaySubtitle) {
                runCatching {
                    val pm = context.packageManager
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrNull()
            }
        } else {
            title to displaySubtitle
        }

        val result = TemplateRegistry.dispatch(
            templateId = template,
            context = context,
            extras = dispatchTargetExtras,
            data = NotifData(
                pkg = pkg,
                channelId = channelId,
                notifId = sbn.id,
                title = shownTitle,
                subtitle = shownSubtitle,
                progress = progressPercent,
                actions = actions,
                notifIcon = notif.smallIcon,
                largeIcon = largeIcon,
                appIconRaw = appIconRaw,
                iconMode = iconMode,
                focusNotif = focusNotif,
                showNotification = showNotification,
                statusBarIconMode = statusBarIconMode,
                showIslandIcon = showIslandIcon,
                firstFloat = effectiveFirstFloat,
                enableFloatMode = effectiveEnableFloat,
                islandTimeout = islandTimeout,
                textStaySecs = textStaySecs,
                keepUntilRead = keepUntilRead,
                isRenewal = renewal,
                expandedTimeSecs = expandedTimeSecs,
                autoExpand = autoExpandPlainMessage,
                autoExpandMarqueePass = autoExpandMarqueePass,
                autoExpandCardSecs = autoExpandCardSecs,
                isOngoing = isOngoing,
                contentIntent = notif.contentIntent,
                renderer = renderer,
                highlightColor = resolvedHighlightColor,
                showLeftHighlightColor = showLeftHighlight,
                showRightHighlightColor = showRightHighlight,
                showLeftNarrowFont = showLeftNarrowFont,
                showRightNarrowFont = showRightNarrowFont,
                outerGlow = resolvedOuterGlowMode != "off",
                islandOuterGlow = resolvedIslandOuterGlowMode != "off",
                islandOuterGlowColor = resolvedIslandOuterGlowColor,
                outEffectColor = resolvedOutEffectColor,
                focusCustomizationJson = focusCustomizationJson,
                islandCustomizationJson = if (detectedCode != null) null else islandCustomizationJson,
                aodText = if (detectedCode != null) "off" else aodText,
                aodCustomizationJson = if (detectedCode != null) null else aodCustomizationJson,
                islandEnabled = islandEnabled,
                dismissIsland = dismissIsland,
                cardOnly = cardOnly,
                notificationCount = notificationCount,
                notificationKey = sbn.key,
                isLive = isLive,
                liveFinished = liveFinished,
                proxyNotifId = effectiveProxyNotifId,
                code = detectedCode,
                cardContent = effectiveCardContent,
                multiLineCard = useMultiLineCard,
                isCall = isCall,
                callTimerWhen = ongoingCall?.timerWhen,
                callTimerSystemCurrent = ongoingCall?.timerSystemCurrent,
                suppressSourceHeadsUp = !isCall,
            ),
        )

        if (!isFallback && !isCall && result.suppressHeadsUp && islandAvailable) {
            extras.putBoolean(IslandDispatchContract.EXTRA_SUPPRESS_SOURCE_HEADS_UP, true)
        }

        if (result.shown && !cardOnly) {
            // A running job has an island of its own next to the messages and never takes the place of a chat.
            if (replyEnabled && !isLiveNotif && !isGroupSummary && !isCountTemplate) {
                ReplyAction.onCardShown(
                    sourceKey = sbn.key,
                    packageName = pkg,
                    chat = replyChat,
                    // With scrolling text this is only a safety cap; MarqueeHook reports the earlier end.
                    timeoutSecs = islandTimeout,
                    nowMs = mono,
                    stillOpenInUi = OpenCardHook.isAnyHeld(),
                )
            }
            // The card brings its own island; a separate one of the same notification would be the second.
            if (!isIslandOnly) cancelIslandOf(sbn.key, context, module)
            val isLiveIsland = isLive || (!isIslandOnly && (progressPercent >= 0 || liveFinished || isRunningJob))
            if (!renewal) {
                removalTracker.recordShown(
                    key = sbn.key,
                    packageName = sourcePkg,
                    kind = if (isCall) "CALL" else if (isLiveIsland) "LIVE" else "MESSAGE",
                    monoMs = mono,
                )
                messageGate.onShown(
                    key = sbn.key,
                    groupKey = sbn.groupKey,
                    now = now,
                    packageName = pkg,
                    isLive = isLiveIsland && !isCall,
                    liveFinished = liveFinished,
                    mono = mono,
                )
            }
            if (!renewal) {
                if (ongoingCall != null) {
                    persistentManager.recordShown(
                        key = sbn.key,
                        kind = PersistentIslandManager.Kind.CALL,
                        postTime = sbn.postTime,
                        signature = buildCallSignature(ongoingCall),
                        payload = PersistentPayload.Call(
                            sbn = sbn,
                            sourcePkg = sourcePkg,
                            sourceChannelId = sourceChannelId,
                            avatar = avatar,
                        ),
                        callAnchor = callAnchor,
                    )
                } else if (keepUntilRead) {
                    persistentManager.recordShown(
                        key = sbn.key,
                        kind = PersistentIslandManager.Kind.KEEP_UNTIL_READ,
                        postTime = sbn.postTime,
                        signature = MessageText.signature(content),
                        payload = PersistentPayload.KeepMessage(
                            sbn = sbn,
                            sourcePkg = sourcePkg,
                            sourceChannelId = sourceChannelId,
                            content = content,
                            avatar = avatar,
                            template = template,
                            focusNotif = focusNotif,
                            restoreLockscreen = restoreLockscreen,
                            readText = readText,
                            replyChat = replyChat,
                        ),
                    )
                } else if (persistentManager.activeKind(sbn.key) == PersistentIslandManager.Kind.KEEP_UNTIL_READ) {
                    persistentManager.clearActive(sbn.key, PersistentIslandManager.Kind.KEEP_UNTIL_READ)
                }
            }
            result.proxyId?.let { actualProxyId ->
                val abandonedProxyId = proxyTracker.record(
                    sourceKey = sbn.key,
                    proxyId = actualProxyId,
                    isLive = isLive && !liveFinished,
                )
                if (abandonedProxyId != null) {
                    IslandDispatcher.cancel(context, abandonedProxyId)
                }
            }
        } else if (!result.shown && !renewal) {
            noteStatus(sourcePkg, "not_posted")
            if (!isFallback) noteUnshown(sbn, isGroupSummary = false)
        }
        return result.shown
    }

    internal fun isMultiLineCardSupported(
        renderer: String,
        focusCustomizationJson: String?,
    ): Boolean = focusCustomizationJson.isNullOrBlank() && renderer in MULTI_LINE_SUPPORTED_RENDERERS

    private val MULTI_LINE_SUPPORTED_RENDERERS = setOf(
        ImageTextWithButtonsRenderer.RENDERER_ID,
        ImageTextWithButtonsWrapRenderer.RENDERER_ID,
        ImageTextWithRightTextButtonRenderer.RENDERER_ID,
    )

    private fun hasAnyRemoteInput(notif: Notification): Boolean {
        if (notif.actions?.any { !it.remoteInputs.isNullOrEmpty() } == true) return true
        return ReplyExtractor.extract(notif) != null
    }

    /**
     * Reads the progress maximum from standard extras or Android 16 ProgressStyle segments.
     */
    private fun readProgressMax(extras: Bundle): Int {
        val direct = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        if (direct > 0) return direct
        val template = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
        if (!template.contains("ProgressStyle", ignoreCase = true)) return 0
        return runCatching {
            @Suppress("DEPRECATION")
            val segments = extras.getParcelableArray("android.progressSegments") ?: return@runCatching 0
            var total = 0
            for (item in segments) {
                val len = (item as? Bundle)?.getInt("length", 0) ?: 0
                if (len > 0) total += len
            }
            total
        }.getOrDefault(0)
    }

    /**
     * Builds the unified download card line (`downloaded · remaining time`) for active downloads.
     *
     * Prefers app-provided remaining time (e.g. Chrome `EXTRA_SUB_TEXT`, Play Store `EXTRA_TEXT`);
     * falls back to our monotonic smoothed estimator only when the app provides none. Never affects
     * music, navigation, stopwatch/workout, counters, or paused/waiting/finished/indeterminate jobs.
     */
    private fun resolveDownloadCardContent(
        context: Context,
        sbn: StatusBarNotification,
        notif: Notification,
        pkg: String,
        title: String,
        subtitle: String,
        readText: NotificationText?,
        progressPercent: Int,
        progressRaw: Int,
        progressMax: Int,
        indeterminate: Boolean,
        isCountTemplate: Boolean,
        isGroupSummary: Boolean,
        isTerminalResult: Boolean,
        liveFinished: Boolean,
        mono: Long,
    ): String? {
        if (isCountTemplate || isGroupSummary || isTerminalResult || liveFinished) {
            downloadEtaTracker.remove(sbn.key)
            return null
        }
        val category = notif.category?.lowercase().orEmpty()
        if (category in LIVE_CATEGORIES) return null

        val hasKnownBar = !indeterminate && progressMax > 0 && progressRaw >= 0 && progressPercent in 0 until 100
        val isDownloadCandidate = hasKnownBar || isRunningDownload(pkg, notif)
        if (!isDownloadCandidate) return null

        val states = listOfNotNull(ProgressWords.detect(title), ProgressWords.detect(subtitle))
        if (ProgressState.FAILED in states ||
            ProgressState.PAUSED in states ||
            ProgressState.WAITING in states ||
            ProgressState.COMPLETE in states
        ) {
            downloadEtaTracker.remove(sbn.key)
            return null
        }

        val meta = DownloadProgressText.extractDownloadMeta(
            title = readText?.title ?: title,
            text = readText?.text ?: subtitle,
            subText = readText?.subText,
            infoText = readText?.infoText,
            summaryText = readText?.summaryText,
            bigText = readText?.bigText,
            shortCriticalText = readText?.shortCriticalText,
        )

        // A delivery or a timer has a bar too; its own words must not give way to a percentage,
        // and we only synthesize an ETA when the notification is known to be a download/upload.
        val isKnownTransfer = DownloadProgressText.isKnownTransfer(
            hasSizeRatio = meta.sizeRatio != null,
            isDownloadPackage = pkg == ConfigStorageSchema.DOWNLOADS_PACKAGE,
            states = states,
        )
        val canShowProgressOnly = DownloadProgressText.isOnlyProgress(subtitle)
        if (!isKnownTransfer && !canShowProgressOnly) {
            downloadEtaTracker.remove(sbn.key)
            return null
        }

        val etaText = meta.appEtaText ?: if (isKnownTransfer && !indeterminate) {
            val estimatedSecs = when {
                meta.sizeRatio != null -> downloadEtaTracker.recordAndEstimate(
                    key = sbn.key,
                    nowMs = mono,
                    current = meta.sizeRatio.currentBytes,
                    total = meta.sizeRatio.totalBytes,
                    isSizeMode = true,
                )
                hasKnownBar -> downloadEtaTracker.recordAndEstimate(
                    key = sbn.key,
                    nowMs = mono,
                    current = progressRaw.toDouble(),
                    total = progressMax.toDouble(),
                    isSizeMode = false,
                )
                else -> null
            }
            estimatedSecs
                ?.let(DownloadProgressText::roundEta)
                ?.let { formatRoundedEta(context, it) }
        } else {
            downloadEtaTracker.remove(sbn.key)
            null
        }

        val progressPart = meta.progressText ?: if (hasKnownBar && !DownloadProgressText.hasProgressMetric(title)) {
            LocalNumbers.percent(progressPercent.toDouble())
        } else {
            null
        }

        val isRtl = TextUtils.getLayoutDirectionFromLocale(Locale.getDefault()) == View.LAYOUT_DIRECTION_RTL
        val ownText = subtitle.takeUnless { it.trim() == title.trim() }
        return DownloadProgressText.cardLine(ownText, progressPart, etaText, isRtl = isRtl)
    }

    private fun formatRoundedEta(context: Context, eta: DownloadProgressText.RoundedEta): String? {
        val pluralRes = when (eta.unit) {
            DownloadProgressText.EtaUnit.SECONDS -> ModuleR.plurals.download_eta_seconds
            DownloadProgressText.EtaUnit.MINUTES -> ModuleR.plurals.download_eta_minutes
            DownloadProgressText.EtaUnit.HOURS -> ModuleR.plurals.download_eta_hours
        }
        return runCatching {
            context.moduleContext().resources.getQuantityString(pluralRes, eta.value, eta.value)
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /** "off" when a card is not meant to stay in the panel. */
    private fun showNotification(pkg: String, channelId: String): String = loadChannelStringSetting(
        "show_notification:$pkg/$channelId",
        "pref_channel_show_notification_${pkg}_$channelId",
        "on",
    )

    /** Whether the island opens its card by itself when it appears. */
    private fun firstFloat(pkg: String, channelId: String, scene: SceneBehavior.Decision): String = scene.applyToTriOpt(
        resolveTriOpt(
            loadChannelStringSetting("first_float:$pkg/$channelId", "pref_channel_first_float_${pkg}_$channelId", "default"),
            loadBooleanSetting("global:default_first_float", "pref_default_first_float", false),
        ),
    )

    /** Whether it opens its card again for every update. */
    private fun enableFloat(pkg: String, channelId: String, scene: SceneBehavior.Decision): String = scene.applyToTriOpt(
        resolveTriOpt(
            loadChannelStringSetting("efloat:$pkg/$channelId", "pref_channel_enable_float_${pkg}_$channelId", "default"),
            loadBooleanSetting("global:default_enable_float", "pref_default_enable_float", false),
        ),
    )

    /** A notification that never reached the gate, or was refused after it. */
    private fun noteStatus(sourcePkg: String, reason: String) =
        StatusLog.current.decision(sourcePkg, "-", "LEAVE", reason)

    private fun liveNotifId(key: String): Int =
        LIVE_NOTIF_ID_BASE or (key.hashCode() and LIVE_NOTIF_ID_MASK)

    private fun keepNotifId(key: String): Int =
        KEEP_NOTIF_ID_BASE or (key.hashCode() and KEEP_NOTIF_ID_MASK)

    private fun buildCallSignature(call: CallDetector.CallVerdict.Ongoing): String =
        "call\u0000${call.caller}\u0000${call.statusText}\u0000t=${call.timerWhen}\u0000" +
            "h=${call.hangUpFromExtra}:${call.hangUpActionIndex}\u0000m=${call.muteActionIndex}"

    private fun callOngoingStatus(context: Context): String =
        runCatching { context.moduleContext().getString(ModuleR.string.call_island_ongoing_status) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "On a call"

    private fun callHangUpLabel(context: Context): String =
        runCatching { context.moduleContext().getString(ModuleR.string.call_island_action_hang_up) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "End call"

    private fun callMuteLabel(context: Context): String =
        runCatching { context.moduleContext().getString(ModuleR.string.call_island_action_mute) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "Mute"

    private fun mediaLabel(context: Context, kind: MediaKind): String {
        val resId = when (kind) {
            MediaKind.PHOTO -> ModuleR.string.island_media_photo
            MediaKind.VIDEO -> ModuleR.string.island_media_video
            MediaKind.VOICE -> ModuleR.string.island_media_voice
            MediaKind.FILE -> ModuleR.string.island_media_file
        }
        return runCatching { context.moduleContext().getString(resId) }.getOrDefault("")
    }

    private fun isScreenInteractive(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    }.getOrDefault(true)

    private fun resolveIslandActions(notif: Notification): List<Notification.Action> {
        return validIslandActions(notif).take(2)
    }

    private fun validIslandActions(notif: Notification): List<Notification.Action> {
        return notif.actions
            ?.asSequence()
            ?.filter { action ->
                action != null &&
                    action.actionIntent != null &&
                    !action.title.isNullOrBlank() &&
                    !action.hasRemoteInput()
            }
            ?.toList()
            ?: emptyList()
    }

    private fun resolveCodeIslandActions(
        context: Context,
        module: XposedModule,
        notif: Notification,
        code: String,
        island: ButtonIsland,
    ): List<Notification.Action> {
        val valid = validIslandActions(notif)
        val copyAction = CodeCopyAction.buildCopyAction(context, module, code, island)
        val secondary = CodeCopyButtonFilter.selectSecondaryAction(valid, code) { it.title }
        return listOfNotNull(copyAction, secondary)
    }

    private fun currentMarqueeSpeedDpPerSec(context: Context): Float {
        val density = context.resources.displayMetrics.density
        val defaultPx = FeatureDefaults.defaultMarqueeSpeedPx(density)
        val speedPx = ConfigManager.getInt("pref_marquee_speed", defaultPx).coerceIn(20, 500)
        return IslandTime.speedDpPerSec(speedPx, density)
    }

    private fun resolveHighlightColor(
        context: Context,
        iconMode: String,
        notifIcon: Icon?,
        largeIcon: Icon?,
        appIconRaw: Icon?,
        manualHighlightColor: String?,
        dynamicMode: String,
    ): String? {
        val mode = dynamicMode.trim().lowercase()
        if (mode != "on" && mode != "dark" && mode != "darker") {
            return manualHighlightColor
        }
        val fallback = Icon.createWithResource(context, R.drawable.ic_dialog_info)
        val iconForColor = pickIcon(iconMode, notifIcon, largeIcon, appIconRaw) ?: fallback

        return iconForColor.resolveDynamicHighlightColor(context, mode) ?: manualHighlightColor
    }

    private fun isKeyguardLocked(context: Context, module: XposedModule): Boolean {
        val keyguardManager = context.getSystemService(KeyguardManager::class.java) ?: return false
        val locked = keyguardManager.isKeyguardLocked
        log(module) { "isKeyguardLocked = $locked" }
        return locked
    }

    private fun isMediaNotification(notif: Notification, extras: Bundle): Boolean {
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return true
        val template = extras.getString(Notification.EXTRA_TEMPLATE) ?: return false
        return template.contains("MediaStyle", ignoreCase = true)
    }

    private fun resolveNotificationActions(
        context: Context,
        pkg: String,
        notif: Notification,
    ): List<Notification.Action> {
        val fallbackIntent = notif.contentIntent ?: createLaunchAppIntent(context, pkg)
        return notif.actions?.take(2)?.map { action ->
            if (action.hasRemoteInput() && fallbackIntent != null) {
                Notification.Action.Builder(action.getIcon(), action.title, fallbackIntent).build()
            } else {
                action
            }
        } ?: emptyList()
    }

    private fun createLaunchAppIntent(context: Context, pkg: String): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } ?: return null
        return PendingIntent.getActivity(
            context,
            pkg.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun Notification.Action.hasRemoteInput(): Boolean {
        return remoteInputs?.isNotEmpty() == true
    }

    private fun isSystemUiRemoteInputRebuild(extras: Bundle): Boolean {
        return extras.getBoolean("android.remoteInputSpinner", false) ||
            extras.getBoolean("android.hideSmartReplies", false)
    }

    private fun handleMediaNotification(
        pkg: String,
        channelId: String,
        notifId: Int,
        sbnKey: String?,
        notif: Notification,
        extras: Bundle,
        context: Context,
        module: XposedModule,
    ) {
//        val hasMediaSession = extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
//        val template = extras.getString(Notification.EXTRA_TEMPLATE).orEmpty()
//        val mediaFocus = extras.getString("miui.focus.param.media")
//        log(
//            module, "media notification detected: pkg=$pkg channel=$channelId id=$notifId hasSession=$hasMediaSession template=$template mediaFocus=${!mediaFocus.isNullOrBlank()}",
//        )

        if (!isMediaEnabled(pkg)) {
            return
        }

        if (ConfigManager.getBoolean("pref_media_island_normal_notification_$pkg", false)) {
            extras.remove(Notification.EXTRA_MEDIA_SESSION)
            extras.remove(Notification.EXTRA_TEMPLATE)
            extras.remove("miui.focus.param.media")
            extras.remove("miui.bigIsland.effect.src")
            extras.remove("miui.effect.src")
            extras.putBoolean("hyperisland_processed", true)
            //log(module, "media notification downgraded to normal: pkg=$pkg channel=$channelId id=$notifId")
            return
        }

        val defaultIslandOuterGlow = ConfigManager.getString(
            "pref_default_island_outer_glow",
            "off",
        )
        val islandOuterGlowRaw = ConfigManager.getString(
            "pref_media_island_outer_glow_$pkg",
            "default",
        )
        val resolvedIslandOuterGlowMode = resolveGlowMode(
            islandOuterGlowRaw,
            defaultIslandOuterGlow,
        )
        val defaultOuterGlow = ConfigManager.getString("pref_default_outer_glow", "off")
        val outerGlowRaw = ConfigManager.getString(
            "pref_media_outer_glow_$pkg",
            "default",
        )
        val resolvedOuterGlowMode = resolveGlowMode(outerGlowRaw, defaultOuterGlow)
        if (resolvedIslandOuterGlowMode != "off") {
            extras.putString("miui.bigIsland.effect.src", EFFECT_SRC)
        } else {
            extras.remove("miui.bigIsland.effect.src")
        }
        if (resolvedOuterGlowMode != "off") {
            extras.putString("miui.effect.src", EFFECT_SRC)
        } else {
            extras.remove("miui.effect.src")
        }
        extras.putString("hyperisland_channel_id", "media")
        val manualIslandOuterGlowColor = ConfigManager.getString(
            "pref_media_island_outer_glow_color_$pkg",
            ConfigManager.getString("pref_default_island_outer_glow_color", ""),
        ).takeIf { it.isNotBlank() }
        val manualOutEffectColor = ConfigManager.getString(
            "pref_media_out_effect_color_$pkg",
            ConfigManager.getString("pref_default_out_effect_color", ""),
        ).takeIf { it.isNotBlank() }
        val dynamicColor = if (
            resolvedIslandOuterGlowMode == "follow_dynamic" ||
            resolvedOuterGlowMode == "follow_dynamic"
        ) {
            resolveHighlightColor(
                context = context,
                iconMode = "auto",
                notifIcon = notif.smallIcon,
                largeIcon = extractLargeIcon(extras),
                appIconRaw = context.packageManager.getAppIcon(pkg),
                manualHighlightColor = null,
                dynamicMode = "on",
            )
        } else {
            null
        }
        val resolvedIslandOuterGlowColor = when (resolvedIslandOuterGlowMode) {
            "follow_dynamic" -> dynamicColor ?: manualIslandOuterGlowColor
            else -> manualIslandOuterGlowColor
        }
        val resolvedOutEffectColor = when (resolvedOuterGlowMode) {
            "follow_dynamic" -> dynamicColor ?: manualOutEffectColor
            else -> manualOutEffectColor
        }
        islandColor(resolvedIslandOuterGlowColor)?.let { extras.putString("hyperisland_island_outer_glow_color", it) }
        islandColor(resolvedOutEffectColor)?.let { extras.putString("hyperisland_focus_out_effect_color", it) }
        dynamicColor?.let { extras.putString("hyperisland_dynamic_glow_color", it) }
        IslandOuterGlowHook.recordMediaGlowRequest(
            pkg = pkg,
            notificationKey = sbnKey,
            islandEnabled = resolvedIslandOuterGlowMode != "off",
            focusEnabled = resolvedOuterGlowMode != "off",
            islandColor = resolvedIslandOuterGlowColor,
            focusColor = resolvedOutEffectColor,
            module = module,
        )
        log(module) { "media glow request: pkg=$pkg id=$notifId island=$islandOuterGlowRaw/$resolvedIslandOuterGlowMode focus=$outerGlowRaw/$resolvedOuterGlowMode big=${extras.getString("miui.bigIsland.effect.src")} effect=${extras.getString("miui.effect.src")} islandColor=$resolvedIslandOuterGlowColor focusColor=$resolvedOutEffectColor dynamicColor=$dynamicColor" }
    }

    private fun hookMediaIslandVisibility(module: XposedModule, classLoader: ClassLoader) {
        try {
            val controllerClass = MediaIslandController.find(classLoader)
            val methods = controllerClass.declaredMethods.filter {
                it.name == "addDynamicIslandView" && it.parameterCount == 3 &&
                    it.parameterTypes.last().simpleName == "MediaData" &&
                    it.returnType == Void.TYPE
            }
            check(methods.isNotEmpty()) { "media island add method not found" }
            val currentKeyField = controllerClass.getDeclaredField("currentKey").apply { isAccessible = true }
            // OS versions may append a Kotlin suffix to this method (for example $1).
            val removeMethod = controllerClass.declaredMethods.first {
                it.name.startsWith("removeDynamicIslandView") &&
                    it.parameterTypes.contentEquals(arrayOf(String::class.java, Boolean::class.javaPrimitiveType!!))
            }.apply { isAccessible = true }
            methods.forEach { method ->
                val mediaClass = method.parameterTypes.last()
                val packageField = mediaClass.getDeclaredField("packageName").apply { isAccessible = true }
                val keyField = mediaClass.getDeclaredField("notificationKey").apply { isAccessible = true }
                module.profiledHook("NotificationHook", method).intercept { chain ->
                    val media = chain.args.lastOrNull() ?: return@intercept chain.proceed()
                    val pkg = packageField.get(media) as? String ?: return@intercept chain.proceed()
                    val hide = isMediaEnabled(pkg) &&
                        !ConfigManager.getBoolean("pref_media_island_normal_notification_$pkg", false) &&
                        !ConfigManager.getBoolean("pref_media_island_show_island_$pkg", true)
                    if (!hide) return@intercept chain.proceed()

                    // Only remove this exact media notification's island, never the shared
                    // window or another application's currently displayed music island.
                    val key = keyField.get(media) as? String
                    if (key != null && currentKeyField.get(chain.thisObject) == key) {
                        removeMethod.invoke(chain.thisObject, key, true)
                    }
                    null
                }
            }
            log(module) { "hooked per-app media island visibility" }
        } catch (e: Throwable) {
            logError(module, "media island visibility hook failed: ${e.brief()}")
        }
    }

    private fun hookMediaNotificationFilter(module: XposedModule, classLoader: ClassLoader) {
        var hookedClass: Class<*>? = null
        try {
            val pluginClass = classLoader.loadClass(
                "miui.systemui.notification.FocusNotificationPluginImpl",
            )
            hookedClass = pluginClass
            synchronized(hookedMediaFilterClasses) {
                if (hookedMediaFilterClasses.put(pluginClass, true) != null) return
            }
            val method = pluginClass.declaredMethods.firstOrNull { method ->
                method.name == "onNotificationPosted" &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 2 &&
                    method.parameterTypes[0] == StatusBarNotification::class.java &&
                    method.parameterTypes[1].name ==
                    "android.service.notification.NotificationListenerService\$RankingMap"
            }
            if (method == null) {
                hookedMediaFilterClasses.remove(pluginClass)
                logError(module, "FocusNotificationPluginImpl.onNotificationPosted hook failed: method not found")
                return
            }
            module.profiledHook("NotificationHook", method).intercept { chain ->
                val sbn = chain.args.firstOrNull() as? StatusBarNotification
                val shouldFilter = runCatching {
                    val notification = sbn?.notification ?: return@runCatching false
                    isMediaNotification(notification, notification.extras) &&
                        !isMediaEnabled(sbn.packageName)
                }.getOrElse { error ->
                    logError(
                        module,
                        "media notification filter check failed: ${error.brief()}",
                    )
                    false
                }
                if (shouldFilter && sbn != null) {
                    log(module) { "media notification filtered: pkg=${sbn.packageName} id=${sbn.id} key=${sbn.key}" }
                    return@intercept true
                }
                chain.proceed()
            }
            log(module) { "hooked FocusNotificationPluginImpl.onNotificationPosted" }
        } catch (_: ClassNotFoundException) {
        } catch (e: Throwable) {
            hookedClass?.let { hookedMediaFilterClasses.remove(it) }
            logError(module, "FocusNotificationPluginImpl hook failed: ${e.brief()}")
        }
    }

    private fun extractLargeIcon(extras: Bundle): Icon? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                @Suppress("DEPRECATION")
                val icon = extras.getParcelable<Icon>(
                    Notification.EXTRA_LARGE_ICON
                )
                if (icon != null) return icon
            }
            @Suppress("DEPRECATION")
            val bitmap = extras.getParcelable<Bitmap>(
                Notification.EXTRA_LARGE_ICON
            )
            if (bitmap != null) Icon.createWithBitmap(bitmap) else null
        } catch (_: Exception) { null }
    }

    private fun findMethod(clazz: Class<*>, name: String, vararg paramTypes: Class<*>): Method {
        var c: Class<*>? = clazz
        while (c != null) {
            try { return c.getDeclaredMethod(name, *paramTypes) } catch (_: NoSuchMethodException) {}
            c = c.superclass
        }
        throw NoSuchMethodException("$name not found in ${clazz.name} hierarchy")
    }
}
