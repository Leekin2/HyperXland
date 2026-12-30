package io.github.leekin2.xhyperisland.compose.page

import androidx.annotation.StringRes
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.PKG_DOWNLOAD_MANAGER
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.PKG_SCREENSHOT
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.PKG_SCREEN_RECORDER
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.PKG_SETTINGS
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.PKG_SYSTEM_UI
import io.github.leekin2.xhyperisland.data.ScopePackages

/** One row the settings search can find; tapping it opens [detail]. */
internal data class SettingsIndexEntry(
    val detail: SettingsDetail,
    @StringRes val title: Int,
    /** The headings above the row, outermost first. */
    val path: List<Int>,
    @StringRes val summary: Int? = null,
    /** The row only exists when this app is usable on the phone. */
    val requiredPackage: String? = null,
    /** True when this entry represents the page itself rather than a setting inside it. */
    val isPageEntry: Boolean = false,
)

private fun page(
    detail: SettingsDetail,
    vararg rows: Pair<Int, Int?>,
    @StringRes pageSummary: Int? = null,
): List<SettingsIndexEntry> {
    val title = SettingsCatalog.titleByDetail().getValue(detail)
    val selfPath = SettingsCatalog.expectedPath(detail, isSelfEntry = true)
    val childPath = SettingsCatalog.expectedPath(detail, isSelfEntry = false)
    return listOf(SettingsIndexEntry(detail, title, selfPath, summary = pageSummary, isPageEntry = true)) +
        rows.map { (row, summary) -> SettingsIndexEntry(detail, row, childPath, summary) }
}

private fun systemAppRow(@StringRes title: Int, @StringRes summary: Int?, packageName: String) = SettingsIndexEntry(
    detail = SettingsDetail.HookExtension,
    title = title,
    path = SettingsCatalog.expectedPath(SettingsDetail.HookExtension, isSelfEntry = false),
    summary = summary,
    requiredPackage = packageName,
)

