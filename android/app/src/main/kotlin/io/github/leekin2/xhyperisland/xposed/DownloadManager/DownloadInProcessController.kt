package io.github.leekin2.xhyperisland.xposed

import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.data.AppLanguages
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import io.github.leekin2.xhyperisland.R as ModuleR
import io.github.leekin2.xhyperisland.xposed.hook.DownloadNotifPolicy
import io.github.leekin2.xhyperisland.xposed.utils.SafeHandler
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safeHook
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.libxposed.api.XposedModule

/**
 * In-process controller for DownloadProvider actions (pause, resume, cancel) and paused overlay.
 * Adapts to both Xiaomi CN and Global/AOSP providers via runtime URIs, channels, and JobScheduler.
 */
object InProcessController {

    private const val TAG = "HyperIsland[InProcessController]"

    private const val ACTION          = "io.github.leekin2.xhyperisland.INTERNAL_CTRL"
    private const val DOWNLOAD_JOB_SERVICE = "com.android.providers.downloads.DownloadJobService"
    private const val EXTRA_CMD       = "cmd"
    private const val EXTRA_ID        = "dlId"
    private const val EXTRA_IDS       = "dlIds"
    private const val EXTRA_NOTIF_ID  = "notifId"
    private const val EXTRA_NOTIF_TAG = "notifTag"

    const val CMD_PAUSE   = "pause"
    const val CMD_RESUME  = "resume"
    const val CMD_CANCEL  = "cancel"
    const val CMD_DISMISS = "dismiss"
    const val EXTRA_PAUSED_OVERLAY = "io.github.leekin2.xhyperisland.extra.PAUSED_DOWNLOAD_OVERLAY"
    const val EXTRA_HAS_TASK_ICON = "io.github.leekin2.xhyperisland.extra.HAS_DOWNLOAD_TASK_ICON"

    private const val STATUS_PENDING       = DownloadNotifPolicy.STATUS_PENDING
    private const val STATUS_RUNNING       = DownloadNotifPolicy.STATUS_RUNNING
    private const val STATUS_PAUSED_BY_APP = DownloadNotifPolicy.STATUS_PAUSED_BY_APP
    private const val STATUS_WAITING_MAX   = DownloadNotifPolicy.STATUS_WAITING_MAX
    private const val STATUS_NOT_FOUND     = Int.MIN_VALUE
    private const val CONTROL_RUN          = DownloadNotifPolicy.CONTROL_RUN
    private const val CONTROL_PAUSED       = DownloadNotifPolicy.CONTROL_PAUSED
    private const val ACTIVE_WHERE =
        "status IN ($STATUS_PENDING, $STATUS_RUNNING) AND " +
            "(control IS NULL OR control != $CONTROL_PAUSED) AND " +
            "(deleted IS NULL OR deleted != 1)"
    private const val PAUSED_WHERE =
        "(status = $STATUS_PAUSED_BY_APP OR " +
            "(control = $CONTROL_PAUSED AND status BETWEEN $STATUS_PENDING AND $STATUS_WAITING_MAX)) AND " +
            "(deleted IS NULL OR deleted != 1)"

    private val DOWNLOADS_URI     = Uri.parse("content://downloads/my_downloads")
    private val DOWNLOADS_URI_ALL = Uri.parse("content://downloads/all_downloads")

    @Volatile private var registered = false
    @Volatile private var resumeNotificationEnabled = FeatureDefaults.DOWNLOAD_RESUME_NOTIFICATION
    @Volatile private var showTaskIconEnabled = FeatureDefaults.DOWNLOAD_SHOW_TASK_ICON
    @Volatile private var module: XposedModule? = null

    private val mainHandler = SafeHandler(TAG)
    data class DownloadNotifSnapshot(
        val notifId: Int,
        val notifTag: String?,
        val channelId: String,
        val fileName: String,
        val progress: Int,
        val downloadId: Long,
        val isMultiFile: Boolean,
        val packageName: String,
        val taskIcon: Icon? = null,
        val downloadIdReliable: Boolean = true,
        val targetIds: List<Long> = emptyList(),
    )

