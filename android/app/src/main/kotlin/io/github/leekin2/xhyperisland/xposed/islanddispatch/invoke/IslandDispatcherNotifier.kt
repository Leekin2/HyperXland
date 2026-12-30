package io.github.leekin2.xhyperisland.xposed.islanddispatch.invoke

import io.github.leekin2.xhyperisland.xposed.message.ButtonTitle
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.RemoteViews
import io.github.d4viddf.hyperisland_kit.HyperAction
import io.github.d4viddf.hyperisland_kit.HyperIslandNotification
import io.github.d4viddf.hyperisland_kit.HyperPicture
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoLeft
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoRight
import io.github.d4viddf.hyperisland_kit.models.PicInfo
import io.github.d4viddf.hyperisland_kit.models.TextInfo
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.pet.PET_ISLAND_NOTIFICATION_ID
import io.github.leekin2.xhyperisland.utils.getAppIcon
import io.github.leekin2.xhyperisland.xposed.hook.FocusNotifStatusBarIconHook
import io.github.leekin2.xhyperisland.xposed.hook.MarqueeHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.behavior.OpenCardHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.CallIslandPkgHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.OwnIslandGateHook
import io.github.leekin2.xhyperisland.xposed.islanddispatch.core.IslandDispatchState
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandRequest
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.message.IslandTime
import io.github.leekin2.xhyperisland.xposed.renderer.cleanFocusParams
import io.github.leekin2.xhyperisland.xposed.renderer.focusResources
import io.github.leekin2.xhyperisland.xposed.renderer.injectTakesFront
import io.github.leekin2.xhyperisland.xposed.renderer.injectUpdatable
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons.injectExpandedTime
import io.github.leekin2.xhyperisland.xposed.renderer.islandColor
import io.github.leekin2.xhyperisland.xposed.utils.SceneBehavior
import io.github.leekin2.xhyperisland.xposed.utils.boundedForIsland
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.toRounded
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal object IslandDispatcherNotifier {

    private const val EXTRA_OWNER = "hyperisland.owner"
    private const val OWNER_MARKER = "io.github.leekin2.xhyperisland"
    private const val SYSTEM_UI_PKG = "com.android.systemui"
    private const val EFFECT_SRC = "outer_glow"

    /** 可见代发通知的独立 ID 段（0x70000000–0x7FFFFFFF），与岛载体/常驻岛/计数岛等互不重叠。 */
    private const val VISIBLE_NOTIF_ID_BASE = 0x70000000
    private const val VISIBLE_NOTIF_ID_MASK = 0x0fffffff
    private const val MAX_CLEANUP_TIMEOUT_SECS = 3600
    private const val CLEANUP_DELAY_SECS = 2L
    // Longer than OpenCardHook lets an open card outlive its time.
    private const val SYSTEM_TIMEOUT_MARGIN_SECS = 75L

    private val channelLock = Any()
    @Volatile private var channelReady = false

    private val cleanupLock = Any()
    private val cleanupTasks = HashMap<Int, ScheduledFuture<*>>()
    private val cleanupTokens = HashMap<Int, Long>()
    private var nextCleanupToken = 0L
    private val cleanupExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "xHyperIsland-ProxyCleanup").apply { isDaemon = true }
    }
    private val pacer = UpdatePacer(
        now = SystemClock::elapsedRealtime,
        later = { delayMs, block ->
            cleanupExecutor.schedule({ safely(IslandDispatchContract.TAG) { block() } }, delayMs, TimeUnit.MILLISECONDS)
        },
    )

    /**
     * 解析本次代发实际使用的通知 ID。
     *
     * 代发通知承担两种互斥角色，必须分槽位，否则不同来源会互相覆盖：
     *  - **岛载体**（`showNotification = false`，如普通通知模板 focusNotif=off 的仅上岛代发）：
     *    所有来源有意共用 [IslandDispatchContract.NOTIF_ID]，岛只做「最近一条」的内容更新，
     *    这样多条源通知在系统侧只对应一个通知槽，不会互相抢占，也不会残留旧岛。
     *  - **可见焦点通知**（`showNotification = true`，如测试岛预览、Toast 转发保留通知）：
     *    用户能在通知中心看到它，必须独占槽位。若复用岛载体槽位，其它软件来源的仅上岛代发
     *    就会把这条焦点通知整条替换掉（内容、图标、可见性全部被顶掉）。
     *
     * 因此仅当「会产生可见通知」且调用方没有显式指定 notifId 时，才按来源
     * （包名 + 渠道）派生独立 ID：同一来源重复代发仍然落在同一槽位（岛在原地更新），
     * 不同来源之间互不影响。显式指定 ID 的功能（常驻岛、人脸、心率、蓝牙、HA、计数岛等）保持原样。
     *
     * 派生结果是 (包名, 渠道) 的纯函数，App 进程与 SystemUI 进程算出的值一致。
     */
    fun resolveNotificationId(request: IslandRequest): Int = when {
        request.notifId != IslandDispatchContract.NOTIF_ID -> request.notifId
        !request.showNotification -> IslandDispatchContract.NOTIF_ID
        else -> {
            val key = "${request.sourcePackage ?: OWNER_MARKER}\u0000${request.sourceChannelId.orEmpty()}"
            VISIBLE_NOTIF_ID_BASE or (key.hashCode() and VISIBLE_NOTIF_ID_MASK)
        }
    }

    fun post(context: Context, request: IslandRequest): Boolean {
        return try {
            if (shouldEnforceIslandGate(context) && !OwnIslandGateHook.canShowIsland(context)) {
                IslandDispatchState.module?.log {
                    "${IslandDispatchContract.TAG}: skip dispatcher post because island is unavailable"
                }
                return false
            }
            val sceneDecision = SceneBehavior.resolve(
                context = context,
                surface = SceneBehavior.Surface.DISPATCHER,
                sourcePackage = request.sourcePackage.orEmpty(),
                channelId = request.sourceChannelId.orEmpty(),
            )
            if (!request.bypassSceneBehavior && sceneDecision.shouldSuppress) {
                IslandDispatchState.module?.log { "${IslandDispatchContract.TAG}: skip dispatcher post by scene rule" }
                return false
            }

            val nm = context.getSystemService(NotificationManager::class.java) ?: return false
            ensureChannels(context)
            val channelId = if (request.notificationSilent) {
                IslandDispatchContract.SILENT_CHANNEL_ID
            } else {
                IslandDispatchContract.CHANNEL_ID
            }

            request.notificationExtras?.let { extras ->
                postNotificationWithExtras(context, nm, request, extras, channelId)
                return true
            }

            val appIcon = resolveIcon(request.icon, request.sourcePackage, context)
            // 焦点通知可以带自己的图标（Home Assistant 用它放实体解析出来的 MDI 图标）。
            val focusIcon = when {
                request.focusIcon == null -> appIcon
                request.focusIcon === request.icon -> appIcon
                else -> resolveIcon(request.focusIcon, request.sourcePackage, context)
            }
            val focusTitle = request.focusTitle ?: request.title
            val focusContent = request.focusContent ?: request.content
            val islandBuilder = HyperIslandNotification.Builder(
                context,
                "hyper_island_dispatch",
                focusTitle,
            )

            val islandPictures = LinkedHashMap<String, Icon>()
            islandPictures["key_island_icon"] = appIcon
            val leftImage = request.bigIslandLeftImage.takeIf { request.showIslandIcon }?.boundedForIsland(context)
            leftImage?.let { islandPictures["key_big_island_left_image"] = it }
            val rightImage = request.bigIslandRightImage?.boundedForIsland(context)
            rightImage?.let { islandPictures["key_big_island_right_image"] = it }
            request.rightIcon?.boundedForIsland(context)?.let { islandPictures["key_right_island_icon"] = it }
            if (!request.islandOnly) islandPictures["key_focus_icon"] = focusIcon
            // setIconTextInfo() only writes the full key of a picture that the builder already knows.
            islandPictures.forEach { (name, icon) -> islandBuilder.addPicture(HyperPicture(name, icon)) }
            if (!request.islandOnly) {
                islandBuilder.setIconTextInfo(
                    picKey = "key_focus_icon",
                    title = focusTitle,
                    content = focusContent,
                )
            }
            val effectiveFirstFloat = sceneDecision.applyToBoolean(request.firstFloat)
            val effectiveEnableFloat = sceneDecision.applyToBoolean(request.enableFloat)

            islandBuilder.setIslandFirstFloat(effectiveFirstFloat)
            islandBuilder.setEnableFloat(effectiveEnableFloat)
            islandBuilder.setShowNotification(request.showNotification)
            islandBuilder.setIslandConfig(
                timeout = request.timeoutSecs,
                dismissible = request.dismissIsland,
                highlightColor = request.highlightColor,
            )

            // 小岛 + 大岛（islandEnabled=false 时不构建，param_island 自然不存在）
            if (request.islandEnabled) {
                islandBuilder.setSmallIsland("key_island_icon")
                val bigIslandLeft = if (request.showIslandIcon) {
                    ImageTextInfoLeft(
                        type = 1,
                        // Type 4 measures the drawable by aspect ratio instead of forcing a square.
                        picInfo = if (leftImage != null) {
                            PicInfo(type = 4, pic = "key_big_island_left_image")
                        } else {
                            PicInfo(type = 1, pic = "key_island_icon")
                        },
                        textInfo = TextInfo(
                            title = request.title,
                            narrowFont = request.showLeftNarrowFont,
                            showHighlightColor = request.showLeftHighlightColor,
                        ).takeUnless { request.notifId == PET_ISLAND_NOTIFICATION_ID && request.title.isBlank() },
                    )
                } else {
                    ImageTextInfoLeft(
                        type = 1,
                        textInfo = TextInfo(
                            title = request.title,
                            narrowFont = request.showLeftNarrowFont,
                            showHighlightColor = request.showLeftHighlightColor,
                        ),
                    )
                }
                val rightText = TextInfo(
                    title = request.content,
                    narrowFont = request.showRightNarrowFont,
                    showHighlightColor = request.showRightHighlightColor,
                )
                val bigIslandRight = when {
                    rightImage != null -> ImageTextInfoRight(
                        // The type 2 holder supports text and a picture on the right.
                        type = 2,
                        picInfo = PicInfo(type = 4, pic = "key_big_island_right_image"),
                        textInfo = rightText.takeUnless { request.content.isBlank() },
                    )
                    request.rightIcon != null -> ImageTextInfoRight(
                        type = 3,
                        picInfo = PicInfo(type = 1, pic = "key_right_island_icon"),
                    )
                    else -> ImageTextInfoRight(type = 2, textInfo = rightText)
                }
                islandBuilder.setBigIslandInfo(
                    left = bigIslandLeft,
                    right = bigIslandRight,
                )
            }

            val hyperActions = request.actions.take(2).mapIndexed { index, action ->
                HyperAction(
                    key = "action_dispatcher_$index",
                    title = action.title?.toString() ?: "",
                    pendingIntent = action.actionIntent,
                    actionIntentType = 2,
                )
            }
            if (hyperActions.isNotEmpty()) {
                islandBuilder.setTextButtons(*hyperActions.toTypedArray())
            }

            val customMode = request.focusRemoteViews != null ||
                    request.focusNightRemoteViews != null ||
                    request.focusIslandExpandRemoteViews != null
            val notificationExtras = if (customMode) {
                val mainRemoteViews = request.focusRemoteViews
                    ?: createFocusTextRemoteViews(focusTitle, focusContent)
                islandBuilder
                    .setTickerIcon(focusIcon)
                    .setCustomRemoteView(mainRemoteViews)
                if (request.islandEnabled) {
                    islandBuilder.setCustomTinyRemoteView(
                        createIslandTinyTextRemoteViews(request.title, request.content, leftImage, rightImage),
                    )
                    request.focusIslandExpandRemoteViews?.let {
                        islandBuilder.setCustomIslandExpandRemoteView(it)
                    }
                }
                islandBuilder.buildCustomExtras().apply {
                    request.focusNightRemoteViews?.let {
                        putParcelable("miui.focus.rvNight", it)
                    }
                    request.focusAodRemoteViews?.let {
                        putParcelable("miui.focus.rvAod", it)
                    }
                    request.focusFullAodRemoteViews?.let {
                        putParcelable("miui.focus.rv.fullAod", it)
                    }
                }
            } else {
                focusResources(context, islandPictures, hyperActions)
            }
            val aodIconKey = "miui.focus.pic_aod"
            val pictures = notificationExtras.getBundle("miui.focus.pics") ?: Bundle()
            val aodIcon = when {
                request.aodIcon == null -> focusIcon
                request.aodIcon === request.icon -> appIcon
                request.aodIcon === request.focusIcon -> focusIcon
                else -> request.aodIcon.toRounded(context)
            }.boundedForIsland(context)
            pictures.putParcelable(aodIconKey, aodIcon)
            notificationExtras.putBundle("miui.focus.pics", pictures)
            val publicVersion = Notification.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(resolveChannelName(context, silent = false))
                .setContentText("")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setLocalOnly(true)
                .build()

            val visibility = if (request.showNotification) {
                Notification.VISIBILITY_PRIVATE
            } else {
                Notification.VISIBILITY_SECRET
            }

            val notif = Notification.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(focusTitle)
                .setContentText(focusContent)
                .setVisibility(visibility)
                .setPublicVersion(publicVersion)
                .setLocalOnly(true)
                .setAutoCancel(!request.isOngoing)
                .setOnlyAlertOnce(request.notificationOnlyAlertOnce)
                .applySystemTimeout(request)
                .apply {
                    if (request.isOngoing) setOngoing(true)
                    request.contentIntent?.let { setContentIntent(it) }
                }
                .build()

            notif.extras.putAll(notificationExtras)
            if (!customMode) flattenActionsToExtras(notificationExtras, notif.extras)

            val updatable = request.updatable || request.isOngoing
            if (customMode) {
                notif.extras.getString("miui.focus.param.custom")?.let {
                    notif.extras.putString("miui.focus.param.custom", injectUpdatable(it, updatable))
                }
            } else {
                val jsonParam = islandBuilder.buildJsonParam()
                    .let { fixTextButtonJson(it) }
                    .let {
                        injectIslandAppearance(
                            jsonParam = it,
                            highlightColor = request.highlightColor,
                            outerGlow = request.outerGlow,
                            islandOuterGlow = request.islandOuterGlow,
                            islandOuterGlowColor = request.islandOuterGlowColor,
                            outEffectColor = request.outEffectColor,
                            dismissIsland = request.dismissIsland,
                            aodTitle = request.aodTitle ?: request.content.ifEmpty { request.title },
                            aodPicKey = aodIconKey,
                            islandEnabled = request.islandEnabled,
                        )
                    }
                    .let { injectUpdatable(it, updatable) }
                    .let { json ->
                        val expandedSecs = request.expandedTimeSecs
                        if (request.islandEnabled && expandedSecs != null) injectExpandedTime(json, expandedSecs) else json
                    }
                notif.extras.putString("miui.focus.param", jsonParam)
                if (request.rightIcon != null) {
                    val timeout = runCatching {
                        org.json.JSONObject(jsonParam)
                            .optJSONObject("param_v2")
                            ?.optJSONObject("param_island")
                            ?.opt("islandTimeout")
                    }.getOrNull()
                    IslandDispatchState.module?.log { "count-trace dispatcher timeout=${request.timeoutSecs} jsonIslandTimeout=$timeout islandEnabled=${request.islandEnabled}" }
                }
            }
            request.sourcePackage?.let { notif.extras.putString("hyperisland_source_pkg", it) }
            request.sourceChannelId?.let {
                notif.extras.putString("hyperisland_source_channel", it)
            }
            islandColor(request.outEffectColor)?.let {
                notif.extras.putString("hyperisland_focus_out_effect_color", it)
            }
            islandColor(request.islandOuterGlowColor)?.let {
                notif.extras.putString("hyperisland_island_outer_glow_color", it)
            }
            notif.extras.putString(EXTRA_OWNER, OWNER_MARKER)
            if (request.textStaySecs > 0) {
                notif.extras.putInt(IslandTime.EXTRA_TEXT_STAY_SECS, request.textStaySecs)
            } else {
                notif.extras.remove(IslandTime.EXTRA_TEXT_STAY_SECS)
            }
            if (request.keepUntilRead) {
                notif.extras.putBoolean(IslandTime.EXTRA_KEEP_UNTIL_READ, true)
            } else {
                notif.extras.remove(IslandTime.EXTRA_KEEP_UNTIL_READ)
            }
            if (request.autoExpand) {
                notif.extras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND, true)
            } else {
                notif.extras.remove(IslandTime.EXTRA_AUTO_EXPAND)
            }
            if (request.autoExpandMarqueePass) {
                notif.extras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE, true)
            } else {
                notif.extras.remove(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE)
            }
            if (request.autoExpandCardSecs > 0) {
                notif.extras.putInt(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS, request.autoExpandCardSecs)
            } else {
                notif.extras.remove(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS)
            }
            if (request.callProxy) {
                notif.extras.putBoolean(CallIslandPkgHook.EXTRA_CALL_PROXY, true)
            } else {
                notif.extras.remove(CallIslandPkgHook.EXTRA_CALL_PROXY)
            }
            if (request.islandEnabled && request.islandOuterGlow) {
                notif.extras.putString("miui.bigIsland.effect.src", EFFECT_SRC)
            } else {
                notif.extras.remove("miui.bigIsland.effect.src")
            }
            if (request.outerGlow) {
                notif.extras.putString("miui.effect.src", EFFECT_SRC)
            } else {
                notif.extras.remove("miui.effect.src")
            }

            if (request.showNotification) {
                notif.extras.putBoolean("hyperisland_focus_proxy", true)
            }
            val shouldPreserveStatusBarSmallIcon =
                request.showNotification && request.preserveStatusBarSmallIcon
            if (shouldPreserveStatusBarSmallIcon) {
                notif.extras.putBoolean("hyperisland_preserve_status_bar_small_icon", true)
                FocusNotifStatusBarIconHook.markDirectProxyPosted(request.timeoutSecs)
            }
            val notificationId = resolveNotificationId(request)
            IslandDispatchState.module?.log { "${IslandDispatchContract.TAG}: preserve marker=$shouldPreserveStatusBarSmallIcon | notifId=$notificationId | showNotification=${request.showNotification}" }

            if (request.clearBeforePost) remove(nm, notificationId)
            notif.extras.cleanFocusParams()
            pacer.post(notificationId) { nm.notify(notificationId, notif) }
            scheduleCleanupIfNeeded(context, notificationId, request)
            IslandDispatchState.module?.log { "count-trace nm.notify id=$notificationId updatable=${request.updatable} islandOnly=${request.islandOnly} titleLen=${request.title.length} contentLen=${request.content.length}" }
            request.sourcePackage?.let { pkg ->
                MarqueeHook.markDirectProxyPosted(pkg, request.sourceChannelId ?: "toast")
            }
            true
        } catch (e: Exception) {
            IslandDispatchState.module?.logError("${IslandDispatchContract.TAG}: post error: ${e.brief()}")
            false
        }
    }

    private fun shouldEnforceIslandGate(context: Context): Boolean =
        OwnIslandGateHook.initialized || context.packageName == SYSTEM_UI_PKG

    fun cancel(context: Context, notifId: Int) {
        try {
            cancelPendingCleanup(notifId)
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            remove(nm, notifId)
            IslandDispatchState.module?.log { "${IslandDispatchContract.TAG}: cancel notifId=$notifId" }
        } catch (e: Exception) {
            IslandDispatchState.module?.logError("${IslandDispatchContract.TAG}: cancel error: ${e.brief()}")
        }
    }

    private fun remove(nm: NotificationManager, notifId: Int) {
        pacer.forget(notifId)
        nm.cancel(notifId)
    }

    fun postStamp(notifId: Int): Long? = synchronized(cleanupLock) { cleanupTokens[notifId] }

    private fun cleansUpItself(request: IslandRequest): Boolean =
        request.cleanupAfterTimeout && request.timeoutSecs <= MAX_CLEANUP_TIMEOUT_SECS

    /** Our own cleanup is lost when System UI restarts; then Android removes the notification instead. */
    private fun Notification.Builder.applySystemTimeout(request: IslandRequest): Notification.Builder {
        if (cleansUpItself(request)) {
            setTimeoutAfter((request.timeoutSecs.coerceAtLeast(0) + SYSTEM_TIMEOUT_MARGIN_SECS) * 1000L)
        }
        return this
    }

    private fun scheduleCleanupIfNeeded(
        context: Context,
        notifId: Int,
        request: IslandRequest,
    ) {
        val appCtx = context.applicationContext ?: context
        synchronized(cleanupLock) {
            cleanupTasks.remove(notifId)?.cancel(false)
            val token = ++nextCleanupToken
            cleanupTokens[notifId] = token
            if (!cleansUpItself(request)) return
            scheduleCleanup(appCtx, notifId, token, request.timeoutSecs.coerceAtLeast(0) + CLEANUP_DELAY_SECS)
        }
    }

    /** Call with [cleanupLock] held. */
    private fun scheduleCleanup(context: Context, notifId: Int, token: Long, delaySecs: Long) {
        cleanupTasks[notifId] = cleanupExecutor.schedule({
            val stillCurrent = synchronized(cleanupLock) {
                when {
                    cleanupTokens[notifId] != token -> false
                    OpenCardHook.isHeld(notifId) -> {
                        scheduleCleanup(context, notifId, token, CLEANUP_DELAY_SECS)
                        false
                    }
                    else -> {
                        cleanupTasks.remove(notifId)
                        cleanupTokens.remove(notifId)
                        true
                    }
                }
            }
            if (stillCurrent) {
                runCatching {
                    val nm = context.getSystemService(NotificationManager::class.java)
                    if (nm != null) remove(nm, notifId)
                }
            }
        }, delaySecs, TimeUnit.SECONDS)
    }

    private fun cancelPendingCleanup(notifId: Int) {
        synchronized(cleanupLock) {
            cleanupTasks.remove(notifId)?.cancel(false)
            cleanupTokens.remove(notifId)
        }
    }

    private fun resolveChannelName(context: Context, silent: Boolean): String {
        val resId = if (silent) {
            R.string.dispatcher_channel_silent_name
        } else {
            R.string.dispatcher_channel_name
        }
        val fallback = if (silent) {
            IslandDispatchContract.SILENT_CHANNEL_NAME
        } else {
            IslandDispatchContract.CHANNEL_NAME
        }
        return runCatching { context.moduleContext().getString(resId) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: fallback
    }

    private fun postNotificationWithExtras(
        context: Context,
        nm: NotificationManager,
        request: IslandRequest,
        extras: Bundle,
        channelId: String,
    ) {
        val notif = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(request.title)
            .setContentText(request.content)
            .setVisibility(request.notificationVisibility)
            .setLocalOnly(true)
            .setOnlyAlertOnce(request.notificationOnlyAlertOnce)
            .setOngoing(request.isOngoing)
            .applySystemTimeout(request)
            .apply {
                request.contentIntent?.let { setContentIntent(it) }
                if (request.notificationSilent) {
                    setSound(null)
                    setVibrate(null)
                    setDefaults(0)
                }
            }
            .build()
        notif.extras.putAll(extras)
        if (request.takesFront) {
            notif.extras.getString("miui.focus.param")?.let {
                notif.extras.putString("miui.focus.param", injectTakesFront(it))
            }
        }
        notif.extras.putString(EXTRA_OWNER, OWNER_MARKER)
        if (request.textStaySecs > 0) {
            notif.extras.putInt(IslandTime.EXTRA_TEXT_STAY_SECS, request.textStaySecs)
        } else {
            notif.extras.remove(IslandTime.EXTRA_TEXT_STAY_SECS)
        }
        if (request.keepUntilRead) {
            notif.extras.putBoolean(IslandTime.EXTRA_KEEP_UNTIL_READ, true)
        } else {
            notif.extras.remove(IslandTime.EXTRA_KEEP_UNTIL_READ)
        }
        if (request.autoExpand) {
            notif.extras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND, true)
        } else {
            notif.extras.remove(IslandTime.EXTRA_AUTO_EXPAND)
        }
        if (request.autoExpandMarqueePass) {
            notif.extras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE, true)
        } else {
            notif.extras.remove(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE)
        }
        if (request.autoExpandCardSecs > 0) {
            notif.extras.putInt(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS, request.autoExpandCardSecs)
        } else {
            notif.extras.remove(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS)
        }
        if (request.callProxy) {
            notif.extras.putBoolean(CallIslandPkgHook.EXTRA_CALL_PROXY, true)
        } else {
            notif.extras.remove(CallIslandPkgHook.EXTRA_CALL_PROXY)
        }
        request.sourcePackage?.let { notif.extras.putString("hyperisland_source_pkg", it) }
        request.sourceChannelId?.let {
            notif.extras.putString("hyperisland_source_channel", it)
        }
        islandColor(request.outEffectColor)?.let {
            notif.extras.putString("hyperisland_focus_out_effect_color", it)
        }
        islandColor(request.islandOuterGlowColor)?.let {
            notif.extras.putString("hyperisland_island_outer_glow_color", it)
        }
        if (request.islandEnabled && request.islandOuterGlow) {
            notif.extras.putString("miui.bigIsland.effect.src", EFFECT_SRC)
        }
        if (request.outerGlow) {
            notif.extras.putString("miui.effect.src", EFFECT_SRC)
        }
        val notificationId = resolveNotificationId(request)
        if (request.clearBeforePost) remove(nm, notificationId)
        notif.extras.cleanFocusParams()
        pacer.post(notificationId) { nm.notify(notificationId, notif) }
        scheduleCleanupIfNeeded(context, notificationId, request)
        IslandDispatchState.module?.log { "${IslandDispatchContract.TAG}: posted custom extras notifId=$notificationId" }
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (channelReady) return
        synchronized(channelLock) {
            if (channelReady) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val channelName = resolveChannelName(context, silent = false)
            val silentChannelName = resolveChannelName(context, silent = true)
            val existing = nm.getNotificationChannel(IslandDispatchContract.CHANNEL_ID)
            if (existing != null) {
                existing.name = channelName
                existing.setShowBadge(false)
                existing.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                nm.createNotificationChannel(existing)
            } else {
                nm.createNotificationChannel(
                    NotificationChannel(
                        IslandDispatchContract.CHANNEL_ID,
                        channelName,
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        setShowBadge(false)
                        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    },
                )
            }
            val silentChannel = nm.getNotificationChannel(IslandDispatchContract.SILENT_CHANNEL_ID)
            if (silentChannel != null) {
                silentChannel.name = silentChannelName
                silentChannel.setShowBadge(false)
                silentChannel.lockscreenVisibility = Notification.VISIBILITY_SECRET
                nm.createNotificationChannel(silentChannel)
            } else {
                nm.createNotificationChannel(
                    NotificationChannel(
                        IslandDispatchContract.SILENT_CHANNEL_ID,
                        silentChannelName,
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        setShowBadge(false)
                        lockscreenVisibility = Notification.VISIBILITY_SECRET
                        setSound(null, null)
                        enableVibration(false)
                        vibrationPattern = null
                    },
                )
            }
            channelReady = true
        }
    }

    private fun resolveIcon(icon: Icon?, sourcePackage: String?, context: Context): Icon {
        if (icon != null) return icon.toRounded(context)
        val owner = sourcePackage?.takeIf { it.isNotBlank() } ?: OWNER_MARKER
        return try {
            context.packageManager.getAppIcon(owner)
                ?.toRounded(context)
                ?: fallbackIcon(context)
        } catch (_: Exception) {
            fallbackIcon(context)
        }
    }

    private fun fallbackIcon(context: Context): Icon =
        Icon.createWithResource(context, android.R.drawable.sym_def_app_icon).toRounded(context)

    private fun injectIslandAppearance(
        jsonParam: String,
        highlightColor: String?,
        outerGlow: Boolean,
        islandOuterGlow: Boolean,
        islandOuterGlowColor: String?,
        outEffectColor: String?,
        dismissIsland: Boolean,
        aodTitle: String?,
        aodPicKey: String?,
        islandEnabled: Boolean = true,
    ): String {
        if (highlightColor == null && !outerGlow && !islandOuterGlow && islandOuterGlowColor.isNullOrBlank() && outEffectColor.isNullOrBlank() && !dismissIsland && aodTitle.isNullOrBlank() && aodPicKey.isNullOrBlank()) {
            return jsonParam
        }
        return try {
            val json = org.json.JSONObject(jsonParam)
            val pv2 = json.optJSONObject("param_v2") ?: return jsonParam
            // islandEnabled=false 时不写 param_island 任何字段
            if (islandEnabled) {
                val paramIsland = pv2.optJSONObject("param_island") ?: org.json.JSONObject()
                highlightColor?.let { paramIsland.put("highlightColor", it) }
                if (dismissIsland) paramIsland.put("dismissIsland", true)
                if (!islandOuterGlowColor.isNullOrBlank()) paramIsland.put("outEffectColor", islandOuterGlowColor)
                if (islandOuterGlow) paramIsland.put("outEffectSrc", "outer_glow")
                pv2.put("param_island", paramIsland)
            }
            if (outerGlow) pv2.put("outEffectSrc", "outer_glow")
            if (!outEffectColor.isNullOrBlank()) pv2.put("outEffectColor", outEffectColor)
            if (!aodTitle.isNullOrBlank()) pv2.put("aodTitle", aodTitle)
            if (!aodPicKey.isNullOrBlank()) pv2.put("aodPic", aodPicKey)
            json.toString()
        } catch (_: Exception) {
            jsonParam
        }
    }

    private fun fixTextButtonJson(jsonParam: String): String {
        return try {
            val json = org.json.JSONObject(jsonParam)
            val pv2 = json.optJSONObject("param_v2") ?: return jsonParam
            val btns = pv2.optJSONArray("textButton")
            if (btns != null) {
                for (i in 0 until btns.length()) {
                    val btn = btns.getJSONObject(i)
                    val key = btn.optString("actionIntent").takeIf { it.isNotEmpty() } ?: continue
                    btn.put("action", key)
                    btn.put("actionTitle", ButtonTitle.html(btn.optString("actionTitle"), btns.length()))
                    btn.remove("actionIntent")
                    btn.remove("actionIntentType")
                }
            }
            json.toString()
        } catch (_: Exception) {
            jsonParam
        }
    }

    private fun flattenActionsToExtras(resourceBundle: Bundle, extras: Bundle) {
        val nested = resourceBundle.getBundle("miui.focus.actions") ?: return
        for (key in nested.keySet()) {
            val action: Notification.Action? =
                if (Build.VERSION.SDK_INT >= 33) {
                    nested.getParcelable(key, Notification.Action::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    nested.getParcelable(key)
                }
            if (action != null) extras.putParcelable(key, action)
        }
    }

    private fun createFocusTextRemoteViews(title: String, content: String): RemoteViews =
        RemoteViews(OWNER_MARKER, R.layout.focus_notification_text_fallback).apply {
            setTextViewText(R.id.focus_fallback_title, title)
            setTextViewText(R.id.focus_fallback_content, content)
            setViewVisibility(
                R.id.focus_fallback_content,
                if (content.isBlank()) android.view.View.GONE else android.view.View.VISIBLE,
            )
        }

    private fun createIslandTinyTextRemoteViews(
        title: String,
        content: String,
        leftImage: Icon?,
        rightImage: Icon?,
    ): RemoteViews =
        RemoteViews(OWNER_MARKER, R.layout.focus_island_tiny_text).apply {
            setTextViewText(R.id.focus_tiny_left, title)
            setTextViewText(R.id.focus_tiny_right, content)
            setImageViewIcon(R.id.focus_tiny_left_image, leftImage)
            setViewVisibility(
                R.id.focus_tiny_left_image,
                if (leftImage != null) android.view.View.VISIBLE else android.view.View.GONE,
            )
            setImageViewIcon(R.id.focus_tiny_right_image, rightImage)
            setViewVisibility(
                R.id.focus_tiny_right_image,
                if (rightImage != null) android.view.View.VISIBLE else android.view.View.GONE,
            )
            setViewVisibility(
                R.id.focus_tiny_left,
                if ((leftImage != null || rightImage != null) && title.isBlank()) {
                    android.view.View.GONE
                } else {
                    android.view.View.VISIBLE
                },
            )
            setViewVisibility(
                R.id.focus_tiny_right,
                if (content.isBlank()) android.view.View.GONE else android.view.View.VISIBLE,
            )
        }
}
