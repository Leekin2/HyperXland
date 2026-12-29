package io.github.leekin2.xhyperisland.xposed.hook

import android.app.Notification
import android.app.job.JobParameters
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.InProcessController
import io.github.leekin2.xhyperisland.xposed.message.ProgressState
import io.github.leekin2.xhyperisland.xposed.message.ProgressWords
import io.github.leekin2.xhyperisland.xposed.utils.HookUtils
import io.github.leekin2.xhyperisland.xposed.utils.WeakMemberCache
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safeHook
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.lang.reflect.Field
import java.util.LinkedHashMap
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern

internal const val DOWNLOADS_PACKAGE = "com.android.providers.downloads"

internal fun isDownloadsSelected(whitelistCsv: String?): Boolean =
    whitelistCsv
        ?.split(',')
        ?.any { it.trim() == DOWNLOADS_PACKAGE } == true

/**
 * Intercepts DownloadProvider notifications on both Xiaomi CN and Global/AOSP providers to attach
 * reliable per-download pause/resume/cancel actions and track paused state.
 */
object DownloadHook : BaseHook() {

    private const val TAG = "HyperIsland[DownloadHook]"
    private const val PREF_GENERIC_WHITELIST = "pref_generic_whitelist"

    @Volatile private var hooked = false
    @Volatile private var enabled = false
    @Volatile private var moduleRef: XposedModule? = null
    @Volatile private var loadParam: PackageLoadedParam? = null

    override fun getTag() = TAG

    var extrasField: Field? = null

