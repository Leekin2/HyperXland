package io.github.leekin2.xhyperisland.xposed.templates

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.leekin2.xhyperisland.core.ai.AiNotificationClient
import io.github.leekin2.xhyperisland.core.ai.AiRequestConfig
import io.github.leekin2.xhyperisland.core.ai.AiSummary
import io.github.leekin2.xhyperisland.xposed.ConfigManager
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandDispatcher
import io.github.leekin2.xhyperisland.xposed.islanddispatch.IslandRequest
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract
import io.github.leekin2.xhyperisland.xposed.log
import io.github.leekin2.xhyperisland.xposed.logError
import io.github.leekin2.xhyperisland.xposed.logWarn
import io.github.leekin2.xhyperisland.xposed.message.CodeFinder
import io.github.leekin2.xhyperisland.xposed.message.IslandTime
import io.github.leekin2.xhyperisland.xposed.renderer.RendererContext
import io.github.leekin2.xhyperisland.xposed.renderer.resolveRenderer
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.IslandTemplate
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.TemplateDispatchResult
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.TemplatePlaceholder
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationEngine
import io.github.leekin2.xhyperisland.xposed.template.core.models.IslandViewModel
import io.github.leekin2.xhyperisland.xposed.template.core.models.NotifData
import io.github.leekin2.xhyperisland.xposed.utils.brief
import io.github.leekin2.xhyperisland.xposed.utils.safely
import io.github.leekin2.xhyperisland.xposed.utils.safelyOr
import io.github.leekin2.xhyperisland.xposed.utils.toRounded
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object AINotificationIslandNotification : IslandTemplate {

    private const val TAG = "HyperIsland[AINotifIsland]"
    const val TEMPLATE_ID = "ai_notification_island"
    private const val MAX_CARD_WAIT_MS = 2_000L

    override val id = TEMPLATE_ID
    override val focusExpressionPlaceholders: List<TemplatePlaceholder> = listOf(
        TemplatePlaceholder("ai_left"),
        TemplatePlaceholder("ai_right"),
    )
    override val islandExpressionPlaceholders: List<TemplatePlaceholder> = focusExpressionPlaceholders
    override val defaultFocusTitleExpr: String = "${'$'}{title}"
    override val defaultFocusContentExpr: String = "${'$'}{subtitle_or_title}"
    override val defaultIslandLeftExpr: String = "${'$'}{title}"
    override val defaultIslandRightExpr: String = "${'$'}{subtitle_or_title}"

    private val executor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "xHyperIsland-AI").apply { isDaemon = true }
    }

    private data class CachedSummary(
        val titleHash: Int,
        val subtitleHash: Int,
        val summary: AiSummary,
    )

    private const val MAX_CACHED_SUMMARIES = 32
    // Memory-only cache of the latest AI summary per notification key so 50-minute keep-until-read
    // renewals reuse it without re-calling the external AI endpoint. Cleared when the notification
    // is removed; never logged or persisted to disk.
    private val summaryCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedSummary>(32, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, CachedSummary>?,
            ): Boolean = size > MAX_CACHED_SUMMARIES
        },
    )

    internal fun rememberSummary(
        notificationKey: String?,
        title: String,
        subtitle: String,
        summary: AiSummary,
    ) {
        if (notificationKey.isNullOrEmpty()) return
        summaryCache[notificationKey] = CachedSummary(title.hashCode(), subtitle.hashCode(), summary)
    }

    internal fun lookupCachedSummary(
        notificationKey: String?,
        title: String,
        subtitle: String,
    ): AiSummary? {
        if (notificationKey.isNullOrEmpty()) return null
        val entry = summaryCache[notificationKey] ?: return null
        return if (entry.titleHash == title.hashCode() && entry.subtitleHash == subtitle.hashCode()) {
            entry.summary
        } else {
            null
        }
    }

    internal fun forgetSummary(notificationKey: String?) {
        if (!notificationKey.isNullOrEmpty()) {
            summaryCache.remove(notificationKey)
        }
    }

    internal fun clearCachedSummaries() {
        summaryCache.clear()
    }

    override fun inject(context: Context, extras: Bundle, data: NotifData): TemplateDispatchResult {
        val aiConfig = loadAiConfig()
        val contentLength = data.title.length + data.subtitle.length
        val cachedRenewalSummary = if (data.isRenewal) {
            lookupCachedSummary(data.notificationKey, data.title, data.subtitle)
        } else {
            null
        }
        val shouldCallAi = !data.isRenewal &&
            aiConfig.enabled &&
            aiConfig.request.url.isNotEmpty() &&
            (aiConfig.triggerCharCount == 0 || contentLength >= aiConfig.triggerCharCount) &&
            // A one-time code never leaves the phone.
            !data.sensitiveCode &&
            // The summary is for the island, and this opens none.
            !data.cardOnly &&
            CodeFinder.find(data.title, data.subtitle) == null

        val fallbackLeft = cachedRenewalSummary?.left ?: data.title
        val fallbackRight = cachedRenewalSummary?.right ?: (data.code ?: data.subtitle.ifEmpty { data.title })

        if (data.focusNotif == "off") {
            val initialResult = injectViaDispatcher(
                context = context,
                data = data,
                leftText = fallbackLeft,
                rightText = fallbackRight,
            )
            if (initialResult.shown && shouldCallAi) {
                val notifId = initialResult.proxyId
                val stamp = notifId?.let(IslandDispatcher::postStamp)
                if (notifId != null && stamp != null) {
                    val appContext = context.applicationContext ?: context
                    executor.execute {
                        safely(TAG) {
                            if (IslandDispatcher.postStamp(notifId) != stamp) return@safely
                            val summary = requestSummary(aiConfig.request, data) ?: return@safely
                            rememberSummary(data.notificationKey, data.title, data.subtitle, summary)
                            if (IslandDispatcher.postStamp(notifId) != stamp) return@safely
                            if (summary.left == fallbackLeft && summary.right == fallbackRight) {
                                return@safely
                            }
                            log { "$TAG: async AI update, leftLen=${summary.left.length} rightLen=${summary.right.length}" }
                            injectViaDispatcher(
                                context = appContext,
                                // The island is already on screen; a new text must not open it again.
                                data = data.copy(firstFloat = "off", enableFloatMode = "off"),
                                leftText = summary.left,
                                rightText = summary.right,
                                alertOnce = true,
                            )
                        }
                    }
                }
            }
            return initialResult
        }

        val aiText = if (shouldCallAi) {
            fetchAiTextBlocking(aiConfig.request, data)?.also {
                rememberSummary(data.notificationKey, data.title, data.subtitle, it)
            }
        } else {
            cachedRenewalSummary
        }
        val leftText = aiText?.left ?: fallbackLeft
        val rightText = aiText?.right ?: fallbackRight

        log {
            "$TAG: ${if (aiText != null) "AI" else "fallback"} text, " +
                "leftLen=${leftText.length} rightLen=${rightText.length}"
        }

        return try {
            val ctx = process(context, data, leftText, rightText)
            resolveRenderer(data.renderer).render(context, extras, ctx)
            TemplateDispatchResult(shown = true)
        } catch (e: Exception) {
            logError("$TAG: injection error: ${e.brief()}")
            TemplateDispatchResult()
        }
    }

    private data class LoadedAiConfig(
        val enabled: Boolean,
        val triggerCharCount: Int,
        val request: AiRequestConfig,
    )

    private fun loadAiConfig(): LoadedAiConfig = LoadedAiConfig(
        enabled = ConfigManager.getBoolean("pref_ai_enabled", false),
        triggerCharCount = ConfigManager.getInt("pref_ai_trigger_char_count", 10).coerceIn(0, 100),
        request = AiRequestConfig(
            url = ConfigManager.getString("pref_ai_url").trim(),
            apiKey = ConfigManager.getString("pref_ai_api_key").trim(),
            model = ConfigManager.getString("pref_ai_model").trim(),
            prompt = ConfigManager.getString("pref_ai_prompt"),
            customFields = ConfigManager.getString(
                "pref_ai_custom_fields",
                AiNotificationClient.DEFAULT_CUSTOM_FIELDS,
            ),
            timeoutSeconds = ConfigManager.getInt("pref_ai_timeout", 3).coerceIn(3, 15),
            promptInUser = ConfigManager.getBoolean("pref_ai_prompt_in_user", false),
            temperature = ConfigManager.getFloat("pref_ai_temperature", 0.1f).coerceIn(0f, 1f).toDouble(),
            maxTokens = ConfigManager.getInt("pref_ai_max_tokens", 50).coerceIn(10, 500),
        ),
    )

    private fun fetchAiTextBlocking(config: AiRequestConfig, data: NotifData): AiSummary? {
        val waitMs = minOf(config.timeoutSeconds * 1_000L, MAX_CARD_WAIT_MS)
        val cappedConfig = config.copy(timeoutSeconds = ((waitMs + 999L) / 1_000L).toInt().coerceAtLeast(1))
        val future: Future<AiSummary?> = executor.submit<AiSummary?> {
            safelyOr(TAG, null) {
                requestSummary(cappedConfig, data)
            }
        }
        return try {
            future.get(waitMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            logWarn("$TAG: AI request timed out, falling back")
            null
        } catch (e: Exception) {
            logError("$TAG: AI request error: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun requestSummary(config: AiRequestConfig, data: NotifData): AiSummary? {
        val result = try {
            AiNotificationClient.summarize(
                config = config,
                packageName = data.pkg,
                title = data.title,
                subtitle = data.subtitle,
            )
        } catch (e: Exception) {
            logError("$TAG: AI request failed: ${e.javaClass.simpleName}")
            return null
        }
        if (result.errorSummary != null) {
            logError("$TAG: ${result.errorSummary}") // gunluk-tamam: status and error code only
            return null
        }
        if (result.summary == null) {
            logWarn("$TAG: AI response unusable (${result.parseStatus})")
        }
        return result.summary
    }

    private fun injectViaDispatcher(
        context: Context,
        data: NotifData,
        leftText: String,
        rightText: String,
        alertOnce: Boolean = false,
    ): TemplateDispatchResult {
        return try {
            val fallbackIcon = Icon.createWithResource(context, android.R.drawable.ic_dialog_info)
            val displayIcon = data.iconFor(data.iconMode) ?: fallbackIcon
            val islandText = FocusCustomizationEngine.resolveIslandText(
                data = data,
                templateId = TEMPLATE_ID,
                defaultLeft = leftText,
                defaultRight = rightText,
                extraVars = mapOf(
                    "ai_left" to leftText,
                    "ai_right" to rightText,
                ),
            )
            val renderedExtras = Bundle()
            resolveRenderer(data.renderer).render(
                context,
                renderedExtras,
                process(context, data, leftText, rightText),
            )
            renderedExtras.putString(IslandDispatchContract.EXTRA_SOURCE_KEY, data.notificationKey)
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
            val request = IslandRequest(
                title = islandText.first,
                content = islandText.second,
                icon = displayIcon,
                aodIcon = FocusCustomizationEngine.resolveAodIcon(context, data, round = false),
                notifId = if (data.isLive || data.keepUntilRead) data.proxyNotifId else IslandDispatchContract.NOTIF_ID,
                timeoutSecs = data.islandTimeout,
                textStaySecs = data.textStaySecs,
                keepUntilRead = data.keepUntilRead,
                expandedTimeSecs = data.expandedTimeSecs,
                autoExpand = data.autoExpand,
                autoExpandMarqueePass = data.autoExpandMarqueePass,
                autoExpandCardSecs = data.autoExpandCardSecs,
                firstFloat = !data.isRenewal && data.firstFloat == "on",
                enableFloat = !data.isRenewal && data.enableFloatMode == "on",
                showNotification = false,
                preserveStatusBarSmallIcon = data.statusBarIconMode == "on",
                contentIntent = data.contentIntent,
                isOngoing = if (data.isLive) data.isOngoing && !data.liveFinished else false,
                showIslandIcon = data.showIslandIcon == "on",
                highlightColor = data.highlightColor,
                showLeftHighlightColor = data.showLeftHighlightColor,
                showRightHighlightColor = data.showRightHighlightColor,
                showLeftNarrowFont = data.showLeftNarrowFont,
                showRightNarrowFont = data.showRightNarrowFont,
                outerGlow = data.outerGlow,
                islandOuterGlow = data.islandOuterGlow,
                islandOuterGlowColor = data.islandOuterGlowColor,
                outEffectColor = data.outEffectColor,
                sourcePackage = data.pkg,
                sourceChannelId = data.channelId,
                actions = data.actions.take(2),
                aodText = data.aodText,
                aodTitle = islandText.second.ifEmpty { islandText.first },
                aodCustomizationJson = data.aodCustomizationJson,
                updatable = data.isLive,
                islandEnabled = data.islandEnabled,
                renderer = data.renderer,
                notificationExtras = renderedExtras,
                notificationVisibility = Notification.VISIBILITY_SECRET,
                notificationOnlyAlertOnce = data.isLive || data.isRenewal || alertOnce,
                notificationSilent = true,
                cleanupAfterTimeout = (!data.isLive || data.liveFinished) && !data.keepUntilRead,
                takesFront = (!data.isLive || data.liveFinished) && !data.isRenewal,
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

    fun process(
        context: Context,
        data: NotifData,
        leftText: String = data.title,
        rightText: String = data.subtitle.ifEmpty { data.title },
    ): RendererContext {
        val fallbackIcon = Icon.createWithResource(context, android.R.drawable.ic_dialog_info)
        val islandSource = data.iconFor(data.iconMode) ?: fallbackIcon
        val islandIcon = islandSource.toRounded(context)
        val focusSource = data.iconFor(null) ?: fallbackIcon
        val focusIcon = if (focusSource === islandSource) islandIcon else focusSource.toRounded(context)
        val showNotification = data.focusNotif != "off" && data.showNotification != "off"

        val safeProgress = data.progress.coerceIn(0, 100)
        val baseVm = IslandViewModel(
            templateId = TEMPLATE_ID,
            leftTitle = leftText,
            rightTitle = rightText,
            focusTitle = data.title,
            focusContent = data.cardContent?.takeIf { it.isNotBlank() } ?: data.subtitle.ifEmpty { data.title },
            islandIcon = islandIcon,
            focusIcon = focusIcon,
            circularProgress = if (data.progress in 0..100) safeProgress else null,
            actions = data.actions,
            updatable = data.isOngoing || data.isLive,
            showNotification = showNotification,
            setFocusProxy = showNotification,
            preserveStatusBarSmallIcon = showNotification && data.statusBarIconMode == "on",
            firstFloat = data.firstFloat == "on",
            enableFloat = data.enableFloatMode == "on",
            timeoutSecs = data.islandTimeout,
            isOngoing = data.isOngoing,
            showIslandIcon = data.showIslandIcon == "on",
            highlightColor = data.highlightColor,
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
            expandedTimeSecs = data.expandedTimeSecs,
            multiLineCard = data.multiLineCard,
        )
        val applyResult = FocusCustomizationEngine.apply(context, data, baseVm)
        val vm = FocusCustomizationEngine.applyIsland(context, data, applyResult.vm)
        return RendererContext(vm = vm, payload = applyResult.rendererPayload)
    }

    override fun focusExpressionVars(data: NotifData, vm: IslandViewModel): Map<String, String> {
        return mapOf(
            "ai_left" to vm.leftTitle,
            "ai_right" to vm.rightTitle,
        )
    }

    override fun islandExpressionVars(data: NotifData, vm: IslandViewModel): Map<String, String> {
        return mapOf(
            "ai_left" to vm.leftTitle,
            "ai_right" to vm.rightTitle,
        )
    }
}
