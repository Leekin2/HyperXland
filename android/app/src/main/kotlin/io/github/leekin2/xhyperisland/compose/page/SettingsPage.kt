package io.github.leekin2.xhyperisland.compose.page

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.AppLocaleController
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.CollapsingPage
import io.github.leekin2.xhyperisland.compose.component.PageDropdownPreference
import io.github.leekin2.xhyperisland.compose.component.PageSearchField
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.SettingsIconTile
import io.github.leekin2.xhyperisland.compose.component.SettingsTileActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.SettingsTileTone
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.leftToRight
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.data.AppLanguages
import io.github.leekin2.xhyperisland.data.ScopePackages
import io.github.leekin2.xhyperisland.data.SettingsSearch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.Image
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Reply
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Translate
import top.yukonga.miuix.kmp.icon.symbol.Tune

internal enum class SettingsDetail {
    Appearance,
    Theme,
    HideBehavior,
    DefaultConfig,
    AiConfig,
    MessageReply,
    General,
    Other,
    References,
    BackupRestore,
    FilterRules,
    KeepIsland,
    CatDen,
    MoreIslands,
    HookExtension,
    HomeAssistant,
    Onboarding,
    Preset,
    DebugTools,
    StatusReport,
    Advanced,
    ToastApps,
    About,
}

@Composable
internal fun SettingsPage(
    prefs: FlutterPrefsRepository,
    onOpenDetail: (SettingsDetail) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()

    CollapsingPage(
        title = stringResource(R.string.nav_settings),
        horizontalContentPadding = 14.dp,
        topBarContent = {
            PageSearchField(
                label = stringResource(R.string.settings_search),
                query = query,
                onQueryChange = { query = it },
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
            )
        },
    ) {
        if (searching) {
            item(key = "search_results") { SettingsSearchResults(query, onOpenDetail) }
        } else {
            settingsCards(onOpenDetail)
        }
    }
}

private fun LazyListScope.settingsCards(
    onOpenDetail: (SettingsDetail) -> Unit,
) {
    SettingsCatalog.rootCards.forEachIndexed { index, cardRows ->
        item(key = "settings_card_$index") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                cardRows.forEach { row ->
                    val tone = row.tone ?: SettingsTileTone.Advanced
                    val icon = rowIcon(row.id)
                    when (row.id) {
                        SettingsRowId.Language -> LanguageTileRow(icon = icon, tone = tone)
                        SettingsRowId.About -> SettingsTileActionWithArrow(
                            title = stringResource(row.title),
                            icon = icon,
                            tone = tone,
                            endValue = leftToRight(BuildConfig.VERSION_NAME),
                            onClick = { onOpenDetail(SettingsDetail.About) },
                        )
                        else -> row.detail?.let { detail ->
                            SettingsTileActionWithArrow(
                                title = stringResource(row.title),
                                icon = icon,
                                tone = tone,
                                onClick = { onOpenDetail(detail) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun rowIcon(id: SettingsRowId): ImageVector = when (id) {
    SettingsRowId.Appearance -> MiuixIcons.Symbol.Image.imageVector
    SettingsRowId.MessageReply -> MiuixIcons.Symbol.Reply.imageVector
    SettingsRowId.WhenShown -> MiuixIcons.Symbol.Show.imageVector
    SettingsRowId.FilterRules -> MiuixIcons.Symbol.Blocklist.imageVector
    SettingsRowId.MoreIslands -> MiuixIcons.Symbol.Add.imageVector
    SettingsRowId.Advanced -> MiuixIcons.Symbol.Tune.imageVector
    SettingsRowId.Theme -> MiuixIcons.Symbol.Theme.imageVector
    SettingsRowId.Language -> MiuixIcons.Symbol.Translate.imageVector
    SettingsRowId.BackupRestore -> MiuixIcons.Symbol.Backup.imageVector
    SettingsRowId.StatusReport -> MiuixIcons.Symbol.Ok.imageVector
    SettingsRowId.About -> MiuixIcons.Symbol.Info.imageVector
    else -> MiuixIcons.Symbol.Info.imageVector
}

@Composable
private fun SettingsSearchResults(
    query: String,
    onOpenDetail: (SettingsDetail) -> Unit,
) {
    val context = LocalContext.current
    val entries = remember(context) {
        val packages = SettingsIndex.mapNotNull { it.requiredPackage }.distinct()
        val installed = ScopePackages.installed(context, packages)
        val globalRom = ScopePackages.isGlobalRom()
        SettingsIndex.filter { ScopePackages.visible(listOfNotNull(it.requiredPackage), installed, globalRom) }
    }
    val texts = entries.map { entry ->
        listOf(stringResource(entry.title), entry.summary?.let { stringResource(it) }.orEmpty()) +
            entry.path.map { stringResource(it) }
    }
    val matches = remember(query, texts) {
        entries.indices
            .mapNotNull { index -> SettingsSearch.rank(query, texts[index])?.let { it to index } }
            .sortedBy { it.first }
            .map { it.second }
    }
    val languageMatches = SettingsSearch.rank(query, listOf(stringResource(R.string.language))) != null
    AppCard(modifier = Modifier.fillMaxWidth()) {
        if (languageMatches) {
            LanguageTileRow(
                icon = MiuixIcons.Symbol.Translate.imageVector,
                tone = SettingsTileTone.Language,
            )
        }
        matches.forEach { index ->
            val entry = entries[index]
            SettingsActionWithArrow(
                title = texts[index].first(),
                summary = entry.path.map { stringResource(it) }.joinToString(PATH_SEPARATOR),
            ) { onOpenDetail(entry.detail) }
        }
        if (!languageMatches && matches.isEmpty()) {
            BasicComponent(title = stringResource(R.string.settings_search_empty))
        }
    }
}

@Composable
private fun LanguageTileRow(
    icon: ImageVector,
    tone: SettingsTileTone,
) {
    val context = LocalContext.current
    val languages = AppLanguages.all
    val selected = AppLocaleController.selected(context)
    PageDropdownPreference(
        title = stringResource(R.string.language),
        items = listOf(stringResource(R.string.follow_system)) + languages.map { it.name },
        selectedIndex = languages.indexOfFirst { it.tag == selected } + 1,
        startAction = {
            SettingsIconTile(
                icon = icon,
                tone = tone,
                modifier = Modifier.padding(end = 14.dp),
            )
        },
    ) { index ->
        AppLocaleController.choose(context, languages.getOrNull(index - 1)?.tag.orEmpty())
    }
}

// The character mirrors itself in right-to-left text.
private const val PATH_SEPARATOR = " \u203A "
