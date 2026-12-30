package io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons

import android.content.Context
import android.os.Bundle
import io.github.d4viddf.hyperisland_kit.HyperAction
import io.github.d4viddf.hyperisland_kit.HyperIslandNotification
import io.github.d4viddf.hyperisland_kit.HyperPicture
import io.github.d4viddf.hyperisland_kit.models.CircularProgressInfo
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoLeft
import io.github.d4viddf.hyperisland_kit.models.ImageTextInfoRight
import io.github.d4viddf.hyperisland_kit.models.PicInfo
import io.github.d4viddf.hyperisland_kit.models.ProgressTextInfo
import io.github.d4viddf.hyperisland_kit.models.TextInfo
import io.github.leekin2.xhyperisland.xposed.hook.FocusNotifStatusBarIconHook
import io.github.leekin2.xhyperisland.xposed.logDebug
import io.github.leekin2.xhyperisland.xposed.message.RecentMessageHistory
import io.github.leekin2.xhyperisland.xposed.renderer.AOD_PICTURE
import io.github.leekin2.xhyperisland.xposed.renderer.IslandRenderer
import io.github.leekin2.xhyperisland.xposed.renderer.RendererContext
import io.github.leekin2.xhyperisland.xposed.renderer.cleanFocusParams
import io.github.leekin2.xhyperisland.xposed.renderer.fixTextButtonJson
import io.github.leekin2.xhyperisland.xposed.renderer.flattenActionsToExtras
import io.github.leekin2.xhyperisland.xposed.renderer.focusResources
import io.github.leekin2.xhyperisland.xposed.renderer.injectAodConfig
import io.github.leekin2.xhyperisland.xposed.renderer.injectHighlightColor
import io.github.leekin2.xhyperisland.xposed.renderer.injectOutEffectColor
import io.github.leekin2.xhyperisland.xposed.renderer.injectOuterGlow
import io.github.leekin2.xhyperisland.xposed.renderer.injectUpdatable
import io.github.leekin2.xhyperisland.xposed.renderer.wrapLongTextJson
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_buttons_wrap.ImageTextWithButtonsWrapRenderer
import io.github.leekin2.xhyperisland.xposed.renderer.image_text_with_right_text_button.ImageTextWithRightTextButtonRenderer
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationFieldRegistry
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationFieldSpec
import io.github.leekin2.xhyperisland.xposed.template.core.models.IslandViewModel
import io.github.leekin2.xhyperisland.xposed.utils.brief

/**
 * 新图文组件+按钮组件4 渲染器。
 *
 * 布局：
 *  - 小岛：图标（+ 可选环形进度）
 *  - 大岛：左侧 图标+文字，右侧 文字 或 环形进度（或不显示右侧）
 *  - 焦点通知：图标 + 标题 + 正文
 *  - 按钮：最多 2 个文字按钮
 *
 * 不包含任何文本折行逻辑，如需折行请使用 [ImageTextWithButtonsWrapRenderer]。
 */
object ImageTextWithButtonsRenderer : IslandRenderer {

    const val RENDERER_ID = "image_text_with_buttons_4"

    override val id = RENDERER_ID
    override val focusCustomizationFields: List<FocusCustomizationFieldSpec> = listOf(
        FocusCustomizationFieldRegistry.focusTitleExpr,
        FocusCustomizationFieldRegistry.focusContentExpr,
        FocusCustomizationFieldRegistry.focusIconMode,
    )
    override val customizationContributor = ImageTextWithButtonsCustomization

    override fun render(context: Context, extras: Bundle, ctx: RendererContext) {
        renderWith(context, extras, ctx, applyWrap = false)
    }

