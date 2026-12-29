package io.github.leekin2.xhyperisland.xposed.template.core.models

import android.app.Notification
import android.graphics.drawable.Icon
import io.github.leekin2.xhyperisland.xposed.islanddispatch.definition.IslandDispatchContract

/**
 * GenericProgressHook 从通知提取的结构化数据，供各模板统一接收。
 */
data class NotifData(
    val pkg: String,
    val channelId: String,
    val notifId: Int,
    val title: String,
    val subtitle: String,
    val progress: Int,
    val actions: List<Notification.Action>,
    /** 通知小图标（smallIcon）。 */
    val notifIcon: Icon?,
    /** 通知大图标（头像、封面等）。 */
    val largeIcon: Icon?,
    /** 应用图标（来自 PackageManager）。 */
    val appIconRaw: Icon? = null,
    /** 超级岛区域图标来源（bigIslandArea / smallIslandArea）: "auto" / "notif_small" / "notif_large" / "app_icon" */
    val iconMode: String = "auto",
    /** 焦点通知（island 块）: "default" / "off" */
    val focusNotif: String = "default",
    /** 是否显示焦点通知通知栏字段: "on" / "off" */
    val showNotification: String = "on",
    /**
     * 状态栏左上角小图标处理方式（已在 NotificationHook 中解析，不含 default）：
     * "on" 强制显示 / "off" 强制不显示 / "system" 完全不动
     */
    val statusBarIconMode: String = "system",
    /** 初次自动展开 islandFirstFloat: "default" / "on" / "off" */
    val firstFloat: String = "default",
    /** 更新时自动展开 enableFloat: "default" / "on" / "off" */
    val enableFloatMode: String = "default",
    /** 超级岛自动消失时间，默认 5 */
    val islandTimeout: Int = 5,
    /** Positive when MarqueeHook should own dismissal for one pass without closing early. */
    val textStaySecs: Int = 0,
    /** 是否显示大岛图标（小岛不受影响）: "default" / "on" / "off" */
    val showIslandIcon: String = "default",
    /** 是否为实时（持续）通知，对应 Notification.FLAG_ONGOING_EVENT */
    val isOngoing: Boolean = false,
    /** 原通知的点击动作，用于代发通知时还原点击行为。 */
    val contentIntent: android.app.PendingIntent? = null,
    /** 渲染器（样式）标识符，对应 ImageTextWithButtonsRenderer.RENDERER_ID 等。 */
    val renderer: String = "image_text_with_buttons_4",
    /** 岛边框高亮颜色，十六进制字符串如 "#E040FB"，null 表示不设置（使用默认颜色）。 */
    val highlightColor: String? = null,
    /** 大岛左侧文本是否显示高亮颜色。 */
    val showLeftHighlightColor: Boolean = false,
    /** 大岛右侧文本是否显示高亮颜色。 */
    val showRightHighlightColor: Boolean = false,
    /** 大岛左侧文本是否使用窄字体。 */
    val showLeftNarrowFont: Boolean = false,
    /** 大岛右侧文本是否使用窄字体。 */
    val showRightNarrowFont: Boolean = false,
    /** 是否开启大岛外圈光效（outEffectSrc=outer_glow）。 */
    val outerGlow: Boolean = false,
    /** 是否开启超级岛大岛态外圈光效。 */
    val islandOuterGlow: Boolean = false,
    /** 超级岛外圈光效颜色，支持 #RRGGBB / #AARRGGBB。 */
    val islandOuterGlowColor: String? = null,
    /** 大岛外圈光效颜色，十六进制字符串如 "#E040FB"，null 表示不设置。 */
    val outEffectColor: String? = null,
    /** 焦点通知自定义配置（JSON 字符串），由模板占位符 + 渲染器槽位共同决定。 */
    val focusCustomizationJson: String? = null,
    /** 超级岛文本自定义配置（JSON 字符串），仅控制左右文本。 */
    val islandCustomizationJson: String? = null,
    /** 息屏显示文本开关: "default" / "on" / "off"。 */
    val aodText: String = "default",
    /** 息屏显示自定义配置（JSON 字符串），包含文本表达式与图标来源。 */
    val aodCustomizationJson: String? = null,
    /** 是否启用超级岛（false 时不构建小岛 / 大岛 areas；要连岛一起关掉需配合 dismissIsland）。 */
    val islandEnabled: Boolean = true,
    /** The card in the panel is updated, but no island opens for it; one that is on screen closes. */
    val dismissIsland: Boolean = false,
    /** Nothing here is news: only the text of the card changes, whether an island is still on screen or not. */
    val cardOnly: Boolean = false,
    /** 当前通知条数岛统计范围内的活动通知数。普通模板固定为 1。 */
    val notificationCount: Int = 1,
    /** 原始通知唯一 key，用于数量不变时仍能更新焦点内容。 */
    val notificationKey: String? = null,
    val isLive: Boolean = false,
    val liveFinished: Boolean = false,
    val proxyNotifId: Int = IslandDispatchContract.NOTIF_ID,
    /** The one-time code in the text; the closed island shows it instead of the text. */
    val code: String? = null,
    /** Enriched card body (e.g. `downloaded · remaining time`) shown on the expanded card only. */
    val cardContent: String? = null,
) {
    /** A code stays off the always-on display and is never sent to an AI service. */
    val sensitiveCode: Boolean get() = code != null

    /** Icon for an icon mode, falling back to whatever the notification or its app offers. */
    fun iconFor(mode: String?): Icon? = pickIcon(mode, notifIcon, largeIcon, appIconRaw)
}

/**
 * Outside China the status bar icon is a plain white shape, so unless the user asked for it
 * the picture or the app icon goes first.
 */
internal fun <T : Any> pickIcon(mode: String?, small: T?, large: T?, app: T?): T? = when (mode) {
    "notif_small" -> small ?: large ?: app
    "app_icon" -> app ?: large ?: small
    else -> large ?: app ?: small
}
