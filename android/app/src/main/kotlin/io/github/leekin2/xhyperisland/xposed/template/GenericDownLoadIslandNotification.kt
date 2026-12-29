package io.github.leekin2.xhyperisland.xposed.templates

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.data.ConfigStorageSchema
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandRequest
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.IslandTemplate
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.TemplateDispatchResult
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.TemplatePlaceholder
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationEngine
import io.github.leekin2.xhyperisland.xposed.template.core.models.NotifData
import io.github.leekin2.xhyperisland.xposed.template.core.models.IslandViewModel
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.toRounded
import io.github.leekin2.xhyperisland.xposed.utils.moduleContext
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.message.ProgressState
import io.github.leekin2.xhyperisland.xposed.message.ProgressWords
import io.github.leekin2.xhyperisland.xposed.renderer.RendererContext
import io.github.leekin2.xhyperisland.xposed.renderer.resolveRenderer

/**
 * 通用进度条灵动岛通知构建器。
 * 适用于任意含进度条的通知，按钮直接取自原通知（最多 2 个）。
 *
 * 消息处理（[process]）与渲染（[ImageTextWithButtonsRenderer]/[ImageTextWithButtonsWrapRenderer]）分离。
 */
object GenericDownloadIslandNotification : IslandTemplate {

    private const val TAG = "HyperIsland[DownloadIsland]"
    const val TEMPLATE_ID = "generic_progress"

    override val id = TEMPLATE_ID
    override val focusExpressionPlaceholders: List<TemplatePlaceholder> = listOf(
        TemplatePlaceholder("progress_text"),
    )
    override val islandExpressionPlaceholders: List<TemplatePlaceholder> = listOf(
        TemplatePlaceholder("progress_text"),
    )
    override val defaultFocusTitleExpr: String = "${'$'}{title}"
    override val defaultFocusContentExpr: String = "${'$'}{subtitle_or_title}"
    override val defaultIslandLeftExpr: String = "${'$'}{state_label}"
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