    /** 供 [ImageTextWithButtonsWrapRenderer] 和 [ImageTextWithRightTextButtonRenderer] 复用，避免重复布局代码。 */
    internal fun renderWith(context: Context, extras: Bundle, ctx: RendererContext, applyWrap: Boolean, maxButtons: Int = 2, useActionsButton: Boolean = false) {
        try {
            val vm = ctx.vm
            val payload = ctx.payload as? ImageTextWithButtonsPayload
            val iconKey      = "key_${vm.templateId}_island"
            val focusIconKey = "key_${vm.templateId}_focus"
            val aodIconKey = "miui.focus.pic_aod"
            val hyperActions = mutableListOf<HyperAction>()

            // setIconTextInfo() only writes the full key of a picture that the builder already knows.
            val includeAod = vm.aodText != "off"
            val pictures = buildMap {
                put(iconKey, vm.islandIcon)
                put(focusIconKey, vm.focusIcon)
                if (includeAod) put(AOD_PICTURE, vm.aodIcon ?: vm.islandIcon)
            }

            val builder = HyperIslandNotification.Builder(context, vm.templateId, vm.focusTitle)
            pictures.forEach { (name, icon) -> builder.addPicture(HyperPicture(name, icon)) }

            builder.setIconTextInfo(
                picKey  = focusIconKey,
                title   = vm.focusTitle,
                content = vm.focusContent,
            )

            builder.setIslandFirstFloat(vm.firstFloat)
            builder.setEnableFloat(vm.enableFloat)
            builder.setShowNotification(vm.showNotification)
            builder.setIslandConfig(timeout = vm.timeoutSecs, dismissible = vm.dismissIsland)

            // 小岛 + 大岛（islandEnabled=false 时不构建 areas，岛由 dismissIsland 关闭）
            if (vm.islandEnabled) {
                // 小岛
                if (vm.circularProgress != null) {
                    builder.setSmallIslandCircularProgress(iconKey, vm.circularProgress, vm.progressColor)
                } else {
                    builder.setSmallIsland(iconKey)
                }

                // 大岛
                val leftSide = if (!vm.showIslandIcon) {
                    ImageTextInfoLeft(
                        type     = 1,
                        textInfo = TextInfo(title = vm.leftTitle, narrowFont = vm.showLeftNarrowFont, showHighlightColor = vm.showLeftHighlightColor),
                    )
                } else {
                    ImageTextInfoLeft(
                        type     = 1,
                        picInfo  = PicInfo(type = 1, pic = iconKey),
                        textInfo = TextInfo(title = vm.leftTitle, narrowFont = vm.showLeftNarrowFont, showHighlightColor = vm.showLeftHighlightColor),
                    )
                }
                when {
                    vm.circularProgress != null -> builder.setBigIslandInfo(
                        left = leftSide,
                        progressText = progressTextInfoFor(vm),
                    )
                    else -> builder.setBigIslandInfo(
                        left  = leftSide,
                        right = ImageTextInfoRight(
                            type     = 2,
                            textInfo = TextInfo(title = vm.rightTitle, narrowFont = vm.showRightNarrowFont, showHighlightColor = vm.showRightHighlightColor),
                        ),
                    )
                }
            }

            // 按钮（showNotification=false 时不添加）
            val effectiveActions = vm.actions.take(maxButtons)
            // 焦点通知关闭时，代发链路仍由本渲染器生成超级岛协议；此时不能因
            // showNotification=false 而丢弃用户配置的按钮样式。
            if (effectiveActions.isNotEmpty() && (vm.showNotification || !vm.setFocusProxy)) {
                if (useActionsButton) {
                    // 按钮组件1 type=2：右侧文字按钮，无图标，仅支持 1 个
                    val action = effectiveActions.first()
                    hyperActions += HyperAction(
                        key              = "action_${vm.templateId}_0",
                        title            = action.title ?: "",
                        pendingIntent    = action.actionIntent,
                        actionIntentType = 2,
                        bgColor = payload?.action1BgColor,
                        bgColorDark = payload?.action1BgColorDark,
                        titleColor = payload?.action1TitleColor,
                        titleColorDark = payload?.action1TitleColorDark,
                    )
                    hyperActions.forEach { builder.addAction(it) }
                } else {
                    // 按钮组件4：textButton，最多 maxButtons 个
                    effectiveActions.mapIndexedTo(hyperActions) { index, action ->
                        val bgColor = if (index == 0) payload?.action1BgColor else payload?.action2BgColor
                        val bgColorDark = if (index == 0) payload?.action1BgColorDark else payload?.action2BgColorDark
                        val titleColor = if (index == 0) payload?.action1TitleColor else payload?.action2TitleColor
                        val titleColorDark = if (index == 0) payload?.action1TitleColorDark else payload?.action2TitleColorDark
                        HyperAction(
                            key              = "action_${vm.templateId}_$index",
                            title            = action.title ?: "",
                            pendingIntent    = action.actionIntent,
                            actionIntentType = 2,
                            bgColor = bgColor,
                            bgColorDark = bgColorDark,
                            titleColor = titleColor,
                            titleColorDark = titleColorDark,
                        )
                    }
                    builder.setTextButtons(*hyperActions.toTypedArray())
                }
            }

            val resourceBundle = focusResources(context, pictures, hyperActions)
            extras.putAll(resourceBundle)
            flattenActionsToExtras(resourceBundle, extras)

            var jsonParam = fixTextButtonJson(builder.buildJsonParam())
            if (vm.useChatInfoCard) {
                jsonParam = injectCallChatInfo(
                    jsonParam = jsonParam,
                    picProfileKey = "miui.focus.pic_$focusIconKey",
                    title = vm.focusTitle,
                    content = vm.focusContent,
                    timerWhen = vm.timerWhen,
                    timerSystemCurrent = vm.timerSystemCurrent,
                    appIconPkg = vm.appIconPkg,
                )
            } else if (applyWrap && !vm.multiLineCard) {
                jsonParam = wrapLongTextJson(jsonParam)
            }
            if (vm.islandEnabled && vm.timerWhen != null) {
                jsonParam = injectBigIslandTimerInfo(
                    jsonParam = jsonParam,
                    timerWhen = vm.timerWhen,
                    timerSystemCurrent = vm.timerSystemCurrent ?: System.currentTimeMillis(),
                    showHighlightColor = vm.showRightHighlightColor,
                )
            }
            jsonParam = injectUpdatable(jsonParam, vm.updatable)
            if (vm.islandEnabled && vm.expandedTimeSecs != null) {
                jsonParam = injectExpandedTime(jsonParam, vm.expandedTimeSecs)
            }
            if (vm.islandEnabled) jsonParam = injectHighlightColor(jsonParam, vm.highlightColor)
            jsonParam = injectOuterGlow(jsonParam, vm.outerGlow)
            jsonParam = injectOutEffectColor(jsonParam, vm.outEffectColor)
            if (includeAod) jsonParam = injectAodConfig(jsonParam, vm.aodTitle, aodIconKey)
            extras.putString("miui.focus.param", jsonParam)
            extras.cleanFocusParams()

            if (vm.multiLineCard && vm.focusContent.contains("<br>")) {
                extras.putBoolean(RecentMessageHistory.EXTRA_MULTILINE_CARD, true)
            } else {
                extras.remove(RecentMessageHistory.EXTRA_MULTILINE_CARD)
            }

            if (vm.setFocusProxy && vm.showNotification) {
                extras.putBoolean("hyperisland_focus_proxy", true)
            }
            if (vm.preserveStatusBarSmallIcon && vm.showNotification) {
                extras.putBoolean("hyperisland_preserve_status_bar_small_icon", true)
                FocusNotifStatusBarIconHook.markDirectProxyPosted(vm.timeoutSecs)
            }

            val rendererTag = when {
                applyWrap          -> ImageTextWithButtonsWrapRenderer.RENDERER_ID
                useActionsButton   -> ImageTextWithRightTextButtonRenderer.RENDERER_ID
                else               -> RENDERER_ID
            }
            logDebug("HyperIsland") { "HyperIsland[$rendererTag]: rendered template=${vm.templateId}" }
        } catch (e: Exception) {
            logDebug("HyperIsland") { "HyperIsland[$RENDERER_ID]: render error: ${e.brief()}" }
        }
    }
}