internal val SettingsIndex: List<SettingsIndexEntry> = buildList {
    // Section 1: Island
    addAll(
        page(
            SettingsDetail.Appearance,
            R.string.look_title to R.string.look_ios_summary,
            R.string.look_soft_glass to R.string.look_soft_glass_credit,
            R.string.appearance_fine_tuning to null,
            R.string.island_behavior_section to null,
            R.string.island_behavior_single to null,
            R.string.island_behavior_three to null,
            R.string.appearance_size_position to R.string.appearance_size_summary,
            R.string.appearance_background_glass to R.string.appearance_background_summary,
            R.string.glass_effect to null,
            R.string.appearance_text to R.string.appearance_text_summary,
            R.string.appearance_icon to R.string.appearance_icon_summary,
            R.string.appearance_outline to R.string.appearance_outline_summary,
            R.string.appearance_animation to R.string.appearance_animation_summary,
            R.string.mini_bar_section to null,
            pageSummary = R.string.settings_appearance_desc,
        ),
    )
    addAll(
        page(
            SettingsDetail.MessageReply,
            R.string.island_reply to R.string.island_reply_summary,
            R.string.island_quick_replies to R.string.island_quick_replies_summary,
            R.string.island_reply_test to null,
            R.string.recent_messages to R.string.recent_messages_summary,
            R.string.copy_code to R.string.copy_code_summary,
            R.string.call_island to R.string.call_island_summary,
            R.string.xiaomi_reply_box to R.string.xiaomi_reply_box_summary,
            pageSummary = R.string.settings_messages_desc,
        ),
    )
    addAll(
        page(
            SettingsDetail.Other,
            R.string.dnd_behavior to null,
            R.string.fullscreen_rule to null,
            R.string.landscape_rule to null,
            R.string.swipe_actions to null,
            R.string.marquee_speed to R.string.marquee,
            pageSummary = R.string.settings_when_shown_desc,
        ),
    )
    addAll(page(SettingsDetail.FilterRules))
    addAll(
        page(
            SettingsDetail.HideBehavior,
            R.string.hide_behavior_fullscreen to null,
            R.string.hide_behavior_screen_locked to null,
            R.string.hide_behavior_notification_center to null,
            R.string.hide_behavior_foreground_app to null,
        ),
    )
    addAll(
        page(
            SettingsDetail.MoreIslands,
            R.string.home_downloads_title to R.string.home_downloads_summary,
            R.string.charge_island to null,
            R.string.hotspot_island to R.string.ext_hotspot_summary,
            R.string.bluetooth_island to null,
            R.string.heart_rate_island to null,
            R.string.face_unlock_island to null,
            R.string.music_island to null,
            R.string.ext_screen_recorder_island to R.string.ext_screen_recorder_island_summary,
            R.string.keep_island_privacy_hint to null,
            pageSummary = R.string.settings_more_islands_desc,
        ),
    )
    addAll(page(SettingsDetail.KeepIsland))
    addAll(page(SettingsDetail.CatDen))
    addAll(page(SettingsDetail.HomeAssistant, pageSummary = R.string.ext_home_assistant_summary))

    // Section 2: App (direct root rows)
    addAll(
        page(
            SettingsDetail.Theme,
            R.string.theme_color to null,
            R.string.wallpaper to null,
            R.string.blur_effect_settings to null,
        ),
    )
    addAll(page(SettingsDetail.BackupRestore))
    add(
        SettingsIndexEntry(
            SettingsDetail.BackupRestore,
            R.string.import_original,
            SettingsCatalog.expectedPath(SettingsDetail.BackupRestore, isSelfEntry = false),
            R.string.import_original_summary,
            requiredPackage = ScopePackages.ORIGINAL_HYPERISLAND,
        ),
    )

    // Section 3: Support & advanced
    addAll(page(SettingsDetail.Advanced, pageSummary = R.string.settings_advanced_desc))
    addAll(
        page(
            SettingsDetail.DefaultConfig,
            R.string.auto_disappear to null,
            R.string.keep_until_read to R.string.keep_until_read_summary,
        ),
    )
    addAll(page(SettingsDetail.AiConfig))
    addAll(page(SettingsDetail.ToastApps, pageSummary = R.string.toast_mode_hint))
    addAll(page(SettingsDetail.HookExtension))
    add(systemAppRow(R.string.ext_lockscreen_negative_page, null, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_unlock_all_focus, R.string.ext_unlock_all_focus_summary, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_status_bar_scroll_to_top, null, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_hide_status_bar, R.string.ext_hide_status_bar_summary, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_status_bar_icons, null, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_hide_face_icon, R.string.ext_hide_face_icon_summary, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_wifi_tile_disconnect, R.string.ext_wifi_tile_disconnect_summary, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_system_ui_effect_level, R.string.ext_system_ui_effect_level_summary, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.smooth_island, R.string.smooth_island_summary, PKG_SYSTEM_UI))
    add(systemAppRow(R.string.ext_settings_entry, R.string.ext_settings_entry_summary, PKG_SETTINGS))
    add(systemAppRow(R.string.ext_clipboard_toast_conversion, R.string.ext_clipboard_toast_conversion_summary, ScopePackages.clipboardToastPackage()))
    add(systemAppRow(R.string.ext_unlock_auth, R.string.ext_unlock_auth_summary, ScopePackages.XMSF))
    add(systemAppRow(R.string.screen_recording, R.string.ext_screen_recorder_island_summary, PKG_SCREEN_RECORDER))
    add(systemAppRow(R.string.ext_screenshot, R.string.ext_screenshot_temp_hide, PKG_SCREENSHOT))
    add(systemAppRow(R.string.ext_download_manager, R.string.ext_resume_notification, PKG_DOWNLOAD_MANAGER))
    addAll(page(SettingsDetail.Preset))
    addAll(
        page(
            SettingsDetail.General,
            R.string.show_welcome to null,
            R.string.hide_desktop_icon to R.string.hide_desktop_icon_summary,
            R.string.debug_log to R.string.debug_log_summary,
        ),
    )
    add(
        SettingsIndexEntry(
            SettingsDetail.General,
            R.string.run_with_original,
            SettingsCatalog.expectedPath(SettingsDetail.General, isSelfEntry = false),
            requiredPackage = ScopePackages.ORIGINAL_HYPERISLAND,
        ),
    )
    addAll(page(SettingsDetail.DebugTools))

    addAll(
        page(
            SettingsDetail.Help,
            R.string.home_restart_action to R.string.restart_scope_summary,
            pageSummary = R.string.settings_help_group_desc,
        ),
    )
    addAll(page(SettingsDetail.Onboarding, pageSummary = R.string.open_onboarding_summary))
    addAll(page(SettingsDetail.StatusReport, pageSummary = R.string.status_report_summary))
    addAll(page(SettingsDetail.About))
    addAll(
        page(
            SettingsDetail.References,
            R.string.licenses_section to null,
        ),
    )
}
