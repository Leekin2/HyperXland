package io.github.leekin2.xhyperisland.compose.page

import androidx.annotation.StringRes
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.SettingsTileTone

internal enum class SettingsRowId {
    Appearance,
    MessageReply,
    WhenShown,
    FilterRules,
    MoreIslands,
    Advanced,
    Theme,
    Language,
    BackupRestore,
    StatusReport,
    About,
    HideBehavior,
    KeepIsland,
    CatDen,
    HomeAssistant,
    DefaultConfig,
    AiConfig,
    ToastApps,
    HookExtension,
    Preset,
    General,
    RestartScope,
    DebugTools,
    References,
}

internal data class SettingsRowSpec(
    val id: SettingsRowId,
    @StringRes val title: Int,
    val detail: SettingsDetail? = null,
    val tone: SettingsTileTone? = null,
)

/** Single source of truth for Settings navigation structure, shared by UI and tests. */
internal object SettingsCatalog {

    val rootCards: List<List<SettingsRowSpec>> = listOf(
        listOf(
            SettingsRowSpec(SettingsRowId.Appearance, R.string.home_appearance, SettingsDetail.Appearance, SettingsTileTone.Appearance),
            SettingsRowSpec(SettingsRowId.MessageReply, R.string.settings_messages_reply, SettingsDetail.MessageReply, SettingsTileTone.Messages),
            SettingsRowSpec(SettingsRowId.WhenShown, R.string.settings_when_shown, SettingsDetail.Other, SettingsTileTone.WhenShown),
            SettingsRowSpec(SettingsRowId.FilterRules, R.string.settings_filters, SettingsDetail.FilterRules, SettingsTileTone.Filters),
        ),
        listOf(
            SettingsRowSpec(SettingsRowId.MoreIslands, R.string.more_islands, SettingsDetail.MoreIslands, SettingsTileTone.MoreIslands),
            SettingsRowSpec(SettingsRowId.Advanced, R.string.settings_advanced, SettingsDetail.Advanced, SettingsTileTone.Advanced),
        ),
        listOf(
            SettingsRowSpec(SettingsRowId.Theme, R.string.settings_app_theme, SettingsDetail.Theme, SettingsTileTone.Theme),
            SettingsRowSpec(SettingsRowId.Language, R.string.language, detail = null, tone = SettingsTileTone.Language),
            SettingsRowSpec(SettingsRowId.BackupRestore, R.string.backup_restore, SettingsDetail.BackupRestore, SettingsTileTone.Backup),
            SettingsRowSpec(SettingsRowId.StatusReport, R.string.status_report, SettingsDetail.StatusReport, SettingsTileTone.StatusReport),
            SettingsRowSpec(SettingsRowId.About, R.string.about, SettingsDetail.About, SettingsTileTone.About),
        ),
    )

    val whenShownRows: List<SettingsRowSpec> = listOf(
        SettingsRowSpec(SettingsRowId.HideBehavior, R.string.settings_hide_rules, SettingsDetail.HideBehavior),
    )

    val moreIslandsDetailRows: List<SettingsRowSpec> = listOf(
        SettingsRowSpec(SettingsRowId.KeepIsland, R.string.always_on_island, SettingsDetail.KeepIsland, SettingsTileTone.WhenShown),
        SettingsRowSpec(SettingsRowId.CatDen, R.string.cat_den_title, SettingsDetail.CatDen, SettingsTileTone.Appearance),
        SettingsRowSpec(SettingsRowId.HomeAssistant, R.string.ext_home_assistant, SettingsDetail.HomeAssistant, SettingsTileTone.Theme),
    )

    val advancedRows: List<SettingsRowSpec> = listOf(
        SettingsRowSpec(SettingsRowId.DefaultConfig, R.string.settings_default_island, SettingsDetail.DefaultConfig, SettingsTileTone.Appearance),
        SettingsRowSpec(SettingsRowId.AiConfig, R.string.ai_summary, SettingsDetail.AiConfig, SettingsTileTone.StatusReport),
        SettingsRowSpec(SettingsRowId.ToastApps, R.string.toast_mode, SettingsDetail.ToastApps, SettingsTileTone.Messages),
        SettingsRowSpec(SettingsRowId.HookExtension, R.string.hook_extension, SettingsDetail.HookExtension, SettingsTileTone.MoreIslands),
        SettingsRowSpec(SettingsRowId.Preset, R.string.preset_page_title, SettingsDetail.Preset, SettingsTileTone.Backup),
        SettingsRowSpec(SettingsRowId.General, R.string.general_settings, SettingsDetail.General, SettingsTileTone.Advanced),
        SettingsRowSpec(SettingsRowId.RestartScope, R.string.home_restart_action, detail = null, tone = SettingsTileTone.WhenShown),
        SettingsRowSpec(SettingsRowId.DebugTools, R.string.settings_developer_tools, SettingsDetail.DebugTools, SettingsTileTone.Filters),
    )

    val aboutRows: List<SettingsRowSpec> = listOf(
        SettingsRowSpec(SettingsRowId.References, R.string.about_sources_licenses, SettingsDetail.References),
    )

    /** Parent headings (outermost first) leading to each reachable [SettingsDetail]. */
    fun parentHeadingsByDetail(): Map<SettingsDetail, List<Int>> = buildMap {
        rootCards.flatten().forEach { row ->
            row.detail?.let { put(it, emptyList()) }
        }
        whenShownRows.forEach { row ->
            row.detail?.let { put(it, listOf(R.string.settings_when_shown)) }
        }
        moreIslandsDetailRows.forEach { row ->
            row.detail?.let { put(it, listOf(R.string.more_islands)) }
        }
        advancedRows.forEach { row ->
            row.detail?.let { put(it, listOf(R.string.settings_advanced)) }
        }
        aboutRows.forEach { row ->
            row.detail?.let { put(it, listOf(R.string.about)) }
        }
    }

    /** Primary row title shown for each reachable [SettingsDetail]. */
    fun titleByDetail(): Map<SettingsDetail, Int> = buildMap {
        (rootCards.flatten() + whenShownRows + moreIslandsDetailRows + advancedRows + aboutRows).forEach { row ->
            row.detail?.let { put(it, row.title) }
        }
    }

    /** Full path to show for an entry belonging to [detail] (either the page itself or a row inside it). */
    fun expectedPath(detail: SettingsDetail, isSelfEntry: Boolean): List<Int> {
        val parents = parentHeadingsByDetail().getValue(detail)
        val selfTitle = titleByDetail().getValue(detail)
        return if (isSelfEntry) {
            parents.ifEmpty { listOf(R.string.nav_settings) }
        } else {
            parents + selfTitle
        }
    }
}