fun injectExpandedTime(
    jsonParam: String,
    expandedTimeSecs: Int,
): String = try {
    val json = org.json.JSONObject(jsonParam)
    val pv2 = json.optJSONObject("param_v2") ?: return jsonParam
    val paramIsland = pv2.optJSONObject("param_island") ?: return jsonParam
    paramIsland.put("expandedTime", expandedTimeSecs.coerceAtLeast(1))
    json.toString()
} catch (_: Exception) {
    jsonParam
}

fun injectBigIslandTimerInfo(
    jsonParam: String,
    timerWhen: Long,
    timerSystemCurrent: Long,
    showHighlightColor: Boolean = false,
): String = try {
    val json = org.json.JSONObject(jsonParam)
    val pv2 = json.optJSONObject("param_v2") ?: return jsonParam
    val paramIsland = pv2.optJSONObject("param_island") ?: return jsonParam
    val bigArea = paramIsland.optJSONObject("bigIslandArea") ?: return jsonParam
    val timerInfo = org.json.JSONObject().apply {
        put("timerType", 1)
        put("timerWhen", timerWhen)
        put("timerSystemCurrent", timerSystemCurrent)
    }
    val sameWidthDigitInfo = org.json.JSONObject().apply {
        put("timerInfo", timerInfo)
        if (showHighlightColor) put("showHighlightColor", true)
    }
    bigArea.remove("imageTextInfoRight")
    bigArea.put("sameWidthDigitInfo", sameWidthDigitInfo)
    json.toString()
} catch (_: Exception) {
    jsonParam
}

