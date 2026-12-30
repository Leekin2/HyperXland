package io.github.leekin2.xhyperisland.xposed.templates

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandRequest
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.IslandTemplate
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.TemplateDispatchResult
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationEngine
import io.github.leekin2.xhyperisland.xposed.template.core.models.NotifData
import io.github.leekin2.xhyperisland.xposed.template.core.models.IslandViewModel
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.toRounded
import io.github.leekin2.xhyperisland.xposed.hook.FocusNotifStatusBarIconHook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.notification.CallIslandPkgHook
import io.github.leekin2.xhyperisland.xposed.message.IslandTime
import io.github.leekin2.xhyperisland.xposed.renderer.RendererContext
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons.ImageTextWithButtonsRenderer
import io.github.leekin2.xhyperisland.xposed.renderer.resolveRenderer

/**
 * 通知超级岛通知构建器。
 * 适用于任意通知，以 bigIslandArea 摘要态展示：
 *  - 左侧：通知图标 + 通知标题
 *  - 右侧：通知正文（无则使用标题）
 *
 * 消息处理（[process]）与渲染（[ImageTextWithButtonsRenderer]/[ImageTextWithButtonsWrapRenderer]）分离。
 */
object NotificationIslandNotification : IslandTemplate {

    private const val TAG = "HyperIsland[NotifIsland]"
    const val TEMPLATE_ID = "notification_island"

    override val id = TEMPLATE_ID
    override val defaultFocusTitleExpr: String = "${'$'}{title}"
    override val defaultFocusContentExpr: String = "${'$'}{subtitle_or_title}"
    override val defaultIslandLeftExpr: String = "${'$'}{title}"
    override val defaultIslandRightExpr: String = "${'$'}{subtitle_or_title}"

    override fun inject(context: Context, extras: Bundle, data: NotifData): TemplateDispatchResult {
        if (data.focusNotif == "off") {
            return injectViaDispatcher(context, data)
        }
        return try {
            val ctx = process(context, data)
            resolveRenderer(data.renderer).render(context, extras, ctx)
            TemplateDispatchResult(shown = true)
        } catch (e: Exception) {
            logError("$TAG: injection error: ${e.brief()}")
            TemplateDispatchResult()
        }
    }

    // ── Dispatcher 路径（focusNotif == "off"）────────────────────────────────