    @Volatile var lastDownloadSnapshot: DownloadNotifSnapshot? = null
    @Volatile private var pausedOverlaySnapshot: DownloadNotifSnapshot? = null
    private val activeSnapshots = object : LinkedHashMap<Long, DownloadNotifSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, DownloadNotifSnapshot>?): Boolean =
            size > 16
    }
    @Volatile private var reconcileContext: Context? = null
    private val reconcileRunnable = Runnable {
        reconcileContext?.let(::reconcilePausedOverlay)
    }
    private const val PAUSED_OVERLAY_ID = 0x48594F01

    fun recordActiveSnapshot(snapshot: DownloadNotifSnapshot) {
        lastDownloadSnapshot = snapshot
        val ids = snapshot.targetIds.ifEmpty {
            snapshot.downloadId.takeIf { it > 0L }?.let(::listOf).orEmpty()
        }
        if (ids.isNotEmpty()) {
            synchronized(activeSnapshots) {
                for (id in ids) {
                    activeSnapshots[id] = snapshot
                }
            }
        }
    }

    private fun findActiveSnapshot(targetIds: List<Long>, downloadId: Long): DownloadNotifSnapshot? {
        synchronized(activeSnapshots) {
            for (id in targetIds) {
                activeSnapshots[id]?.let { return it }
            }
            if (downloadId > 0L) {
                activeSnapshots[downloadId]?.let { return it }
            }
        }
        return lastDownloadSnapshot
    }

    fun isPausedOverlayVisible(context: Context): Boolean = runCatching {
        providerContext(context)
            .getSystemService(NotificationManager::class.java)
            ?.activeNotifications
            ?.any { it.id == PAUSED_OVERLAY_ID } == true
    }.getOrDefault(false)

    private fun scheduleReconcile(context: Context, delayMs: Long) {
        reconcileContext = context.applicationContext ?: context
        mainHandler.removeCallbacks(reconcileRunnable)
        mainHandler.postDelayed(reconcileRunnable, delayMs)
    }

    /**
     * The download thread may write its row once more after our pause, so the task looks active for a
     * moment. Until this time ([android.os.SystemClock.elapsedRealtime]) that is not taken for a resume.
     */
    @Volatile private var pauseSettlesAt = 0L
    private const val PAUSE_SETTLE_MS = 2_000L

    /** Raised by every pause, resume and cancel; an overlay scheduled by an older one is not posted. */
    @Volatile private var overlayEpoch = 0

    private fun pauseSettlesIn(): Long = pauseSettlesAt - android.os.SystemClock.elapsedRealtime()

    /**
     * The download provider shares its process with MTP and the media provider, and the application
     * belongs to whichever of them started it. A notification posted for one of the others is refused
     * ("No Channel found for pkg=com.android.mtp"), so ours is always posted for the provider itself.
     * Action intents keep the application context: our receiver is registered under that package.
     */
    private fun providerContext(context: Context): Context {
        val provider = ConfigStorageSchema.DOWNLOADS_PACKAGE
        if (context.packageName == provider) return context
        return try {
            context.createPackageContext(provider, 0)
        } catch (e: Exception) {
            module?.logError("$TAG: provider context unavailable: ${e.brief()}")
            context
        }
    }

    private fun packageStringId(context: Context, name: String): Int =
        context.resources.getIdentifier(name, "string", context.packageName)

    private fun downloadManagerText(
        context: Context,
        resourceNames: List<String>,
        moduleFallbackRes: Int,
        lastResort: String,
    ): CharSequence {
        for (name in resourceNames) {
            val id = packageStringId(context, name)
            if (id != 0) {
                runCatching { context.getText(id) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
        }
        runCatching { context.moduleContext().getText(moduleFallbackRes) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        return lastResort
    }

    fun pauseActionLabel(context: Context): CharSequence = downloadManagerText(
        context,
        listOf("pause", "pause_download", "download_pause", "download_status_paused", "paused_by_app"),
        ModuleR.string.download_action_pause,
        "Pause",
    )

    fun resumeActionLabel(context: Context): CharSequence = downloadManagerText(
        context,
        listOf("resume", "download_status_continue", "resume_download", "continue_download"),
        ModuleR.string.download_action_resume,
        "Resume",
    )

    fun cancelActionLabel(context: Context): CharSequence = downloadManagerText(
        context,
        listOf("button_cancel_download", "cancel", "dialog_button_cancel"),
        ModuleR.string.download_action_cancel,
        "Cancel",
    )

    fun pausedStateLabel(context: Context): CharSequence {
        val deviceLocaleTag = runCatching {
            val locales = context.resources.configuration.locales
            if (!locales.isEmpty) locales[0].toLanguageTag() else ""
        }.getOrDefault("")
        val chosenLocaleTag = ConfigManager.getString(AppLanguages.PREF_KEY)
        if (DownloadNotifPolicy.preferModulePausedStateLabel(deviceLocaleTag, chosenLocaleTag)) {
            runCatching { context.moduleContext().getText(ModuleR.string.download_state_paused) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        return downloadManagerText(
            context,
            listOf("download_status_paused", "paused_by_app"),
            ModuleR.string.download_state_paused,
            "Paused",
        )
    }

    fun downloadFallbackLabel(context: Context): CharSequence =
        context.applicationInfo.loadLabel(context.packageManager)

    private fun aggregateDownloadLabel(context: Context, count: Int): String {
        val id = packageStringId(context, "notif_title_file_size")
        if (id != 0) {
            runCatching { context.getString(id, count) }
                .getOrNull()
                ?.takeIf(String::isNotBlank)
                ?.let { return it }
        }
        return downloadFallbackLabel(context).toString()
    }

    private fun loadSettings() {
        resumeNotificationEnabled = ConfigManager.getBoolean("pref_resume_notification", FeatureDefaults.DOWNLOAD_RESUME_NOTIFICATION)
        showTaskIconEnabled = ConfigManager.getBoolean("pref_download_show_task_icon", FeatureDefaults.DOWNLOAD_SHOW_TASK_ICON)
        module?.log { "$TAG: settings loaded — resumeNotification=$resumeNotificationEnabled, " +
                "showTaskIcon=$showTaskIconEnabled" }
    }

    fun ensureRegistered(context: Context, xposedModule: XposedModule) {
        if (registered) return
        val appCtx = context.applicationContext ?: context
        module = xposedModule

        ConfigManager.init(xposedModule)
        loadSettings()
        ConfigManager.addChangeListener { loadSettings() }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                try {
                    val id = intent.getLongExtra(EXTRA_ID, -1L)
                    val ids = intent.getLongArrayExtra(EXTRA_IDS)?.filter { it > 0L }?.distinct().orEmpty()
                    val srcNotifId = intent.getIntExtra(EXTRA_NOTIF_ID, Int.MIN_VALUE)
                    val srcNotifTag = intent.getStringExtra(EXTRA_NOTIF_TAG)
                    val cmd = intent.getStringExtra(EXTRA_CMD)
                    when (cmd) {
                        CMD_PAUSE -> {
                            val isAll = ids.isEmpty() && id <= 0
                            val targetIds = when {
                                ids.isNotEmpty() -> ids
                                id > 0 -> listOf(id)
                                else -> emptyList()
                            }
                            val existingPaused = pausedOverlaySnapshot
                            val mergedTargets = if (isAll) {
                                emptyList()
                            } else {
                                DownloadNotifPolicy.mergePausedTargets(
                                    existingPaused?.targetIds.orEmpty(),
                                    targetIds,
                                )
                            }
                            val isMulti = isAll || mergedTargets.size > 1 || ids.size > 1
                            val snapshot = findActiveSnapshot(targetIds, id) ?: existingPaused
                            overlayEpoch++
                            pauseSettlesAt = android.os.SystemClock.elapsedRealtime() + PAUSE_SETTLE_MS
                            when {
                                ids.isNotEmpty() -> pauseIds(appCtx, ids)
                                id > 0 -> pause(appCtx, id)
                                else -> pauseAll(appCtx)
                            }
                            cancelStaleProviderNotification(appCtx, srcNotifTag, srcNotifId, targetIds)
                            schedulePausedOverlay(appCtx, isMulti, snapshot, mergedTargets)
                        }
                        CMD_RESUME -> {
                            val isAll = ids.isEmpty() && id <= 0
                            val targetIds = when {
                                ids.isNotEmpty() -> ids
                                id > 0 -> listOf(id)
                                else -> emptyList()
                            }
                            val existingPaused = pausedOverlaySnapshot
                            val remainingPaused = DownloadNotifPolicy.remainingPausedTargets(
                                existingPaused?.targetIds.orEmpty(),
                                targetIds,
                                isAll = isAll,
                            )
                            overlayEpoch++
                            // What stays paused may have been paused a moment ago and still needs its time.
                            if (remainingPaused.isEmpty()) pauseSettlesAt = 0L
                            when {
                                ids.isNotEmpty() -> resumeIds(appCtx, ids)
                                id > 0 -> resume(appCtx, id)
                                else -> resumeAll(appCtx)
                            }
                            if (remainingPaused.isEmpty()) {
                                pausedOverlaySnapshot = null
                                cancelPausedOverlay(appCtx)
                            } else {
                                schedulePausedOverlay(
                                    appCtx,
                                    remainingPaused.size > 1,
                                    existingPaused,
                                    remainingPaused,
                                )
                            }
                        }
                        CMD_CANCEL -> {
                            val isAll = ids.isEmpty() && id <= 0
                            val targetIds = when {
                                ids.isNotEmpty() -> ids
                                id > 0 -> listOf(id)
                                else -> emptyList()
                            }
                            val existingPaused = pausedOverlaySnapshot
                            val remainingPaused = DownloadNotifPolicy.remainingPausedTargets(
                                existingPaused?.targetIds.orEmpty(),
                                targetIds,
                                isAll = isAll,
                            )
                            // Cancelling another download must not stop the overlay of one that was just paused.
                            if (remainingPaused.isEmpty() || remainingPaused != existingPaused?.targetIds) {
                                overlayEpoch++
                                if (remainingPaused.isEmpty()) pauseSettlesAt = 0L
                            }
                            when {
                                ids.isNotEmpty() -> cancelIds(appCtx, ids)
                                id > 0 -> cancel(appCtx, id)
                                else -> cancelAll(appCtx)
                            }
                            cancelStaleProviderNotification(appCtx, srcNotifTag, srcNotifId, targetIds)
                            if (remainingPaused.isEmpty()) {
                                pausedOverlaySnapshot = null
                                cancelPausedOverlay(appCtx)
                            } else if (existingPaused != null && remainingPaused != existingPaused.targetIds) {
                                schedulePausedOverlay(
                                    appCtx,
                                    remainingPaused.size > 1,
                                    existingPaused,
                                    remainingPaused,
                                )
                            }
                        }
                        CMD_DISMISS -> {
                            val notifId  = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
                            val notifTag = intent.getStringExtra(EXTRA_NOTIF_TAG)
                            if (notifId > 0) {
                                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                                nm?.cancel(notifTag, notifId)
                            }
                        }
                    }
                } catch (e: Throwable) {
                    module?.logError("$TAG: onReceive failed: ${e.brief()}")
                }
            }
        }

        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appCtx.registerReceiver(receiver, filter)
        }
        registerDownloadObserver(appCtx)
        registered = true
        xposedModule.log { "$TAG: registered in pid=${android.os.Process.myPid()}" }
    }

    /**
     * The paused notification is owned by this module, not DownloadProvider. Observe its table so
     * deleting or otherwise ending the paused task outside our action buttons also removes it.
     */
    private fun registerDownloadObserver(context: Context) {
        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                safely(TAG) {
                    scheduleReconcile(context, 200L)
                }
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                safely(TAG) { onChange(selfChange) }
            }
        }
        var registeredAny = false
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.registerContentObserver(uri, true, observer)
                registeredAny = true
            } catch (e: Exception) {
                module?.logError("$TAG: register observer uri=$uri err=${e.brief()}")
            }
        }
        if (!registeredAny) module?.logError("$TAG: unable to observe download changes")
    }

    private fun reconcilePausedOverlay(context: Context) {
        val snapshot = pausedOverlaySnapshot ?: return
        val activeIds = activeDownloadIds(context)
        if (activeIds != null &&
            DownloadNotifPolicy.shouldClearPausedOverlay(snapshot.targetIds, activeIds)
        ) {
            val settlesIn = pauseSettlesIn()
            if (settlesIn > 0L) {
                scheduleReconcile(context, settlesIn + 100L)
                return
            }
            val stillPaused = DownloadNotifPolicy.remainingPausedTargets(
                snapshot.targetIds,
                activeIds,
                isAll = snapshot.targetIds.isEmpty(),
            )
            if (stillPaused.isNotEmpty()) {
                val rebuilt = queryPausedSnapshot(
                    context = context,
                    preferredChannel = snapshot.channelId,
                    targetIds = stillPaused,
                )
                if (rebuilt != null) {
                    pausedOverlaySnapshot = rebuilt
                    postPausedOverlay(context, rebuilt.isMultiFile, rebuilt)
                    return
                }
            }
            pausedOverlaySnapshot = null
            cancelPausedOverlay(context)
            module?.log { "$TAG: removed paused overlay because tracked download became active" }
            return
        }
        if (snapshot.targetIds.isNotEmpty()) {
            val remainingIds = snapshot.targetIds.filter { id ->
                val st = queryDownloadState(context, id)
                st == null || (!st.deleted && DownloadNotifPolicy.isPaused(st.status, st.control))
            }
            when {
                remainingIds.isEmpty() -> {
                    pausedOverlaySnapshot = null
                    cancelPausedOverlay(context)
                    module?.log { "$TAG: removed stale paused overlay for targets=${snapshot.targetIds}" }
                }
                remainingIds.size < snapshot.targetIds.size -> {
                    val rebuilt = queryPausedSnapshot(
                        context = context,
                        preferredChannel = snapshot.channelId,
                        targetIds = remainingIds,
                    )
                    if (rebuilt != null) {
                        pausedOverlaySnapshot = rebuilt
                        postPausedOverlay(context, rebuilt.isMultiFile, rebuilt)
                    } else {
                        pausedOverlaySnapshot = null
                        cancelPausedOverlay(context)
                    }
                }
            }
            return
        }
        val shouldRemove = when {
            snapshot.isMultiFile || !snapshot.downloadIdReliable ->
                queryHasPausedDownload(context) == false
            else -> {
                val state = queryDownloadState(context, snapshot.downloadId)
                state != null && (state.deleted || state.status == STATUS_NOT_FOUND)
            }
        }
        if (shouldRemove) {
            pausedOverlaySnapshot = null
            cancelPausedOverlay(context)
            module?.log { "$TAG: removed stale paused overlay for id=${snapshot.downloadId}" }
        }
    }

    data class DownloadState(
        val status: Int,
        val deleted: Boolean,
        val control: Int = CONTROL_RUN,
    )

    fun queryDownloadState(context: Context, downloadId: Long): DownloadState? {
        if (downloadId <= 0) return DownloadState(STATUS_NOT_FOUND, deleted = true)
        var queried = false
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf("status", "deleted", "control"),
                    "_id = ?",
                    arrayOf(downloadId.toString()),
                    null,
                )?.use { cursor ->
                    queried = true
                    if (cursor.moveToFirst()) {
                        return DownloadState(
                            status = cursor.getInt(0),
                            deleted = cursor.getInt(1) != 0,
                            control = cursor.getInt(2),
                        )
                    }
                }
            } catch (_: Exception) {}
        }
        return if (queried) DownloadState(STATUS_NOT_FOUND, deleted = true) else null
    }

    private fun queryHasPausedDownload(context: Context): Boolean? {
        var queried = false
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf("_id"),
                    PAUSED_WHERE,
                    null,
                    null,
                )?.use { cursor ->
                    queried = true
                    if (cursor.moveToFirst()) return true
                }
            } catch (_: Exception) {}
        }
        return if (queried) false else null
    }

    private fun queryHasActiveDownload(context: Context): Boolean? {
        val ids = activeDownloadIds(context) ?: return null
        return ids.isNotEmpty()
    }

    /**
     * Rebuild the minimum notification state from DownloadProvider. This is needed when the
     * provider process is recreated: DownloadService.onCreate clears notifications before an
     * in-memory snapshot from the previous process can exist.
     */
    private fun queryPausedSnapshot(
        context: Context,
        preferredChannel: String? = null,
        targetIds: List<Long> = emptyList(),
    ): DownloadNotifSnapshot? {
        val projection = arrayOf(
            "_id",
            "title",
            "current_bytes",
            "total_bytes",
            "notificationpackage",
        )
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.query(
                    uri,
                    projection,
                    PAUSED_WHERE,
                    null,
                    "lastmod DESC",
                )?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use
                    data class Row(
                        val id: Long,
                        val title: String?,
                        val currentBytes: Long,
                        val totalBytes: Long,
                        val pkg: String?,
                    )
                    val allRows = buildList {
                        do {
                            add(
                                Row(
                                    id = cursor.getLong(0),
                                    title = cursor.getString(1),
                                    currentBytes = cursor.getLong(2),
                                    totalBytes = cursor.getLong(3),
                                    pkg = cursor.getString(4),
                                )
                            )
                        } while (cursor.moveToNext())
                    }
                    val matchingRows = if (targetIds.isNotEmpty()) {
                        allRows.filter { it.id in targetIds }
                    } else {
                        allRows
                    }
                    if (matchingRows.isEmpty()) return@use
                    val primary = matchingRows.first()
                    val count = matchingRows.size
                    val totalBytes = matchingRows.sumOf { it.totalBytes.coerceAtLeast(0L) }
                    val currentBytes = matchingRows.sumOf { it.currentBytes.coerceAtLeast(0L) }
                    val progress = if (totalBytes > 0L) {
                        ((currentBytes * 100L) / totalBytes)
                            .coerceIn(0L, 100L)
                            .toInt()
                    } else {
                        -1
                    }
                    val title = if (count > 1) {
                        aggregateDownloadLabel(context, count)
                    } else {
                        primary.title?.takeIf(String::isNotBlank)
                            ?: downloadFallbackLabel(context).toString()
                    }
                    val resolvedTargets = matchingRows.map { it.id }
                    return DownloadNotifSnapshot(
                        notifId = PAUSED_OVERLAY_ID,
                        notifTag = null,
                        channelId = resolvePausedChannel(context, preferredChannel),
                        fileName = title,
                        progress = progress,
                        downloadId = primary.id,
                        isMultiFile = count > 1,
                        packageName = primary.pkg?.takeIf(String::isNotBlank)
                            ?: context.packageName,
                        downloadIdReliable = true,
                        targetIds = resolvedTargets,
                    )
                }
            } catch (e: Exception) {
                module?.logError("$TAG: rebuild paused snapshot uri=$uri err=${e.brief()}")
            }
        }
        return null
    }

    private fun resolvePausedChannel(context: Context, snapshotChannel: String?): String {
        val nm = providerContext(context).getSystemService(NotificationManager::class.java)
        val existing = buildSet {
            if (!snapshotChannel.isNullOrBlank() && nm?.getNotificationChannel(snapshotChannel) != null) {
                add(snapshotChannel)
            }
            if (nm?.getNotificationChannel("active1") != null) add("active1")
            if (nm?.getNotificationChannel("active") != null) add("active")
        }
        return DownloadNotifPolicy.selectPausedChannel(snapshotChannel, existing)
    }

    fun resolveTaskIcon(extras: Bundle): Icon? {
        if (!showTaskIconEnabled || !extras.getBoolean(EXTRA_HAS_TASK_ICON, false)) return null
        return extractTaskIcon(extras)
    }

    fun isTaskIconEnabled(): Boolean = showTaskIconEnabled

    /**
     * Count only downloads that currently participate in the active aggregate notification.
     * Completed, canceled, deleted and manually paused rows in the task list are intentionally
     * excluded.
     */
    fun activeDownloadCount(context: Context): Int? = activeDownloadIds(context)?.size

    /** Rows of the active downloads, or null when the table cannot be read. */
    fun activeDownloadIds(context: Context): List<Long>? {
        var queried = false
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf("_id"),
                    ACTIVE_WHERE,
                    null,
                    null,
                )?.use { cursor ->
                    queried = true
                    return buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
                }
            } catch (_: Exception) {}
        }
        return if (queried) emptyList() else null
    }

    fun resolveTaskThumbnailUrl(context: Context, ownerPackage: String?): String? {
        if (!showTaskIconEnabled || ownerPackage.isNullOrBlank()) return null
        val selection = "notificationpackage = ? AND status IN (?, ?) AND " +
            "(deleted IS NULL OR deleted != 1)"
        val args = arrayOf(
            ownerPackage,
            STATUS_PENDING.toString(),
            STATUS_RUNNING.toString(),
        )
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf("download_task_thumbnail"),
                    selection,
                    args,
                    null,
                )?.use { cursor ->
                    // Package-only matching is safe only when it identifies exactly one row.
                    // Never fall back to another package or to the most recently updated task.
                    if (cursor.count != 1 || !cursor.moveToFirst()) return@use
                    return cursor.getString(0)?.takeIf(String::isNotBlank)
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun applyTaskIcon(extras: Bundle, icon: Icon?) {
        if (!showTaskIconEnabled || icon == null) {
            extras.remove(Notification.EXTRA_LARGE_ICON)
            extras.remove("android.largeIcon.big")
            extras.remove("miui.appIcon")
            return
        }
        extras.putBoolean(EXTRA_HAS_TASK_ICON, true)
        extras.putParcelable(Notification.EXTRA_LARGE_ICON, icon)
        extras.putParcelable("android.largeIcon.big", icon)
    }

    private fun extractTaskIcon(extras: Bundle): Icon? {
        val keys = listOf(
            Notification.EXTRA_LARGE_ICON,
            "android.largeIcon.big",
            "miui.appIcon",
            "extra_download_icon",
            "download_icon",
            "task_icon",
        )
        for (key in keys) {
            @Suppress("DEPRECATION")
            when (val value = extras.get(key)) {
                is Icon -> return value
                is Bitmap -> return Icon.createWithBitmap(value)
            }
        }
        return null
    }

    fun onDownloadDeleted(context: Context, downloadId: Long, title: String?) {
        val snapshot = pausedOverlaySnapshot ?: return
        if (snapshot.targetIds.isNotEmpty() && downloadId !in snapshot.targetIds) return
        val sameTask = (snapshot.downloadIdReliable && snapshot.downloadId == downloadId) ||
            (!title.isNullOrBlank() && normalizeTitle(snapshot.fileName) == normalizeTitle(title))
        if (!snapshot.isMultiFile && sameTask && snapshot.targetIds.size <= 1) {
            pausedOverlaySnapshot = null
            cancelPausedOverlay(context)
            module?.log { "$TAG: removed paused overlay after UI delete id=$downloadId" }
        } else {
            scheduleReconcile(context, 100L)
        }
    }

    private fun normalizeTitle(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() || it == '.' }

    /**
     * Hook MiuiDownloadManager methods (logging/debugging only).
     */
    fun hookMiuiDownloadManager(module: XposedModule, classLoader: ClassLoader) {
        val candidates = listOf(
            "com.xiaomi.android.app.downloadmanager.MiuiDownloadManager",
            "com.android.providers.downloads.MiuiDownloadManager",
            "miui.app.MiuiDownloadManager"
        )
        for (className in candidates) {
            try {
                val clazz = classLoader.loadClass(className)
                module.log { "$TAG: Found MiuiDownloadManager: $className" }

                val pauseMethod = clazz.getDeclaredMethod("pauseDownload", LongArray::class.java)
                module.safeHook("DownloadInProcessController", pauseMethod).intercept { chain ->
                    val ids = chain.args[0] as? LongArray
                    module.log { "$TAG: pauseDownload called ids=${ids?.toList()}" }
                    chain.proceed()
                }
                module.log { "$TAG: Hooked pauseDownload in $className" }
                break
            } catch (_: Throwable) {}
        }
    }

    // ── PendingIntent factories ───────────────────────────────────────────────

    fun pauseIntent(context: Context, downloadId: Long, notifId: Int = Int.MIN_VALUE, notifTag: String? = null) =
        makeIntent(context, CMD_PAUSE, downloadId, reqCode(downloadId, 0), notifId, notifTag)
    fun resumeIntent(context: Context, downloadId: Long) = makeIntent(context, CMD_RESUME, downloadId, reqCode(downloadId, 1))
    fun cancelIntent(context: Context, downloadId: Long, notifId: Int = Int.MIN_VALUE, notifTag: String? = null) =
        makeIntent(context, CMD_CANCEL, downloadId, reqCode(downloadId, 2), notifId, notifTag)

    fun pauseIdsIntent(context: Context, ids: List<Long>, notifId: Int = Int.MIN_VALUE, notifTag: String? = null) =
        makeIdsIntent(context, CMD_PAUSE, ids, idsReqCode(ids, 0), notifId, notifTag)
    fun resumeIdsIntent(context: Context, ids: List<Long>) = makeIdsIntent(context, CMD_RESUME, ids, idsReqCode(ids, 1))
    fun cancelIdsIntent(context: Context, ids: List<Long>, notifId: Int = Int.MIN_VALUE, notifTag: String? = null) =
        makeIdsIntent(context, CMD_CANCEL, ids, idsReqCode(ids, 2), notifId, notifTag)

    fun pauseAllIntent(context: Context, notifId: Int = Int.MIN_VALUE, notifTag: String? = null) =
        makeIntent(context, CMD_PAUSE, -1L, 9000001, notifId, notifTag)
    fun cancelAllIntent(context: Context, notifId: Int = Int.MIN_VALUE, notifTag: String? = null) =
        makeIntent(context, CMD_CANCEL, -1L, 9000002, notifId, notifTag)
    fun resumeAllIntent(context: Context) = makeIntent(context, CMD_RESUME, -1L, 9000003)

    fun dismissIntent(context: Context, notifId: Int, notifTag: String?): PendingIntent {
        val intent = Intent(ACTION).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_CMD, CMD_DISMISS)
            putExtra(EXTRA_NOTIF_ID, notifId)
            if (notifTag != null) putExtra(EXTRA_NOTIF_TAG, notifTag)
        }
        return PendingIntent.getBroadcast(
            context, notifId + 100000, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun reqCode(id: Long, offset: Int) = ((id and 0xFFFFF) * 3 + offset).toInt()

    private fun idsReqCode(ids: List<Long>, offset: Int) =
        ((ids.hashCode() and 0xFFFFF) * 3 + offset) xor 0x20000000

    private fun makeIntent(
        context: Context,
        cmd: String,
        downloadId: Long,
        requestCode: Int,
        notifId: Int = Int.MIN_VALUE,
        notifTag: String? = null,
    ): PendingIntent {
        val intent = Intent(ACTION).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_CMD, cmd)
            putExtra(EXTRA_ID, downloadId)
            if (notifId != Int.MIN_VALUE) putExtra(EXTRA_NOTIF_ID, notifId)
            if (notifTag != null) putExtra(EXTRA_NOTIF_TAG, notifTag)
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun makeIdsIntent(
        context: Context,
        cmd: String,
        ids: List<Long>,
        requestCode: Int,
        notifId: Int = Int.MIN_VALUE,
        notifTag: String? = null,
    ): PendingIntent {
        val intent = Intent(ACTION).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_CMD, cmd)
            putExtra(EXTRA_ID, ids.firstOrNull() ?: -1L)
            putExtra(EXTRA_IDS, ids.toLongArray())
            if (notifId != Int.MIN_VALUE) putExtra(EXTRA_NOTIF_ID, notifId)
            if (notifTag != null) putExtra(EXTRA_NOTIF_TAG, notifTag)
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ── Control logic ─────────────────────────────────────────────────────────

    // A button of one download must never touch another one, not even when its own row is gone.

    private fun pause(context: Context, downloadId: Long) {
        updateRow(context, downloadId, STATUS_PAUSED_BY_APP, CONTROL_PAUSED)
        cancelDownloadJob(context, downloadId)
        // AOSP DownloadThread may overwrite status with STATUS_WAITING_TO_RETRY (194) on job stop
        // while keeping control=CONTROL_PAUSED; settle it back to STATUS_PAUSED_BY_APP so the
        // provider drops its stale active notification.
        mainHandler.postDelayed({ enforcePausedStatus(context, downloadId) }, 250L)
    }

    private fun enforcePausedStatus(context: Context, downloadId: Long) {
        val state = queryDownloadState(context, downloadId) ?: return
        if (!state.deleted &&
            state.control == CONTROL_PAUSED &&
            state.status != STATUS_PAUSED_BY_APP &&
            state.status in STATUS_PENDING..STATUS_WAITING_MAX
        ) {
            updateRow(context, downloadId, STATUS_PAUSED_BY_APP, CONTROL_PAUSED)
        }
    }

    private fun pauseIds(context: Context, ids: List<Long>) {
        ids.forEach { pause(context, it) }
    }

    private fun resume(context: Context, downloadId: Long) {
        // STATUS_PENDING (190) triggers Helpers.scheduleJob() on Global/AOSP and also works on CN.
        updateRow(context, downloadId, STATUS_PENDING, CONTROL_RUN)
    }

    private fun resumeIds(context: Context, ids: List<Long>) {
        ids.forEach { resume(context, it) }
    }

    private fun updateRow(context: Context, downloadId: Long, status: Int, control: Int): Boolean {
        val values = ContentValues().apply {
            put("status", status)
            put("control", control)
        }
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                val rows = context.contentResolver.update(uri, values, "_id = ?", arrayOf(downloadId.toString()))
                if (rows > 0) return true
            } catch (e: Exception) {
                module?.logError("$TAG: update id=$downloadId status=$status uri=$uri err=${e.brief()}")
            }
        }
        module?.logWarn("$TAG: updateRow updated 0 rows for id=$downloadId status=$status control=$control")
        return false
    }

    private fun cancelDownloadJob(context: Context, downloadId: Long) {
        if (downloadId <= 0L) return
        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            // Only Global/AOSP names its download jobs after the row id. In Xiaomi's Chinese provider the
            // same number could belong to an unrelated job.
            val job = scheduler?.getPendingJob(downloadId.toInt())
            if (job?.service?.className == DOWNLOAD_JOB_SERVICE) scheduler.cancel(job.id)
        }.onFailure { e ->
            module?.logWarn("$TAG: JobScheduler.cancel($downloadId) failed: ${e.brief()}")
        }
    }

    private fun cancel(context: Context, downloadId: Long) {
        try {
            cancelDownloadJob(context, downloadId)
            (context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager)?.remove(downloadId)
        } catch (e: Exception) {
            module?.logError("$TAG: cancel failed: ${e.brief()}")
        }
    }

    private fun cancelIds(context: Context, ids: List<Long>) {
        try {
            ids.forEach { cancelDownloadJob(context, it) }
            if (ids.isNotEmpty()) {
                (context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager)
                    ?.remove(*ids.toLongArray())
            }
        } catch (e: Exception) {
            module?.logError("$TAG: cancelIds failed: ${e.brief()}")
        }
    }

    private fun pauseAll(context: Context) {
        val activeIds = activeDownloadIds(context).orEmpty()
        val values = ContentValues().apply {
            put("status",  STATUS_PAUSED_BY_APP)
            put("control", CONTROL_PAUSED)
        }
        var updated = false
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                val rows = context.contentResolver.update(
                    uri, values,
                    "status = ? OR status = ?",
                    arrayOf(STATUS_RUNNING.toString(), STATUS_PENDING.toString())
                )
                if (rows > 0) {
                    updated = true
                    break
                }
            } catch (e: Exception) {
                module?.logError("$TAG: pauseAll uri=$uri err=${e.brief()}")
            }
        }
        if (!updated) {
            module?.logWarn("$TAG: pauseAll updated 0 rows")
        }
        activeIds.forEach { cancelDownloadJob(context, it) }
    }

    private fun resumeAll(context: Context) {
        val values = ContentValues().apply {
            put("status",  STATUS_PENDING)
            put("control", CONTROL_RUN)
        }
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                val rows = context.contentResolver.update(
                    uri, values, PAUSED_WHERE, null
                )
                if (rows > 0) return
            } catch (e: Exception) {
                module?.logError("$TAG: resumeAll uri=$uri err=${e.brief()}")
            }
        }
        module?.logWarn("$TAG: resumeAll updated 0 rows")
    }

    private fun cancelAll(context: Context) {
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            // Paused downloads only belong to the paused notification, which exists while nothing is active.
            val ids = activeDownloadIds(context).orEmpty().ifEmpty { pausedDownloadIds(context) }
            ids.forEach { cancelDownloadJob(context, it) }
            if (ids.isNotEmpty()) dm?.remove(*ids.toLongArray())
        } catch (e: Exception) {
            module?.logError("$TAG: cancelAll failed: ${e.brief()}")
        }
    }

    private fun pausedDownloadIds(context: Context): List<Long> {
        for (uri in listOf(DOWNLOADS_URI_ALL, DOWNLOADS_URI)) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf("_id"),
                    PAUSED_WHERE,
                    null,
                    null,
                )?.use { cursor ->
                    return buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) }
                }
            } catch (_: Exception) {}
        }
        return emptyList()
    }

    // ── Paused overlay notification ───────────────────────────────────────────

    private fun postPausedOverlay(
        context: Context,
        isAll: Boolean,
        pausedSnapshot: DownloadNotifSnapshot?,
    ) {
        if (!resumeNotificationEnabled) return
        val snap = pausedSnapshot ?: pausedOverlaySnapshot ?: return
        val activeIds = activeDownloadIds(context)
        if (activeIds != null &&
            DownloadNotifPolicy.shouldClearPausedOverlay(snap.targetIds, activeIds)
        ) {
            // A later attempt of schedulePausedOverlay posts it once the row has settled.
            if (pauseSettlesIn() > 0L) return
            pausedOverlaySnapshot = null
            cancelPausedOverlay(context)
            return
        }
        if (pausedOverlaySnapshot == null) return
        if (!isSnapshotStillPaused(context, snap)) {
            if (pauseSettlesIn() > 0L) return
            pausedOverlaySnapshot = null
            cancelPausedOverlay(context)
            return
        }
        val overlaySnap = snap.copy(
            notifId    = PAUSED_OVERLAY_ID,
            notifTag   = null,
            channelId  = resolvePausedChannel(context, snap.channelId),
            isMultiFile = isAll || snap.isMultiFile,
        )
        pausedOverlaySnapshot = overlaySnap
        repostAsPaused(context, overlaySnap)
    }

    private fun schedulePausedOverlay(
        context: Context,
        isAll: Boolean,
        snapshot: DownloadNotifSnapshot?,
        targetIds: List<Long> = emptyList(),
    ) {
        val effectiveTargets = targetIds.ifEmpty {
            snapshot?.targetIds?.takeIf { it.isNotEmpty() }
                ?: snapshot?.downloadId?.takeIf { it > 0L }?.let { listOf(it) }
                ?: emptyList()
        }
        if (snapshot != null) {
            pausedOverlaySnapshot = snapshot.copy(
                notifId = PAUSED_OVERLAY_ID,
                notifTag = null,
                isMultiFile = isAll || effectiveTargets.size > 1,
                targetIds = effectiveTargets,
            )
        }
        val epoch = overlayEpoch
        for (delay in longArrayOf(350L, 1_200L, PAUSE_SETTLE_MS + 200L)) {
            mainHandler.postDelayed(
                {
                    if (epoch == overlayEpoch) try {
                        effectiveTargets.forEach { enforcePausedStatus(context, it) }
                        // Prefer the provider row after pausing. Notification id/tag are group
                        // identifiers in Xiaomi's implementation and are not necessarily download ids.
                        val rebuilt = queryPausedSnapshot(
                            context = context,
                            preferredChannel = snapshot?.channelId,
                            targetIds = effectiveTargets,
                        )
                        val resolved = rebuilt ?: snapshot?.copy(
                            isMultiFile = isAll || effectiveTargets.size > 1,
                            targetIds = effectiveTargets,
                        ) ?: pausedOverlaySnapshot
                        if (resolved != null) {
                            pausedOverlaySnapshot = resolved
                            postPausedOverlay(context, isAll || resolved.isMultiFile, resolved)
                        }
                    } catch (e: Throwable) {
                        module?.logError("$TAG: schedulePausedOverlay failed: ${e.brief()}")
                    }
                },
                delay,
            )
        }
    }

    private fun isSnapshotStillPaused(context: Context, snapshot: DownloadNotifSnapshot): Boolean {
        if (snapshot.targetIds.isNotEmpty()) {
            return snapshot.targetIds.any { id ->
                val state = queryDownloadState(context, id)
                state == null || (!state.deleted && DownloadNotifPolicy.isPaused(state.status, state.control))
            }
        }
        if (snapshot.isMultiFile || !snapshot.downloadIdReliable) {
            return queryHasPausedDownload(context) != false
        }
        val state = queryDownloadState(context, snapshot.downloadId) ?: return true
        return DownloadNotifPolicy.isPaused(state.status, state.control) && !state.deleted
    }

    fun restorePausedOverlayAfterNotificationClear(
        context: Context,
        hadVisibleOverlayBeforeClear: Boolean = false,
    ) {
        val epoch = overlayEpoch
        val knownPaused = pausedOverlaySnapshot
        if (!DownloadNotifPolicy.shouldRestorePausedOverlay(
                hasInProcessSnapshot = knownPaused != null,
                hadVisibleOverlayBeforeClear = hadVisibleOverlayBeforeClear,
                epochMatches = true,
            )
        ) {
            return
        }
        mainHandler.postDelayed(
            {
                if (!resumeNotificationEnabled) return@postDelayed
                val currentPaused = pausedOverlaySnapshot ?: knownPaused
                if (!DownloadNotifPolicy.shouldRestorePausedOverlay(
                        hasInProcessSnapshot = currentPaused != null,
                        hadVisibleOverlayBeforeClear = hadVisibleOverlayBeforeClear,
                        epochMatches = epoch == overlayEpoch,
                    )
                ) {
                    return@postDelayed
                }
                val snapshot = if (currentPaused != null) {
                    queryPausedSnapshot(
                        context = context,
                        preferredChannel = currentPaused.channelId,
                        targetIds = currentPaused.targetIds,
                    ) ?: currentPaused
                } else {
                    queryPausedSnapshot(context)
                } ?: return@postDelayed
                pausedOverlaySnapshot = snapshot
                module?.log { "$TAG: restoring paused overlay after DownloadNotifier.cancelAll " +
                        "downloadId=${snapshot.downloadId} targets=${snapshot.targetIds}" }
                postPausedOverlay(context, snapshot.isMultiFile, snapshot)
            },
            250L,
        )
    }

    private fun repostAsPaused(context: Context, snapshot: DownloadNotifSnapshot) {
        try {
            val channelId = resolvePausedChannel(context, snapshot.channelId)
            val provider = providerContext(context)
            val pausedTitle = pausedStateLabel(provider)
            val extras = Bundle().apply {
                if (snapshot.downloadIdReliable) putLong("extra_download_id", snapshot.downloadId)
                putBoolean("extra_download_is_multi_file", snapshot.isMultiFile)
                putBoolean(EXTRA_PAUSED_OVERLAY, true)
            }
            val notif = Notification.Builder(provider, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .also { builder -> snapshot.taskIcon?.let(builder::setLargeIcon) }
                .addExtras(extras)
                .setProgress(
                    100,
                    snapshot.progress.coerceIn(0, 100),
                    snapshot.progress !in 0..100,
                )
                .setContentTitle(pausedTitle)
                .setContentText(snapshot.fileName)
                .setOngoing(true)
                .setAutoCancel(false)
                .build()

            val resumeIntent = when {
                snapshot.isMultiFile && snapshot.targetIds.isNotEmpty() -> resumeIdsIntent(context, snapshot.targetIds)
                snapshot.isMultiFile -> resumeAllIntent(context)
                else -> resumeIntent(context, snapshot.downloadId)
            }
            val cancelIntent = when {
                snapshot.isMultiFile && snapshot.targetIds.isNotEmpty() -> cancelIdsIntent(context, snapshot.targetIds)
                snapshot.isMultiFile -> cancelAllIntent(context)
                else -> cancelIntent(context, snapshot.downloadId)
            }
            val resumeLabel = resumeActionLabel(provider)
            val cancelLabel = cancelActionLabel(provider)

            notif.actions = arrayOf(
                Notification.Action.Builder(
                    Icon.createWithResource(provider, android.R.drawable.ic_media_play),
                    resumeLabel, resumeIntent
                ).build(),
                Notification.Action.Builder(
                    Icon.createWithResource(provider, android.R.drawable.ic_delete),
                    cancelLabel, cancelIntent
                ).build()
            )

            val nm = provider.getSystemService(NotificationManager::class.java)
            nm?.notify(null, snapshot.notifId, notif)
            module?.log { "$TAG: posted paused overlay id=${snapshot.notifId} " +
                    "channel=$channelId downloadId=${snapshot.downloadId} targets=${snapshot.targetIds}" }
        } catch (e: Exception) {
            module?.logError("$TAG: repostAsPaused failed: ${e.brief()}")
        }
    }

    private fun cancelPausedOverlay(context: Context) {
        try {
            providerContext(context).getSystemService(NotificationManager::class.java)?.cancel(PAUSED_OVERLAY_ID)
        } catch (e: Exception) {
            module?.logError("$TAG: cancelPausedOverlay failed: ${e.brief()}")
        }
    }

    /**
     * On Global/AOSP DownloadProvider, cancelling the JobScheduler job stops DownloadJobService
     * before DownloadNotifier.update() clears the provider's active notification. Cancel that
     * notification explicitly once none of its target rows remain active.
     */
    private fun cancelStaleProviderNotification(
        context: Context,
        notifTag: String?,
        notifId: Int,
        targetIds: List<Long>,
    ) {
        if (notifId == Int.MIN_VALUE || notifId == PAUSED_OVERLAY_ID) return
        val clearIfStale = Runnable {
            val activeIds = activeDownloadIds(context)
            val stillActive = when {
                activeIds == null -> true
                targetIds.isNotEmpty() -> activeIds.any { it in targetIds }
                else -> activeIds.isNotEmpty()
            }
            if (!stillActive) {
                runCatching {
                    providerContext(context).getSystemService(NotificationManager::class.java)?.cancel(notifTag, notifId)
                }
            }
        }
        mainHandler.post(clearIfStale)
        mainHandler.postDelayed(clearIfStale, 300L)
    }
}
