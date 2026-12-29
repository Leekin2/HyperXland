package io.github.leekin2.xhyperisland.xposed.template.core

import android.content.Context
import android.os.Bundle
import io.github.leekin2.xhyperisland.xposed.logWarn
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.IslandTemplate
import io.github.leekin2.xhyperisland.xposed.template.core.contracts.TemplateDispatchResult
import io.github.leekin2.xhyperisland.xposed.template.core.filters.BlacklistFilter
import io.github.leekin2.xhyperisland.xposed.template.core.filters.KeywordFilter
import io.github.leekin2.xhyperisland.xposed.template.core.models.NotifData
import io.github.leekin2.xhyperisland.xposed.templates.AINotificationIslandNotification
import io.github.leekin2.xhyperisland.xposed.templates.GenericDownloadIslandNotification
import io.github.leekin2.xhyperisland.xposed.templates.NotificationIslandNotification
import io.github.leekin2.xhyperisland.xposed.templates.NotificationCountIslandNotification
/**
 * 模板注册表。
 *
 * 将模板 ID 映射到对应的 [IslandTemplate] 实现；
 * 未知 ID 时自动降级到 [GenericDownloadIslandNotification]。
 *
 * 新增模板只需在 [registry] 中添加一行，不改动 Hook 代码。
 */
object TemplateRegistry {

    private const val TAG = "HyperIsland[TemplateRegistry]"

    private val registry: Map<String, IslandTemplate> = listOf<IslandTemplate>(
        GenericDownloadIslandNotification,
        NotificationIslandNotification,
        NotificationCountIslandNotification,
        AINotificationIslandNotification,
    ).associateBy { it.id }

    fun getTemplate(templateId: String): IslandTemplate? = registry[templateId]

    fun dispatch(
        templateId: String,
        context: Context,
        extras: Bundle,
        data: NotifData,
    ): TemplateDispatchResult {
        val template = registry[templateId]
        if (template == null) {
            logWarn("$TAG: unknown template '$templateId', skipped")
            return TemplateDispatchResult()
        }
        // 通知进入黑名单处理
        val filteredData = BlacklistFilter.applyTo(context, data) ?: return TemplateDispatchResult()
        if (KeywordFilter.shouldBlock(filteredData)) return TemplateDispatchResult()
        return template.inject(context, extras, filteredData)
    }
}