    private fun injectViaDispatcher(context: Context, data: NotifData): TemplateDispatchResult {
        return try {
            val fallbackIcon = Icon.createWithResource(context, android.R.drawable.ic_dialog_info)
            val displayIcon = data.iconFor(data.iconMode) ?: fallbackIcon
            val islandText = FocusCustomizationEngine.resolveIslandText(
                data = data,
                templateId = TEMPLATE_ID,
                defaultLeft = data.title,
                defaultRight = data.subtitle.ifEmpty { data.title },
            )
            val effectiveRenderer = if (data.isCall) ImageTextWithButtonsRenderer.RENDERER_ID else data.renderer
            val renderedExtras = Bundle()
            resolveRenderer(effectiveRenderer).render(context, renderedExtras, process(context, data))
            renderedExtras.putString(IslandDispatchContract.EXTRA_SOURCE_KEY, data.notificationKey)
            if (data.isCall) {
                renderedExtras.putBoolean(CallIslandPkgHook.EXTRA_CALL_PROXY, true)
            }
            if (data.keepUntilRead) {
                renderedExtras.putBoolean(IslandTime.EXTRA_KEEP_UNTIL_READ, true)
            }
            if (data.autoExpand) {
                renderedExtras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND, true)
            }
            if (data.autoExpandMarqueePass) {
                renderedExtras.putBoolean(IslandTime.EXTRA_AUTO_EXPAND_MARQUEE, true)
            }
            if (data.autoExpandCardSecs > 0) {
                renderedExtras.putInt(IslandTime.EXTRA_AUTO_EXPAND_CARD_SECS, data.autoExpandCardSecs)
            }

            val hideFromAod = data.sensitiveCode || data.isCall
            val request = IslandRequest(
                title            = islandText.first,
                content          = islandText.second,
                icon             = displayIcon,
                aodIcon          = if (hideFromAod) null else FocusCustomizationEngine.resolveAodIcon(context, data, round = false),
                notifId          = if (data.isLive || data.keepUntilRead) data.proxyNotifId else IslandDispatchContract.NOTIF_ID,
                timeoutSecs      = data.islandTimeout,
                textStaySecs     = data.textStaySecs,
                keepUntilRead    = data.keepUntilRead,
                expandedTimeSecs = data.expandedTimeSecs,
                autoExpand       = data.autoExpand,
                autoExpandMarqueePass = data.autoExpandMarqueePass,
                autoExpandCardSecs = data.autoExpandCardSecs,
                callProxy        = data.isCall,
                firstFloat       = !data.isRenewal && data.firstFloat == "on",
                enableFloat      = !data.isRenewal && data.enableFloatMode == "on",
                showNotification = false,
                preserveStatusBarSmallIcon = data.statusBarIconMode == "on",
                contentIntent    = data.contentIntent,
                isOngoing        = if (data.isLive) data.isOngoing && !data.liveFinished else false,
                showIslandIcon   = data.showIslandIcon == "on",
                highlightColor   = data.highlightColor,
                showLeftHighlightColor = data.showLeftHighlightColor,
                showRightHighlightColor = data.showRightHighlightColor,
                showLeftNarrowFont = data.showLeftNarrowFont,
                showRightNarrowFont = data.showRightNarrowFont,
                outerGlow        = data.outerGlow,
                islandOuterGlow  = data.islandOuterGlow,
                islandOuterGlowColor = data.islandOuterGlowColor,
                outEffectColor   = data.outEffectColor,
                sourcePackage    = data.pkg,
                sourceChannelId  = data.channelId,
                actions          = data.actions.take(2),
                aodText          = if (hideFromAod) "off" else data.aodText,
                aodTitle         = if (hideFromAod) null else islandText.second.ifEmpty { islandText.first },
                aodCustomizationJson = if (hideFromAod) null else data.aodCustomizationJson,
                updatable        = data.isLive,
                islandEnabled    = data.islandEnabled,
                renderer         = effectiveRenderer,
                notificationExtras = renderedExtras,
                notificationVisibility = Notification.VISIBILITY_SECRET,
                notificationOnlyAlertOnce = data.isLive || data.isRenewal,
                notificationSilent = true,
                cleanupAfterTimeout = (!data.isLive || data.liveFinished) && !data.keepUntilRead,
                takesFront = (!data.isLive || data.liveFinished) && !data.isRenewal,
            )
            val posted = IslandDispatcher.post(context, request)
            val proxyId = if (posted) IslandDispatcher.resolveNotificationId(request) else null
            TemplateDispatchResult(
                shown = posted,
                proxyId = proxyId,
                suppressHeadsUp = posted && data.islandEnabled && data.suppressSourceHeadsUp,
            )
        } catch (e: Exception) {
            logError("$TAG: dispatcher island error: ${e.brief()}")
            TemplateDispatchResult()
        }
    }

    // ── 消息处理 ──────────────────────────────────────────────────────────────

    fun process(context: Context, data: NotifData): RendererContext {
        val fallbackIcon = Icon.createWithResource(context, android.R.drawable.ic_dialog_info)

        val islandSource = data.iconFor(data.iconMode) ?: fallbackIcon
        val islandIcon = islandSource.toRounded(context)

        val focusSource = data.iconFor(null) ?: fallbackIcon
        val focusIcon = if (focusSource === islandSource) islandIcon else focusSource.toRounded(context)

        val showNotification   = data.focusNotif != "off" && data.showNotification != "off"
        val shouldPreserveIcon = showNotification && data.statusBarIconMode == "on"

        val safeProgress = data.progress.coerceIn(0, 100)
        val baseVm = IslandViewModel(
            templateId        = TEMPLATE_ID,
            leftTitle         = data.title,
            rightTitle        = data.code ?: data.subtitle.ifEmpty { data.title },
            focusTitle        = data.title,
            focusContent      = data.cardContent?.takeIf { it.isNotBlank() } ?: data.subtitle.ifEmpty { data.title },
            islandIcon        = islandIcon,
            focusIcon         = focusIcon,
            circularProgress  = if (data.progress in 0..100) safeProgress else null,
            actions           = data.actions,
            updatable         = data.isOngoing || data.isLive,
            showNotification  = showNotification,
            setFocusProxy     = showNotification,
            preserveStatusBarSmallIcon = shouldPreserveIcon,
            firstFloat        = data.firstFloat == "on",
            enableFloat       = data.enableFloatMode == "on",
            timeoutSecs       = data.islandTimeout,
            isOngoing         = data.isOngoing,
            showIslandIcon    = data.showIslandIcon == "on",
            highlightColor    = data.highlightColor,
            showLeftHighlightColor = data.showLeftHighlightColor,
            showRightHighlightColor = data.showRightHighlightColor,
            showLeftNarrowFont = data.showLeftNarrowFont,
            showRightNarrowFont = data.showRightNarrowFont,
            outerGlow = data.outerGlow,
            islandOuterGlow = data.islandOuterGlow,
            islandOuterGlowColor = data.islandOuterGlowColor,
            outEffectColor = data.outEffectColor,
            aodText = if (data.sensitiveCode || data.isCall) "off" else data.aodText,
            aodCustomizationJson = if (data.sensitiveCode || data.isCall) null else data.aodCustomizationJson,
            islandEnabled = data.islandEnabled,
            dismissIsland = data.dismissIsland,
            timerWhen = data.callTimerWhen,
            timerSystemCurrent = data.callTimerSystemCurrent,
            useChatInfoCard = data.isCall,
            appIconPkg = if (data.isCall) data.pkg else null,
            expandedTimeSecs = data.expandedTimeSecs,
            multiLineCard = data.multiLineCard,
        )
        if (data.isCall) {
            return RendererContext(vm = baseVm)
        }
        val applyResult = FocusCustomizationEngine.apply(context, data, baseVm)
        val vm = FocusCustomizationEngine.applyIsland(context, data, applyResult.vm)
        return RendererContext(vm = vm, payload = applyResult.rendererPayload)
    }

}