    private val processedNotifications = LinkedHashMap<String, NotificationInfo>()
    private val notificationFields = WeakMemberCache<Field> { type, name ->
        runCatching { type.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
    }
    private val downloadIdMap = mutableMapOf<Long, String>()
    private val iconGenerationCounter = AtomicLong()
    private val iconGenerationLock = Any()
    private val iconGenerationByItem = WeakHashMap<Any, Pair<String, Long>>()
    private val latestIconGenerationByKey = LinkedHashMap<String, Long>()
    /** Per-thread cluster ids captured from DownloadNotifier.getDownloadIds. */
    private val pendingClusterIds = ThreadLocal<LongArray?>()
    /** Tag -> cluster ids cache for async NotificationHelper deliveries on another thread. */
    private val clusterIdsByTag = DownloadNotifPolicy.ClusterTagCache(maxEntries = 32)

    data class NotificationInfo(
        var lastProgress: Int,
        var lastProcessTime: Long,
        var appName: String,
        var downloadId: Long = -1L,
        var isMultiFile: Boolean = false,
        var lastState: ProgressState? = null,
    )

    /**
     * Xiaomi loads URL icons asynchronously while reusing the same notification tag/id. Record a
     * generation for every item (including icon-less items) so an older callback cannot overwrite
     * a newer task's notification with its bitmap.
     */
    private fun trackIconGeneration(item: Any?) {
        if (item == null) return
        try {
            val tag = notificationFields.get(item.javaClass, "mNotificationTag")?.get(item) as? String
            val id = (notificationFields.get(item.javaClass, "mNotificationId")?.get(item) as? Number)?.toInt() ?: return
            val key = "${tag ?: "<null>"}:$id"
            val generation = iconGenerationCounter.incrementAndGet()
            synchronized(iconGenerationLock) {
                iconGenerationByItem[item] = key to generation
                latestIconGenerationByKey[key] = generation
                trimIconGenerationsLocked()
            }
        } catch (_: Throwable) {}
    }

    private fun invalidateIconGeneration(tag: String?, id: Int) {
        val key = "${tag ?: "<null>"}:$id"
        synchronized(iconGenerationLock) {
            latestIconGenerationByKey[key] = iconGenerationCounter.incrementAndGet()
            trimIconGenerationsLocked()
        }
    }

    private fun invalidateAllIconGenerations() {
        synchronized(iconGenerationLock) {
            latestIconGenerationByKey.keys.toList().forEach { key ->
                latestIconGenerationByKey[key] = iconGenerationCounter.incrementAndGet()
            }
        }
    }

    private fun trimIconGenerationsLocked() {
        while (latestIconGenerationByKey.size > 128) {
            val eldest = latestIconGenerationByKey.entries.iterator()
            if (!eldest.hasNext()) return
            eldest.next()
            eldest.remove()
        }
    }

    private fun isLatestIconGeneration(item: Any?): Boolean {
        if (item == null) return true
        synchronized(iconGenerationLock) {
            val (key, generation) = iconGenerationByItem[item] ?: return true
            return latestIconGenerationByKey[key] == generation
        }
    }

    init {
        try {
            extrasField = Notification::class.java.getDeclaredField("extras")
            extrasField?.isAccessible = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onInit(module: XposedModule, param: PackageLoadedParam) {
        moduleRef = module
        loadParam = param
        loadConfig()
        if (!enabled) return
        install(module, param)
    }

    override fun onConfigChanged() {
        val wasEnabled = enabled
        loadConfig()
        if (!wasEnabled && enabled) {
            val module = moduleRef ?: return
            val param = loadParam ?: return
            install(module, param)
        }
    }

    private fun loadConfig() {
        enabled = isDownloadsSelected(ConfigManager.getString(PREF_GENERIC_WHITELIST))
    }

    private fun install(module: XposedModule, param: PackageLoadedParam) {
        if (hooked) return
        synchronized(this) {
            if (hooked) return
            hooked = true
        }
        val classLoader = param.defaultClassLoader
        val pkg = param.packageName

        log(module) { "handleLoadPackage pkg=$pkg" }

        try {
            val nmClass = classLoader.loadClass("android.app.NotificationManager")
            hookNotifyMethod(module, nmClass, classLoader, pkg, hasTag = true)
            hookNotifyMethod(module, nmClass, classLoader, pkg, hasTag = false)
            hookCancelMethod(module, nmClass, hasTag = true)
            hookCancelMethod(module, nmClass, hasTag = false)
            hookJobServiceSetNotification(module, classLoader, pkg)

            if (pkg == "com.xiaomi.android.app.downloadmanager") {
                InProcessController.hookMiuiDownloadManager(module, classLoader)
            }

            hookGlobalDownloadNotifier(module, classLoader)
            hookDownloadNotificationHelper(module, classLoader)
            hookDownloadNotifierCancelAll(module, classLoader)
            hookDownloadUseCaseDelete(module, classLoader)
            hookDownloadManagerService(module, classLoader)
        } catch (e: Throwable) {
            logError(module, "Error hooking $pkg: ${e.brief()}")
        }
    }

    // ─── NotificationManager.notify() & JobService.setNotification() Hooks ───

    private fun hookNotifyMethod(
        module: XposedModule,
        nmClass: Class<*>,
        classLoader: ClassLoader,
        pkg: String,
        hasTag: Boolean
    ) {
        try {
            val method = if (hasTag)
                nmClass.getDeclaredMethod("notify", String::class.java, Int::class.javaPrimitiveType, Notification::class.java)
            else
                nmClass.getDeclaredMethod("notify", Int::class.javaPrimitiveType, Notification::class.java)

            module.safeHook("DownloadHook", method).intercept { chain ->
                if (!enabled) return@intercept chain.proceed()
                val tag = if (hasTag) chain.args[0] as? String else null
                val id = if (hasTag) chain.args[1] as Int else chain.args[0] as Int
                val notif = (if (hasTag) chain.args[2] else chain.args[1]) as Notification
                handleNotification(notif, module, classLoader, pkg, id, tag)
                chain.proceed()
            }
        } catch (e: Throwable) {
            logError(module, "notify hook failed: ${e.brief()}")
        }
    }

    /** Global/AOSP user-initiated download jobs post their notification through JobService.setNotification. */
    private fun hookJobServiceSetNotification(
        module: XposedModule,
        classLoader: ClassLoader,
        pkg: String,
    ) {
        if (Build.VERSION.SDK_INT < 34) return
        try {
            val jobServiceClass = classLoader.loadClass("android.app.job.JobService")
            val method = jobServiceClass.getDeclaredMethod(
                "setNotification",
                JobParameters::class.java,
                Int::class.javaPrimitiveType,
                Notification::class.java,
                Int::class.javaPrimitiveType,
            )
            module.safeHook("DownloadHook", method).intercept { chain ->
                if (!enabled) return@intercept chain.proceed()
                val id = chain.args[1] as Int
                val notif = chain.args[2] as? Notification
                if (notif != null) {
                    handleNotification(notif, module, classLoader, pkg, id, tag = null)
                }
                chain.proceed()
            }
            log(module) { "Hooked JobService.setNotification" }
        } catch (_: NoSuchMethodException) {
        } catch (_: ClassNotFoundException) {
        } catch (e: Throwable) {
            logError(module, "JobService.setNotification hook failed: ${e.brief()}")
        }
    }

    /** Captures exact download row ids per cluster on both Xiaomi CN and Global/AOSP DownloadNotifier. */
    private fun hookGlobalDownloadNotifier(module: XposedModule, classLoader: ClassLoader) {
        val candidates = listOf(
            "com.android.providers.downloads.service.DownloadNotifier",
            "com.android.providers.downloads.DownloadNotifier",
        )
        for (className in candidates) {
            try {
                val notifierClass = classLoader.loadClass(className)
                val idMethods = notifierClass.declaredMethods.filter {
                    it.name == "getDownloadIds" && it.returnType == LongArray::class.java
                }
                idMethods.forEach { method ->
                    module.safeHook("DownloadHook", method).intercept { chain ->
                        val result = chain.proceed()
                        if (enabled && result is LongArray) {
                            pendingClusterIds.set(result.copyOf())
                        }
                        result
                    }
                }
                val updateMethods = notifierClass.declaredMethods.filter { it.name == "updateWithLocked" }
                updateMethods.forEach { method ->
                    module.safeHook("DownloadHook", method).intercept { chain ->
                        try {
                            chain.proceed()
                        } finally {
                            pendingClusterIds.remove()
                        }
                    }
                }
                if (idMethods.isNotEmpty()) {
                    log(module) { "Hooked $className.getDownloadIds (${idMethods.size})" }
                }
            } catch (_: ClassNotFoundException) {
            } catch (e: Throwable) {
                logError(module, "$className hook error: ${e.brief()}")
            }
        }
    }

    private fun handleNotification(
        notif: Notification,
        module: XposedModule,
        classLoader: ClassLoader,
        pkg: String,
        id: Int,
        tag: String?,
    ) {
        val threadClusterIds = pendingClusterIds.get()?.toList().orEmpty()
        pendingClusterIds.remove()
        val capturedClusterIds = if (threadClusterIds.isNotEmpty()) {
            clusterIdsByTag.put(tag, threadClusterIds.toLongArray())
            threadClusterIds
        } else {
            clusterIdsByTag.get(tag)
        }
        try {
            val extras = extrasField?.get(notif) as? Bundle ?: return
            if (extras.getBoolean(InProcessController.EXTRA_PAUSED_OVERLAY, false)) return
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            val channelId = notif.channelId ?: ""
            log(module) { "[RAW/Notify] ch=$channelId | titleLen=${title.length} | textLen=${text.length} | cluster=$capturedClusterIds" }
            if (!isDownloadNotification(title, text, extras, channelId)) return

            val context = HookUtils.getContext(classLoader) ?: return
            val appName = pkg.substringAfterLast(".").replaceFirstChar { it.uppercase() }
            val fileName = extractFileName(title, text, extras).ifBlank {
                InProcessController.downloadFallbackLabel(context).toString()
            }
            val progress = extractProgress(title, text, extras)

            val saysMultiFile = extras.getBoolean("extra_download_is_multi_file", false)
            val verifiedClusterIds = capturedClusterIds
                .filter { it > 0L }
                .distinct()
                .filter { rowId ->
                    InProcessController.queryDownloadState(context, rowId)?.deleted != true
                }
            if (threadClusterIds.isEmpty() && capturedClusterIds.isNotEmpty() && verifiedClusterIds.isEmpty()) {
                clusterIdsByTag.remove(tag)
            }
            val namedRow = if (verifiedClusterIds.isEmpty()) {
                (extractDownloadId(extras).takeIf { it > 0 } ?: DownloadNotifPolicy.extractIdFromTag(tag).takeIf { it > 0 })
                    ?.let { rowId ->
                        InProcessController.queryDownloadState(context, rowId)
                            ?.takeUnless { it.deleted }
                            ?.let { rowId to it }
                    }
            } else {
                null
            }
            val activeIds = if (verifiedClusterIds.isEmpty() && namedRow == null) {
                InProcessController.activeDownloadIds(context).orEmpty()
            } else {
                emptyList()
            }
            val selection = DownloadNotifPolicy.selectTarget(
                clusterIds = verifiedClusterIds,
                verifiedNamedRowId = namedRow?.first,
                saysMultiFile = saysMultiFile,
                activeIds = activeIds,
            )
            val isMultiFile = selection.isMultiFile
            val downloadIdReliable = selection.reliable
            val downloadId = selection.downloadId ?: id.toLong()

            val singleRowState = when {
                isMultiFile -> null
                namedRow != null -> namedRow.second
                selection.downloadId != null -> InProcessController.queryDownloadState(context, selection.downloadId)
                    ?.takeUnless { it.deleted }
                else -> null
            }

            val allTargetsPaused = isMultiFile && selection.targetIds.isNotEmpty() &&
                selection.targetIds.all { rowId ->
                    val st = InProcessController.queryDownloadState(context, rowId)
                    st != null && !st.deleted && DownloadNotifPolicy.isPaused(st.status, st.control)
                }

            // The provider's own status and control are language independent; text is only the fallback.
            val resolvedState = if (allTargetsPaused) {
                ProgressState.PAUSED
            } else {
                DownloadNotifPolicy.resolveState(
                    providerStatus = singleRowState?.status,
                    providerControl = singleRowState?.control ?: DownloadNotifPolicy.CONTROL_RUN,
                    isMultiFile = isMultiFile,
                    title = title,
                    text = text,
                )
            }
            val isFailed = resolvedState == ProgressState.FAILED
            val isComplete = !isFailed && (resolvedState == ProgressState.COMPLETE || progress >= 100)
            val isWaiting = !isFailed && !isComplete && resolvedState == ProgressState.WAITING
            val isPaused = !isFailed && !isComplete && !isWaiting && resolvedState == ProgressState.PAUSED

            InProcessController.ensureRegistered(context, module)
            val taskIcon = InProcessController.resolveTaskIcon(extras)
            if (extras.containsKey(InProcessController.EXTRA_HAS_TASK_ICON)) {
                InProcessController.applyTaskIcon(extras, taskIcon)
            }

            // Completed, failed, or unidentifiable notifications keep the provider's own actions
            // (never fall back to "pause/cancel all" when identity is uncertain).
            if (DownloadNotifPolicy.shouldAttachActions(isComplete, isFailed, selection)) {
                val primaryIntent = when {
                    isPaused && isMultiFile && selection.targetIds.isNotEmpty() ->
                        InProcessController.resumeIdsIntent(context, selection.targetIds)
                    isPaused && isMultiFile -> InProcessController.resumeAllIntent(context)
                    isPaused -> InProcessController.resumeIntent(context, downloadId)
                    isMultiFile && selection.targetIds.isNotEmpty() ->
                        InProcessController.pauseIdsIntent(context, selection.targetIds, id, tag)
                    isMultiFile -> InProcessController.pauseAllIntent(context, id, tag)
                    else -> InProcessController.pauseIntent(context, downloadId, id, tag)
                }
                val cancelIntent = when {
                    isMultiFile && selection.targetIds.isNotEmpty() ->
                        InProcessController.cancelIdsIntent(context, selection.targetIds, id, tag)
                    isMultiFile -> InProcessController.cancelAllIntent(context, id, tag)
                    else -> InProcessController.cancelIntent(context, downloadId, id, tag)
                }
                val primaryLabel = if (isPaused) {
                    InProcessController.resumeActionLabel(context)
                } else {
                    InProcessController.pauseActionLabel(context)
                }
                val cancelLabel = InProcessController.cancelActionLabel(context)
                notif.actions = when {
                    isWaiting -> emptyArray()
                    else -> arrayOf(
                        Notification.Action.Builder(
                            Icon.createWithResource(
                                context,
                                if (isPaused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                            ),
                            primaryLabel,
                            primaryIntent,
                        ).build(),
                        Notification.Action.Builder(
                            Icon.createWithResource(context, android.R.drawable.ic_delete),
                            cancelLabel,
                            cancelIntent,
                        ).build(),
                    )
                }
            }

            val key = "${pkg}_${tag ?: "null"}_$id"
            val now = android.os.SystemClock.elapsedRealtime()
            synchronized(processedNotifications) {
                processedNotifications.entries.removeIf { now - it.value.lastProcessTime > 10_000L }
                val previous = processedNotifications.remove(key)
                val next = NotificationInfo(progress, now, appName, downloadId, isMultiFile, resolvedState)
                processedNotifications[key] = next
                if (processedNotifications.size > 128) {
                    processedNotifications.keys.iterator().also { it.next(); it.remove() }
                }
                if (previous != null &&
                    previous.lastProgress == progress &&
                    previous.downloadId == downloadId &&
                    previous.isMultiFile == isMultiFile &&
                    previous.lastState == resolvedState
                ) {
                    return
                }
                if (downloadId > 0) {
                    downloadIdMap[downloadId] = pkg
                }
            }

            log(module) {
                "[Notify] $appName | nameLen=${fileName.length} | $progress% | state=$resolvedState | " +
                    "notifId=$id | tag=$tag | downloadId=$downloadId | multi=$isMultiFile | reliable=$downloadIdReliable"
            }

            if (isComplete || isFailed) {
                clusterIdsByTag.remove(tag)
            } else {
                val snapshot = InProcessController.DownloadNotifSnapshot(
                    notifId = id,
                    notifTag = tag,
                    channelId = notif.channelId ?: "download",
                    fileName = fileName,
                    progress = progress,
                    downloadId = downloadId,
                    isMultiFile = isMultiFile,
                    packageName = pkg,
                    taskIcon = taskIcon,
                    downloadIdReliable = downloadIdReliable,
                    targetIds = selection.targetIds,
                )
                InProcessController.recordActiveSnapshot(snapshot)
            }

        } catch (e: Throwable) {
            logError(module, "handleNotification error: ${e.brief()}")
        }
    }

    // ─── DownloadManager Hook ─────────────────────────────────────────────────

    /** Capture the real task thumbnail before Xiaomi's NotificationHelper posts the notification. */
    private fun hookDownloadNotificationHelper(module: XposedModule, classLoader: ClassLoader) {
        try {
            val clazz = classLoader.loadClass("com.android.providers.downloads.util.NotificationHelper")
            clazz.declaredMethods
                .filter { it.name == "notify" && it.parameterTypes.size == 3 }
                .forEach { method ->
                    module.safeHook("DownloadHook", method).intercept { chain ->
                        if (!enabled) return@intercept chain.proceed()
                        val item = chain.args[0]
                        trackIconGeneration(item)
                        runCatching {
                            val itemTag = item?.let {
                                notificationFields.get(it.javaClass, "mNotificationTag")?.get(it) as? String
                            }
                            pendingClusterIds.get()?.let { ids ->
                                clusterIdsByTag.put(itemTag, ids)
                            }
                        }
                        var replacementIconUrl: String? = null
                        var shouldOverrideIconUrl = false
                        try {
                            val context = HookUtils.getContext(classLoader)
                            if (context != null) {
                                InProcessController.ensureRegistered(context, module)
                                val currentIconUrl = chain.args[2] as? String
                                val ownerPackage = chain.args[1] as? String
                                val builder = item?.let { notificationFields.get(it.javaClass, "mBuilder") }?.let { field ->
                                    field.get(item) as? Notification.Builder
                                }
                                val activeDownloadCount = InProcessController.activeDownloadCount(context)
                                val isSingleActiveTask = activeDownloadCount == 1
                                val hasMultipleActiveTasks = (activeDownloadCount ?: 0) > 1
                                if (InProcessController.isTaskIconEnabled() &&
                                    isSingleActiveTask && currentIconUrl.isNullOrBlank()
                                ) {
                                    replacementIconUrl = InProcessController.resolveTaskThumbnailUrl(
                                        context,
                                        ownerPackage,
                                    )
                                    shouldOverrideIconUrl = replacementIconUrl != null
                                } else if (hasMultipleActiveTasks) {
                                    // The native notifier already aggregates these rows. Clear only
                                    // its task URL so NotificationHelper falls back to the package
                                    // icon without changing the aggregate notification itself.
                                    replacementIconUrl = null
                                    shouldOverrideIconUrl = true
                                }
                                val effectiveIconUrl = if (hasMultipleActiveTasks) {
                                    null
                                } else {
                                    currentIconUrl?.takeIf(String::isNotBlank) ?: replacementIconUrl
                                }
                                val shouldUseTaskIcon = isSingleActiveTask &&
                                    InProcessController.isTaskIconEnabled() &&
                                    !effectiveIconUrl.isNullOrBlank()
                                if (shouldUseTaskIcon) {
                                    builder?.extras?.putBoolean(
                                        InProcessController.EXTRA_HAS_TASK_ICON,
                                        true,
                                    )
                                } else {
                                    builder?.extras?.remove(
                                        InProcessController.EXTRA_HAS_TASK_ICON,
                                    )
                                }
                            }
                        } catch (e: Throwable) {
                            logError(module, "NotificationHelper thumbnail hook error: ${e.brief()}")
                        }
                        if (shouldOverrideIconUrl) {
                            val args = chain.args.toTypedArray()
                            args[2] = replacementIconUrl
                            chain.proceed(args)
                        } else {
                            chain.proceed()
                        }
                    }
                }
            clazz.declaredMethods
                .filter { it.name == "updateNotification" }
                .forEach { method ->
                    module.safeHook("DownloadHook", method).intercept { chain ->
                        if (!enabled) return@intercept chain.proceed()
                        var shouldProceed = true
                        try {
                            val bitmap = chain.args.firstOrNull { it is Bitmap } as? Bitmap
                            val item = chain.args.firstOrNull { arg ->
                                arg != null && notificationFields.get(arg.javaClass, "mBuilder") != null
                            }
                            if (!isLatestIconGeneration(item)) {
                                shouldProceed = false
                                log(module) { "Ignored stale Download Manager icon callback" }
                            }
                            val builder = item?.let { notificationFields.get(it.javaClass, "mBuilder") }?.let { field ->
                                field.get(item) as? Notification.Builder
                            }
                            val context = HookUtils.getContext(classLoader)
                            if (shouldProceed && bitmap != null && builder != null && context != null &&
                                InProcessController.activeDownloadCount(context) == 1 &&
                                builder.extras.getBoolean(
                                    InProcessController.EXTRA_HAS_TASK_ICON,
                                    false,
                                )
                            ) {
                                InProcessController.ensureRegistered(context, module)
                                InProcessController.applyTaskIcon(
                                    builder.extras,
                                    Icon.createWithBitmap(bitmap),
                                )
                            }
                        } catch (e: Throwable) {
                            logError(module, "NotificationHelper icon hook error: ${e.brief()}")
                        }
                        if (shouldProceed) chain.proceed() else null
                    }
                }
            log(module) { "Hooked NotificationHelper.updateNotification" }
        } catch (_: ClassNotFoundException) {
        } catch (e: Throwable) {
            logError(module, "NotificationHelper hook error: ${e.brief()}")
        }
    }

    private fun hookCancelMethod(module: XposedModule, nmClass: Class<*>, hasTag: Boolean) {
        try {
            val method = if (hasTag) {
                nmClass.getDeclaredMethod(
                    "cancel",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                )
            } else {
                nmClass.getDeclaredMethod("cancel", Int::class.javaPrimitiveType)
            }
            module.safeHook("DownloadHook", method).intercept { chain ->
                if (!enabled) return@intercept chain.proceed()
                val tag = if (hasTag) chain.args[0] as? String else null
                val id = (if (hasTag) chain.args[1] else chain.args[0]) as Int
                invalidateIconGeneration(tag, id)
                clusterIdsByTag.remove(tag)
                chain.proceed()
            }
        } catch (e: Throwable) {
            logError(module, "cancel hook failed: ${e.brief()}")
        }
    }

    /** Download Manager UI marks or removes rows here when the user deletes a task. */
    private fun hookDownloadUseCaseDelete(module: XposedModule, classLoader: ClassLoader) {
        val candidates = listOf(
            "com.android.providers.downloads.ui.domain.DownloadUseCase",
            "com.android.providers.downloads.p000ui.domain.DownloadUseCase",
        )
        for (className in candidates) {
            try {
                val clazz = classLoader.loadClass(className)
                val methods = clazz.declaredMethods.filter { it.name == "delete" }
                if (methods.isEmpty()) continue
                methods.forEach { method ->
                    module.safeHook("DownloadHook", method).intercept { chain ->
                        if (!enabled) return@intercept chain.proceed()
                        val context = chain.args.firstOrNull { it is android.content.Context }
                            as? android.content.Context
                        val task = chain.args.firstOrNull { arg ->
                            arg != null && notificationFields.get(arg.javaClass, "downloadId") != null
                        }
                        val downloadId = try {
                            task?.let { notificationFields.get(it.javaClass, "downloadId") }?.let { field ->
                                (field.get(task) as? Number)?.toLong() ?: -1L
                            } ?: -1L
                        } catch (_: Throwable) {
                            -1L
                        }
                        val title = try {
                            task?.let { notificationFields.get(it.javaClass, "title") }?.let { field ->
                                field.get(task) as? String
                            }
                        } catch (_: Throwable) {
                            null
                        }
                        chain.proceed().also {
                            if (context != null && downloadId > 0) {
                                InProcessController.ensureRegistered(context, module)
                                InProcessController.onDownloadDeleted(context, downloadId, title)
                            }
                        }
                    }
                }
                log(module) { "Hooked $className.delete" }
                break
            } catch (_: ClassNotFoundException) {
            } catch (e: Throwable) {
                logError(module, "DownloadUseCase delete hook error ($className): ${e.brief()}")
            }
        }
    }

    /** DownloadService.onCreate calls this and otherwise clears our paused overlay too. */
    private fun hookDownloadNotifierCancelAll(module: XposedModule, classLoader: ClassLoader) {
        val candidates = listOf(
            "com.android.providers.downloads.service.DownloadNotifier",
            "com.android.providers.downloads.DownloadNotifier",
        )
        for (className in candidates) {
            try {
                val clazz = classLoader.loadClass(className)
                val method = clazz.getDeclaredMethod("cancelAll")
                module.safeHook("DownloadHook", method).intercept { chain ->
                    if (!enabled) return@intercept chain.proceed()
                    invalidateAllIconGenerations()
                    clusterIdsByTag.clear()
                    val context = HookUtils.getContext(classLoader)
                    val hadVisibleOverlay = context != null && InProcessController.isPausedOverlayVisible(context)
                    chain.proceed().also {
                        if (context != null) {
                            InProcessController.ensureRegistered(context, module)
                            InProcessController.restorePausedOverlayAfterNotificationClear(
                                context,
                                hadVisibleOverlayBeforeClear = hadVisibleOverlay,
                            )
                        }
                    }
                }
                log(module) { "Hooked $className.cancelAll" }
            } catch (_: ClassNotFoundException) {
            } catch (_: NoSuchMethodException) {
            } catch (e: Throwable) {
                logError(module, "$className.cancelAll hook error: ${e.brief()}")
            }
        }
    }

    private fun hookDownloadManagerService(module: XposedModule, classLoader: ClassLoader) {
        val candidates = listOf(
            "com.android.providers.downloads.DownloadProvider",
            "com.android.providers.downloads.DownloadThread",
            "com.android.providers.downloads.DownloadManager",
            "android.app.DownloadManager"
        )
        for (className in candidates) {
            try {
                val clazz = classLoader.loadClass(className)
                for (method in clazz.declaredMethods) {
                    val name = method.name.lowercase()
                    when {
                        name.contains("pause") -> hookLogMethod(module, clazz, method.name, "Pause")
                        name.contains("resume") -> hookLogMethod(module, clazz, method.name, "Resume")
                        name.contains("cancel") || name.contains("remove") || name.contains("delete") ->
                            hookLogMethod(module, clazz, method.name, "Cancel")
                    }
                }
            } catch (_: ClassNotFoundException) {
            } catch (e: Throwable) {
                logError(module, "DownloadManager hook error ($className): ${e.brief()}")
            }
        }
    }

    private fun hookLogMethod(module: XposedModule, clazz: Class<*>, methodName: String, label: String) {
        try {
            val method = clazz.getDeclaredMethod(methodName)
            module.safeHook("DownloadHook", method).intercept { chain ->
                if (!enabled) return@intercept chain.proceed()
                log(module) { "[$label] $methodName called" }
                chain.proceed()
            }
        } catch (_: Throwable) {}
    }

    // ─── Utility ──────────────────────────────────────────────────────────────

    private val PERCENT_PATTERN = Pattern.compile("(?:%\\s*(\\d{1,3})|(\\d{1,3})\\s*%)")
    private val FILE_NAME_PATTERN = Pattern.compile(
        "([\\p{L}\\p{M}\\p{N}\\s\\-_.]+(?:\\.[\\p{L}\\p{N}]{2,5})?)",
        Pattern.CASE_INSENSITIVE,
    )

    private fun isDownloadNotification(
        title: String,
        text: String,
        extras: Bundle,
        channelId: String,
    ): Boolean {
        if (extras.containsKey("extra_download_id") ||
            extras.containsKey("extra_download_current_bytes") ||
            extras.containsKey("extra_download_total_bytes") ||
            extras.containsKey("extra_download_is_multi_file")
        ) {
            return true
        }
        if (extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0) return true
        if (DownloadNotifPolicy.isDownloadChannel(channelId)) return true
        return ProgressWords.detect(title) != null || ProgressWords.detect(text) != null
    }

    private fun extractProgress(title: String, text: String, extras: Bundle): Int {
        val current = extras.getLong("extra_download_current_bytes", -1L)
        val total = extras.getLong("extra_download_total_bytes", -1L)
        if (current >= 0 && total > 0) return ((current * 100L) / total).toInt().coerceIn(0, 100)

        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val raw = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        if (max > 0 && raw >= 0) return ((raw.toLong() * 100L) / max.toLong()).toInt().coerceIn(0, 100)

        extractPercentFromText(title)?.let { return it }
        extractPercentFromText(text)?.let { return it }
        return -1
    }

    private fun extractPercentFromText(text: String): Int? {
        if (text.isEmpty()) return null
        val m = PERCENT_PATTERN.matcher(ProgressWords.fold(text))
        if (!m.find()) return null
        val value = (m.group(1) ?: m.group(2))?.toIntOrNull() ?: return null
        return value.takeIf { it in 0..100 }
    }

    private fun extractDownloadId(extras: Bundle): Long {
        extras.getLong("extra_download_id", -1L).takeIf { it > 0 }?.let { return it }
        extras.getInt("extra_download_id", -1).takeIf { it > 0 }?.let { return it.toLong() }
        for (key in listOf("android.downloadId", "downloadId", "notification_id")) {
            extras.getLong(key, -1L).takeIf { it > 0 }?.let { return it }
        }
        val intId = extras.getInt("android.downloadId", -1)
        return if (intId > 0) intId.toLong() else -1L
    }

    private fun extractFileName(title: String, text: String, extras: Bundle): String {
        extractFileNameFromText(title).takeIf { it.isNotEmpty() }?.let { return it }
        extractFileNameFromText(text).takeIf { it.isNotEmpty() }?.let { return it }
        val extraText = extras.getString("android.title") ?: extras.getString("android.text")
        if (extraText != null) extractFileNameFromText(extraText).takeIf { it.isNotEmpty() }?.let { return it }
        return ""
    }

    private fun extractFileNameFromText(text: String): String {
        if (text.isEmpty()) return ""
        val s = ProgressWords.stripTransferAffixes(text)
        val m = FILE_NAME_PATTERN.matcher(s)
        if (m.find()) {
            val name = m.group(1)?.trim() ?: ""
            return if (name.length > 30) name.substring(0, 27) + "..." else name
        }
        return if (s.length > 30) s.substring(0, 27) + "..." else s
    }
}
