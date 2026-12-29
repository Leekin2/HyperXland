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
import io.github.leekin2.xhyperisland.xposed.renderer.RendererContext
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
            val renderedExtras = Bundle()
            resolveRenderer(data.renderer).render(context, renderedExtras, process(context, data))
            renderedExtras.putString(IslandDispatchContract.EXTRA_SOURCE_KEY, data.notificationKey)

            val request = IslandRequest(
                title            = islandText.first,
                content          = islandText.second,
                icon             = displayIcon,
                aodIcon          = FocusCustomizationEngine.resolveAodIcon(context, data, round = false),
                notifId          = if (data.isLive) data.proxyNotifId else IslandDispatchContract.NOTIF_ID,
                timeoutSecs      = data.islandTimeout,
                textStaySecs     = data.textStaySecs,
                firstFloat       = data.firstFloat == "on",
                enableFloat      = data.enableFloatMode == "on",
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
                aodText          = if (data.sensitiveCode) "off" else data.aodText,
                aodTitle         = if (data.sensitiveCode) null else islandText.second.ifEmpty { islandText.first },
                aodCustomizationJson = if (data.sensitiveCode) null else data.aodCustomizationJson,
                updatable        = data.isLive,
                islandEnabled    = data.islandEnabled,
                renderer         = data.renderer,
                notificationExtras = renderedExtras,
                notificationVisibility = Notification.VISIBILITY_SECRET,
                notificationOnlyAlertOnce = data.isLive,
                notificationSilent = true,
                cleanupAfterTimeout = !data.isLive || data.liveFinished,
                takesFront = !data.isLive || data.liveFinished,
            )
            val posted = IslandDispatcher.post(context, request)
            val proxyId = if (posted) IslandDispatcher.resolveNotificationId(request) else null
            TemplateDispatchResult(
                shown = posted,
                proxyId = proxyId,
                suppressHeadsUp = posted && data.islandEnabled,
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
            aodText = if (data.sensitiveCode) "off" else data.aodText,
            aodCustomizationJson = if (data.sensitiveCode) null else data.aodCustomizationJson,
            islandEnabled = data.islandEnabled,
            dismissIsland = data.dismissIsland,
        )
        val applyResult = FocusCustomizationEngine.apply(context, data, baseVm)
        val vm = FocusCustomizationEngine.applyIsland(context, data, applyResult.vm)
        return RendererContext(vm = vm, payload = applyResult.rendererPayload)
    }

}