    private fun injectViaDispatcher(context: Context, data: NotifData): TemplateDispatchResult {
        return try {
            val ctx = process(context, data)
            val renderedExtras = Bundle()
            resolveRenderer(data.renderer).render(context, renderedExtras, ctx)
            renderedExtras.putString(IslandDispatchContract.EXTRA_SOURCE_KEY, data.notificationKey)
            val request = IslandRequest(
                title            = ctx.vm.leftTitle,
                content          = ctx.vm.rightTitle,
                icon             = ctx.vm.islandIcon,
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
                aodText          = data.aodText,
                aodTitle         = ctx.vm.rightTitle.ifEmpty { ctx.vm.leftTitle },
                aodCustomizationJson = data.aodCustomizationJson,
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
            logError("$TAG: dispatcher error: ${e.brief()}")
            TemplateDispatchResult()
        }
    }

    // ── Message processing ────────────────────────────────────────────────────

    private fun isStatusNoise(text: String): Boolean = ProgressWords.isStatusNoise(text)

    internal fun pickContent(title: String, subtitle: String): String {
        val trimmedTitle = title.trim()
        val strippedTitle = ProgressWords.stripTransferAffixes(trimmedTitle)
        val fileNameFromTitle = strippedTitle.takeIf {
            it.isNotEmpty() && it != trimmedTitle && !isStatusNoise(it)
        }
        if (fileNameFromTitle != null) {
            return if (subtitle.isNotEmpty() && subtitle.any(Char::isDigit)) {
                subtitle
            } else {
                fileNameFromTitle
            }
        }
        val subClean   = subtitle.isNotEmpty() && !isStatusNoise(subtitle)
        val titleClean = title.isNotEmpty()    && !isStatusNoise(title)
        return when {
            subClean              -> subtitle
            titleClean            -> title
            subtitle.isNotEmpty() -> subtitle
            else                  -> strippedTitle
        }
    }

    fun process(context: Context, data: NotifData): RendererContext {
        // Inspect title and subtitle separately so a filename and a status never form a false phrase.
        val titleState = ProgressWords.detect(data.title)
        val subtitleState = ProgressWords.detect(data.subtitle)
        val states = listOfNotNull(titleState, subtitleState)

        val isFailed = ProgressState.FAILED in states
        val isPaused = !isFailed && ProgressState.PAUSED in states
        val isWaiting = !isFailed && !isPaused && ProgressState.WAITING in states
        val isComplete = !isFailed && !isPaused && !isWaiting && (
            data.progress >= 100 ||
            ProgressState.COMPLETE in states ||
            data.liveFinished
        )
        val isUploading = !isFailed && !isPaused && !isWaiting && !isComplete &&
            ProgressState.UPLOADING in states
        val hasValidProgress   = data.progress in 0..100
        // Global download managers write only the file name; without a percentage nothing else says what it is.
        val isUnsizedDownload = states.isEmpty() && !hasValidProgress && data.isOngoing &&
            data.pkg == ConfigStorageSchema.DOWNLOADS_PACKAGE
        val isDownloading = !isFailed && !isPaused && !isWaiting && !isComplete && !isUploading &&
            (ProgressState.DOWNLOADING in states || isUnsizedDownload)

        val safeProgress       = data.progress.coerceIn(0, 100)
        val shouldShowProgress = !isFailed && !isComplete && !isWaiting && !isPaused && hasValidProgress

        val mc = context.moduleContext()
        val stateLabel = when {
            isFailed         -> mc.getString(R.string.island_state_failed)
            isPaused         -> mc.getString(R.string.island_state_paused)
            isWaiting        -> mc.getString(R.string.island_state_waiting)
            isComplete       -> mc.getString(R.string.island_state_complete)
            isUploading      -> mc.getString(R.string.island_state_uploading)
            isDownloading    -> mc.getString(R.string.island_state_downloading)
            hasValidProgress -> mc.getString(R.string.island_progress_percent, safeProgress)
            else             -> data.title
        }

        val tintColor = when {
            isFailed              -> 0xFFF44336.toInt()
            isComplete            -> 0xFF4CAF50.toInt()
            isPaused || isWaiting -> 0xFFFF9800.toInt()
            else                  -> 0xFF2196F3.toInt()
        }
        val iconRes = when {
            isFailed    -> android.R.drawable.stat_notify_error
            isComplete  -> android.R.drawable.stat_sys_download_done
            isUploading -> android.R.drawable.stat_sys_upload
            else        -> android.R.drawable.stat_sys_download
        }
        val fallback = Icon.createWithResource(context, iconRes).apply { setTint(tintColor) }

        val islandSource = data.iconFor(data.iconMode) ?: fallback
        val islandIcon = islandSource.toRounded(context)

        val focusSource = data.iconFor(null) ?: fallback
        val focusIcon = if (focusSource === islandSource) islandIcon else focusSource.toRounded(context)

        val baseVm = IslandViewModel(
            templateId        = TEMPLATE_ID,
            leftTitle         = stateLabel,
            rightTitle        = pickContent(data.title, data.subtitle),
            focusTitle        = data.title,
            focusContent      = data.cardContent?.takeIf { it.isNotBlank() } ?: data.subtitle.ifEmpty { data.title },
            islandIcon        = islandIcon,
            focusIcon         = focusIcon,
            circularProgress  = if (shouldShowProgress) safeProgress else null,
            actions           = data.actions,
            updatable         = if (data.isLive) true else (!isComplete && !isFailed && !isPaused),
            showNotification  = data.focusNotif != "off",
            setFocusProxy     = false,
            preserveStatusBarSmallIcon = false,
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
            aodText = data.aodText,
            aodCustomizationJson = data.aodCustomizationJson,
            islandEnabled = data.islandEnabled,
            dismissIsland = data.dismissIsland,
        )
        val applyResult = FocusCustomizationEngine.apply(context, data, baseVm)
        val vm = FocusCustomizationEngine.applyIsland(context, data, applyResult.vm)
        return RendererContext(vm = vm, payload = applyResult.rendererPayload)
    }

    override fun focusExpressionVars(data: NotifData, vm: IslandViewModel): Map<String, String> {
        val progressText = data.progress.coerceIn(0, 100).toString()
        return mapOf("progress_text" to progressText)
    }

}
