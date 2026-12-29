package io.github.leekin2.xhyperisland.xposed.renderer

import io.github.leekin2.xhyperisland.xposed.template.core.contracts.IslandTemplate
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationApplyEnv
import io.github.leekin2.xhyperisland.xposed.template.core.customization.FocusCustomizationFieldSpec
import org.json.JSONObject

interface RendererCustomizationContributor {
    val fields: List<FocusCustomizationFieldSpec>

    fun buildPayload(
        config: JSONObject,
        template: IslandTemplate?,
        env: FocusCustomizationApplyEnv,
    ): RendererPayload
}