fun injectCallChatInfo(
    jsonParam: String,
    picProfileKey: String,
    title: String,
    content: String,
    timerWhen: Long?,
    timerSystemCurrent: Long?,
    appIconPkg: String? = null,
): String = try {
    val json = org.json.JSONObject(jsonParam)
    val pv2 = json.optJSONObject("param_v2") ?: return jsonParam
    val chatInfo = org.json.JSONObject().apply {
        put("picProfile", picProfileKey)
        if (!appIconPkg.isNullOrBlank()) {
            put("appIconPkg", appIconPkg)
        }
        put("title", title)
        // HyperOS ModuleImageTextImViewHolder hides the chronometer whenever chatInfo.content is non-empty.
        // Leave content empty when a real chronometer is active (both OS3 and OS4 allow empty content with timerType != 0).
        if (timerWhen != null) {
            put("content", "")
            put(
                "timerInfo",
                org.json.JSONObject().apply {
                    put("timerType", 1)
                    put("timerWhen", timerWhen)
                    put("timerSystemCurrent", timerSystemCurrent ?: System.currentTimeMillis())
                },
            )
        } else {
            put("content", content)
        }
    }
    pv2.remove("iconTextInfo")
    pv2.put("chatInfo", chatInfo)
    json.toString()
} catch (_: Exception) {
    jsonParam
}

fun injectImChatInfo(
    jsonParam: String,
    picProfileKey: String,
    picProfileDarkKey: String?,
    title: String,
    content: String,
    progress: Int?,
    progressColor: String?,
): String = try {
    val json = org.json.JSONObject(jsonParam)
    val pv2 = json.optJSONObject("param_v2") ?: return jsonParam
    val chatInfo = org.json.JSONObject().apply {
        put("picProfile", picProfileKey)
        if (!picProfileDarkKey.isNullOrBlank()) {
            put("picProfileDark", picProfileDarkKey)
        }
        put("title", title)
        put("content", content)
        if (progress != null) {
            val p = org.json.JSONObject().apply {
                put("progress", progress)
                progressColor?.let {
                    put("colorProgress", it)
                    put("colorProgressEnd", it)
                }
            }
            put("progressInfo", p)
        }
    }
    pv2.remove("iconTextInfo")
    pv2.put("chatInfo", chatInfo)
    json.toString()
} catch (_: Exception) {
    jsonParam
}

fun progressTextInfoFor(vm: IslandViewModel): ProgressTextInfo {
    val p = vm.circularProgress ?: 0
    return ProgressTextInfo(
        progressInfo = CircularProgressInfo(progress = p, colorReach = vm.progressColor),
        textInfo = TextInfo(
            title = vm.rightTitle,
            narrowFont = vm.showRightNarrowFont,
            showHighlightColor = vm.showRightHighlightColor,
        ),
    )
}
