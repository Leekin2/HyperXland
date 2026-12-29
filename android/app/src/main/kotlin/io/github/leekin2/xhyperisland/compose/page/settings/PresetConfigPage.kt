package io.github.leekin2.xhyperisland.compose.page.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.findViewTreeNavigationEventDispatcherOwner
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppBottomSheet
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.AppModalIconButton
import io.github.leekin2.xhyperisland.compose.component.AppTextField
import io.github.leekin2.xhyperisland.compose.component.ConfigSectionTree
import io.github.leekin2.xhyperisland.compose.component.DetailGridPage
import io.github.leekin2.xhyperisland.compose.component.LocalAppModalIsTopmost
import io.github.leekin2.xhyperisland.compose.component.PageSearchField
import io.github.leekin2.xhyperisland.compose.component.PageTopBarIconButton
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.uiGlassBackdrop
import io.github.leekin2.xhyperisland.compose.data.ConfigPreset
import io.github.leekin2.xhyperisland.compose.data.ConfigSection
import io.github.leekin2.xhyperisland.compose.data.ConfigSectionGroups
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledAppsRepository
import io.github.leekin2.xhyperisland.compose.data.PRESET_AUTHOR_MAX
import io.github.leekin2.xhyperisland.compose.data.PRESET_CONTENT_MAX
import io.github.leekin2.xhyperisland.compose.data.PRESET_TITLE_MAX
import io.github.leekin2.xhyperisland.compose.data.PresetStore
import io.github.leekin2.xhyperisland.compose.data.findConfigSection
import io.github.leekin2.xhyperisland.compose.data.parseAppConfigLeafId
import io.github.leekin2.xhyperisland.compose.theme.uiGlassPopupVisuals
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val PresetCardHeight = 144.dp
private val PresetCardWideExtraHeight = 28.dp
private val PresetWideScreenMinWidth = 600.dp
private const val PresetWidePortraitColumns = 3
private const val PresetWideLandscapeColumns = 4
private val PresetWideCardMaxWidth = 480.dp
private val PresetPhoneColumns = GridCells.Adaptive(minSize = 128.dp)

private fun presetGridColumns(widthDp: Int, heightDp: Int): GridCells {
    if (minOf(widthDp, heightDp).dp < PresetWideScreenMinWidth) return PresetPhoneColumns
    val base = if (widthDp < heightDp) PresetWidePortraitColumns else PresetWideLandscapeColumns
    val needed = ceil((widthDp - 32) / PresetWideCardMaxWidth.value).toInt()
    return GridCells.Fixed(maxOf(base, needed))
}

@Composable
private fun ResetConfigDialog(
    show: Boolean,
    sections: List<ConfigSection>,
    counts: Map<String, Int>,
    onDismiss: () -> Unit,
    onApply: (Set<String>) -> Unit,
) {
    var selected by remember(show) { mutableStateOf(emptySet<String>()) }
    AppDialog(
        show = show,
        title = stringResource(R.string.preset_reset_config),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.preset_reset_summary))
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                item {
                    ConfigSectionTree(
                        sections = sections,
                        selectedLeafIds = selected,
                        onSelectedLeafIdsChange = { selected = it },
                        counts = counts,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionButton(
                    onClick = { onApply(selected) },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { Text(stringResource(R.string.apply)) }
                AppActionButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

private enum class PresetSheetView { Detail, Content, Editor }

@Composable
internal fun PresetConfigPage(
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    val wideScreen = minOf(screenWidthDp, screenHeightDp).dp >= PresetWideScreenMinWidth
    val presetColumns = remember(screenWidthDp, screenHeightDp) {
        presetGridColumns(screenWidthDp, screenHeightDp)
    }
    val snackbarState = remember { SnackbarHostState() }
    var configRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val removeListener = prefs.addChangeListener { configRevision++ }
        onDispose { removeListener() }
    }
    val sectionTree by produceState(ConfigSectionGroups, configRevision) {
        value = withContext(Dispatchers.IO) { PresetStore.appConfigSectionTree(context) }
    }
    val sectionCounts by produceState(emptyMap<String, Int>(), configRevision) {
        value = withContext(Dispatchers.IO) { PresetStore.sectionKeyCounts(context) }
    }
    LaunchedEffect(sectionTree) {
        val repository = InstalledAppsRepository(context.applicationContext)
        sectionTree.flatMap { it.leafIds }
            .mapNotNull { parseAppConfigLeafId(it)?.second }.distinct().forEach { packageName ->
                withContext(Dispatchers.IO) { repository.loadIcon(packageName) }
                delay(16)
            }
    }

    var reload by remember { mutableIntStateOf(0) }
    val localPresets = remember(reload, context) {
        PresetStore.loadLocal(context).sortedByDescending { it.createdAt }
    }

    fun importFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
        val preset = text?.takeIf { it.isNotBlank() }
            ?.let { runCatching { ConfigPreset.fromJson(JSONObject(it)) }.getOrNull() }
            ?.takeIf { it.title.isNotBlank() }
        when {
            text.isNullOrBlank() -> scope.launch {
                snackbarState.showText(context.getString(R.string.preset_import_empty))
            }
            preset == null -> scope.launch {
                snackbarState.showText(context.getString(R.string.preset_import_failed))
            }
            else -> {
                val local = preset.copy(
                    id = UUID.randomUUID().toString(),
                    createdAt = System.currentTimeMillis(),
                )
                PresetStore.saveLocal(context, local)
                reload++
                scope.launch {
                    snackbarState.showText(context.getString(R.string.preset_import_success, local.title))
                }
            }
        }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val keyword = searchQuery.trim()
    val filteredPresets = remember(localPresets, keyword) {
        if (keyword.isBlank()) localPresets else localPresets.filter { it.matchesQuery(keyword) }
    }

    var showNewSheet by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var applyTarget by remember { mutableStateOf<ConfigPreset?>(null) }
    var applySheetShown by remember { mutableStateOf(false) }
    var modifyTarget by remember { mutableStateOf<ConfigPreset?>(null) }
    var modifySheetShown by remember { mutableStateOf(false) }
    var appliedCount by remember { mutableStateOf<Int?>(null) }
    var sheetMessage by remember { mutableStateOf<String?>(null) }

    val newConfigLabel = stringResource(R.string.preset_new_config)
    val importLabel = stringResource(R.string.import_from_clipboard)
    val resetLabel = stringResource(R.string.preset_reset_config)
    val menuLabel = stringResource(R.string.list_actions)
    val emptyLabel = stringResource(
        if (localPresets.isEmpty()) R.string.preset_list_empty else R.string.preset_no_match,
    )
    val menuAnchor = rememberGlassPopupAnchor()
    var menuExpanded by remember { mutableStateOf(false) }
    val menuEntries = remember(newConfigLabel, importLabel, resetLabel) {
        listOf(
            DropdownEntry(
                items = listOf(
                    DropdownItem(text = newConfigLabel, onClick = { showNewSheet = true }),
                    DropdownItem(text = importLabel, onClick = { importFromClipboard() }),
                    DropdownItem(text = resetLabel, onClick = { showResetDialog = true }),
                ),
            ),
        )
    }

    DetailGridPage(
        title = stringResource(R.string.preset_page_title),
        onBack = onBack,
        columns = presetColumns,
        actions = {
            val hapticFeedback = LocalHapticFeedback.current
            PageTopBarIconButton(
                onClick = {
                    menuExpanded = true
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                },
                modifier = Modifier.glassPopupAnchor(
                    anchor = menuAnchor,
                    cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                ),
            ) {
                Icon(
                    MiuixIcons.Symbol.More.imageVector,
                    menuLabel,
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.glassPopupAnchorContent(menuAnchor),
                )
            }
        },
        topBarContent = {
            PageSearchField(
                label = stringResource(R.string.preset_search),
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
            )
        },
        snackbarHost = { AppSnackbarHost(snackbarState) },
        overlay = {
            GlassIconDropdownMenu(
                show = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                anchor = menuAnchor,
                anchorContent = { Icon(MiuixIcons.Symbol.More.imageVector, menuLabel, tint = MiuixTheme.colorScheme.onSurface) },
                entries = menuEntries,
                backdrop = uiGlassBackdrop(),
                visuals = uiGlassPopupVisuals(),
                collapseOnSelection = true,
            )
        },
    ) {
        items(filteredPresets, key = { it.id }) { preset ->
            PresetConfigCard(
                preset = preset,
                wide = wideScreen,
                onClick = {
                    applyTarget = preset
                    applySheetShown = true
                },
            )
        }
        if (filteredPresets.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = emptyLabel,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    NewPresetBottomSheet(
        show = showNewSheet,
        sectionTree = sectionTree,
        sectionCounts = sectionCounts,
        onDismiss = { showNewSheet = false },
        onSave = { title, content, author, selectedLeafIds ->
            val preset = ConfigPreset(
                id = UUID.randomUUID().toString(),
                title = title,
                content = content,
                author = author,
                createdAt = System.currentTimeMillis(),
                sections = PresetStore.snapshot(context, selectedLeafIds),
            )
            PresetStore.saveLocal(context, preset)
            reload++
            showNewSheet = false
        },
    )

    ResetConfigDialog(
        show = showResetDialog,
        sections = sectionTree,
        counts = sectionCounts,
        onDismiss = { showResetDialog = false },
        onApply = { selected ->
            PresetStore.reset(context, selected)
            showResetDialog = false
            scope.launch { snackbarState.showText(context.getString(R.string.preset_reset_success)) }
        },
    )

    applyTarget?.let { preset ->
        ApplyPresetBottomSheet(
            show = applySheetShown,
            preset = preset,
            onDismiss = { applySheetShown = false },
            onDismissFinished = {
                applyTarget = null
                appliedCount?.let { count ->
                    appliedCount = null
                    scope.launch {
                        snackbarState.showText(context.getString(R.string.preset_applied_count, count))
                    }
                }
                sheetMessage?.let { message ->
                    sheetMessage = null
                    scope.launch { snackbarState.showText(message) }
                }
            },
            onDeleteConfirmed = {
                PresetStore.deleteLocal(context, preset.id)
                reload++
                applySheetShown = false
            },
            onModifyRequest = { target ->
                modifyTarget = target
                modifySheetShown = true
                applySheetShown = false
            },
            onCopy = { target ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText(target.title, target.toJson().toString(2)),
                )
                sheetMessage = context.getString(R.string.preset_copy_success)
                applySheetShown = false
            },
            onApply = { effective, selectedSectionIds ->
                PresetStore.apply(context, effective, selectedSectionIds)
                appliedCount = effective.sections
                    .filterKeys { it in selectedSectionIds }
                    .values
                    .sumOf { it.length() }
                applySheetShown = false
            },
            onSaveContent = { updated ->
                PresetStore.saveLocal(context, updated)
                reload++
            },
        )
    }

    modifyTarget?.let { target ->
        NewPresetBottomSheet(
            show = modifySheetShown,
            sectionTree = sectionTree,
            sectionCounts = sectionCounts,
            initial = target,
            titleRes = R.string.preset_modify_config,
            onDismiss = { modifySheetShown = false },
            onSave = { title, content, author, selectedLeafIds ->
                PresetStore.saveLocal(
                    context,
                    target.copy(
                        title = title,
                        content = content,
                        author = author,
                        sections = PresetStore.snapshot(context, selectedLeafIds),
                    ),
                )
                reload++
                modifySheetShown = false
                scope.launch {
                    snackbarState.showText(context.getString(R.string.preset_modify_success, title))
                }
            },
        )
    }
}

@Composable
internal fun PresetConfigCard(
    preset: ConfigPreset,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val createdLabel = remember(preset.createdAt) { formatPresetTime(preset.createdAt) }
    AppCard(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (wide) PresetCardHeight + PresetCardWideExtraHeight else PresetCardHeight),
        showIndication = true,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (wide) PresetCardHeight + PresetCardWideExtraHeight else PresetCardHeight)
                .padding(16.dp),
        ) {
            Text(
                text = preset.title,
                style = MiuixTheme.textStyles.headline2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurfaceContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = preset.content,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = if (wide) 3 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PresetMetaItem(
                    icon = MiuixIcons.Symbol.Contacts.imageVector.takeIf { preset.author.isNotBlank() },
                    text = preset.author.ifBlank { createdLabel },
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

@Composable
private fun PresetMetaItem(
    icon: ImageVector?,
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let {
            Icon(
                imageVector = it,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun sheetBottomPadding(extra: Dp = 12.dp): Dp {
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return extra + navBar
}

@Composable
private fun presetSheetColor(): Color =
    if (isDarkTheme()) MiuixTheme.colorScheme.surfaceContainer
    else MiuixTheme.colorScheme.secondaryVariant

@Composable
private fun presetSurfaceColor(): Color =
    if (isDarkTheme()) MiuixTheme.colorScheme.secondaryVariant
    else MiuixTheme.colorScheme.surfaceContainer

@Composable
private fun presetSurfaceContentColor(): Color =
    if (isDarkTheme()) MiuixTheme.colorScheme.onSecondaryVariant
    else MiuixTheme.colorScheme.onSurfaceContainer

@Composable
private fun presetCardColors() = CardDefaults.defaultColors(
    color = presetSurfaceColor(),
    contentColor = presetSurfaceContentColor(),
)

@Composable
private fun presetButtonColors() = ButtonDefaults.buttonColors(
    color = presetSurfaceColor(),
    contentColor = presetSurfaceContentColor(),
)

@Composable
private fun presetTextFieldColors() = TextFieldDefaults.textFieldColors(
    backgroundColor = presetSurfaceColor(),
    labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
)

@Composable
private fun PresetConfirmDialog(
    show: Boolean,
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppDialog(
        show = show,
        title = title,
        summary = message,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppActionButton(
                onClick = onConfirm,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                Text(stringResource(R.string.confirm))
            }
            AppActionButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
private fun NewPresetBottomSheet(
    show: Boolean,
    sectionTree: List<ConfigSection>,
    sectionCounts: Map<String, Int>,
    onDismiss: () -> Unit,
    onSave: (title: String, content: String, author: String, selectedLeafIds: Set<String>) -> Unit,
    initial: ConfigPreset? = null,
    @StringRes titleRes: Int = R.string.preset_new_config,
) {
    var titleInput by remember(show, initial) { mutableStateOf(initial?.title.orEmpty()) }
    var contentInput by remember(show, initial) { mutableStateOf(initial?.content.orEmpty()) }
    var authorInput by remember(show, initial) { mutableStateOf(initial?.author.orEmpty()) }
    var selectedLeafIds by remember(show, initial) {
        mutableStateOf(initial?.sections?.keys?.toSet() ?: emptySet<String>())
    }

    val canSave = titleInput.isNotBlank() && selectedLeafIds.isNotEmpty()
    fun save() {
        onSave(titleInput.trim(), contentInput.trim(), authorInput.trim(), selectedLeafIds)
    }

    AppBottomSheet(
        show = show,
        title = stringResource(titleRes),
        backgroundColor = presetSheetColor(),
        insideMargin = DpSize(12.dp, 0.dp),
        startAction = {
            AppModalIconButton(onClick = onDismiss) {
                Icon(MiuixIcons.Symbol.Close1.imageVector, contentDescription = stringResource(R.string.close))
            }
        },
        endAction = {
            AppModalIconButton(onClick = ::save, enabled = canSave) {
                Icon(MiuixIcons.Symbol.Ok.imageVector, contentDescription = stringResource(R.string.save))
            }
        },
        onDismissRequest = onDismiss,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = sheetBottomPadding(16.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SmallTitle(stringResource(R.string.preset_info_section))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppTextField(
                        value = titleInput,
                        onValueChange = { if (it.length <= PRESET_TITLE_MAX) titleInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.field_title),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        colors = presetTextFieldColors(),
                    )
                    AppTextField(
                        value = contentInput,
                        onValueChange = { if (it.length <= PRESET_CONTENT_MAX) contentInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.preset_field_content),
                        useLabelAsPlaceholder = true,
                        singleLine = false,
                        maxLines = 3,
                        colors = presetTextFieldColors(),
                    )
                    AppTextField(
                        value = authorInput,
                        onValueChange = { if (it.length <= PRESET_AUTHOR_MAX) authorInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.preset_field_author),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        colors = presetTextFieldColors(),
                    )
                }
            }
            item {
                SmallTitle(stringResource(R.string.config))
                AppCard(modifier = Modifier.fillMaxWidth(), colors = presetCardColors()) {
                    ConfigSectionTree(
                        sections = sectionTree,
                        selectedLeafIds = selectedLeafIds,
                        onSelectedLeafIdsChange = { selectedLeafIds = it },
                        counts = sectionCounts,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppActionButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        colors = presetButtonColors(),
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                    AppActionButton(
                        onClick = ::save,
                        enabled = canSave,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(stringResource(R.string.save))
                    }
                }
            }
        }
    }
}

@Composable
private fun ApplyPresetBottomSheet(
    show: Boolean,
    preset: ConfigPreset,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onDeleteConfirmed: () -> Unit,
    onModifyRequest: (ConfigPreset) -> Unit,
    onCopy: (ConfigPreset) -> Unit,
    onApply: (ConfigPreset, Set<String>) -> Unit,
    onSaveContent: (ConfigPreset) -> Unit,
) {
    val context = LocalContext.current

    var editedPreset by remember(preset) { mutableStateOf<ConfigPreset?>(null) }
    var showDeleteConfirm by remember(preset) { mutableStateOf(false) }

    var view by remember(preset) { mutableStateOf(PresetSheetView.Detail) }
    var savedMessage by remember(preset) { mutableStateOf(false) }
    val draft = remember(preset) { mutableStateMapOf<String, String>() }
    var selectedEntry by remember(preset) { mutableStateOf<String?>(null) }
    var deletedKeys by remember(preset) { mutableStateOf(emptySet<String>()) }
    var editingEntry by remember(preset) { mutableStateOf<String?>(null) }
    var editingText by remember(preset) { mutableStateOf("") }

    val effective = editedPreset ?: preset
    val includedIds = remember(effective) {
        effective.sections.filterValues { it.length() > 0 }.keys.toList()
    }
    var selectedIds by remember(effective) { mutableStateOf(includedIds.toSet()) }
    val sectionTree by produceState(emptyList<ConfigSection>(), includedIds) {
        value = withContext(Dispatchers.IO) {
            PresetStore.presetSectionTree(context, includedIds.toSet())
        }
    }
    val sectionCounts = remember(effective) {
        effective.sections.mapValues { (id, values) -> appSectionCount(id, values) }
    }
    val createdLabel = remember(preset.createdAt) { formatPresetTime(preset.createdAt) }

    fun openContent() {
        draft.clear()
        effective.sections.forEach { (sectionId, values) ->
            values.keys().forEach { key ->
                draft[draftKey(sectionId, key)] = displayValue(values.opt(key))
            }
        }
        savedMessage = false
        view = PresetSheetView.Content
    }

    AppBottomSheet(
        show = show,
        title = preset.title.ifBlank { stringResource(R.string.preset_page_title) },
        backgroundColor = presetSheetColor(),
        insideMargin = DpSize(12.dp, 0.dp),
        startAction = {
            AppModalIconButton(onClick = onDismiss) {
                Icon(MiuixIcons.Symbol.Close1.imageVector, contentDescription = stringResource(R.string.close))
            }
        },
        endAction = {
            if (view == PresetSheetView.Detail) {
                AppModalIconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Delete.imageVector,
                        contentDescription = stringResource(R.string.preset_delete),
                        tint = MiuixTheme.colorScheme.error,
                    )
                }
            }
        },
        onDismissRequest = {
            if (view == PresetSheetView.Detail) onDismiss() else view = PresetSheetView.Detail
        },
        onDismissFinished = onDismissFinished,
    ) {
        ContentBackInterceptor(enabled = show && LocalAppModalIsTopmost.current && view != PresetSheetView.Detail) {
            view = if (view == PresetSheetView.Editor) PresetSheetView.Content else PresetSheetView.Detail
        }
        AnimatedContent(
            targetState = view,
            transitionSpec = {
                if (targetState.ordinal > initialState.ordinal) {
                    (slideInHorizontally { it } + fadeIn(tween(300, easing = FastOutSlowInEasing))) togetherWith
                        (slideOutHorizontally { -it / 3 } + fadeOut(tween(200, easing = FastOutSlowInEasing)))
                } else {
                    (slideInHorizontally { -it / 3 } + fadeIn(tween(300, easing = FastOutSlowInEasing))) togetherWith
                        (slideOutHorizontally { it } + fadeOut(tween(200, easing = FastOutSlowInEasing)))
                }
            },
            modifier = Modifier.fillMaxWidth(),
            label = "presetSheetContent",
        ) { targetView ->
            when (targetView) {
                PresetSheetView.Editor -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 600.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = sheetBottomPadding(16.dp)),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        AppTextField(
                            value = editingText,
                            onValueChange = { editingText = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            label = editingEntry?.substringAfter('|').orEmpty(),
                            useLabelAsPlaceholder = true,
                            singleLine = false,
                            minLines = 2,
                            colors = presetTextFieldColors(),
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AppActionButton(
                                onClick = {
                                    view = PresetSheetView.Content
                                    editingEntry = null
                                },
                                modifier = Modifier.weight(1f),
                                colors = presetButtonColors(),
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                            AppActionButton(
                                onClick = {
                                    editingEntry?.let { ref -> draft[ref] = editingText }
                                    view = PresetSheetView.Content
                                    editingEntry = null
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) {
                                Text(stringResource(R.string.save))
                            }
                        }
                    }
                }
                PresetSheetView.Content -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 600.dp),
                    contentPadding = PaddingValues(top = 4.dp, bottom = sheetBottomPadding(16.dp)),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    effective.sections.filterValues { it.length() > 0 }.forEach { (sectionId, values) ->
                        item(key = "title_$sectionId") {
                            Text(
                                text = configSectionTitle(sectionId),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 28.dp, vertical = 8.dp),
                                style = MiuixTheme.textStyles.subtitle,
                                color = MiuixTheme.colorScheme.onBackgroundVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        item(key = "card_$sectionId") {
                            AppCard(modifier = Modifier.fillMaxWidth(), colors = presetCardColors()) {
                                Column {
                                    values.keys().forEach { key ->
                                        val draftRef = draftKey(sectionId, key)
                                        if (draftRef in deletedKeys) return@forEach
                                        key(draftRef) {
                                            ContentEntryRow(
                                                entryKey = key,
                                                value = draft[draftRef] ?: displayValue(values.opt(key)),
                                                onSelect = { selectedEntry = draftRef },
                                                onValueChange = { draft[draftRef] = it },
                                            )
                                            AnimatedVisibility(
                                                visible = selectedEntry == draftRef,
                                                enter = fadeIn() + expandVertically(),
                                                exit = fadeOut() + shrinkVertically(),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    AppActionButton(
                                                        onClick = {
                                                            deletedKeys = deletedKeys + draftRef
                                                            selectedEntry = null
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                        colors = ButtonDefaults.buttonColors(
                                                            color = presetSheetColor(),
                                                            contentColor = MiuixTheme.colorScheme.error,
                                                        ),
                                                    ) {
                                                        Text(stringResource(R.string.preset_delete), textAlign = TextAlign.Center)
                                                    }
                                                    AppActionButton(
                                                        onClick = {
                                                            editingEntry = draftRef
                                                            editingText = prettyJson(
                                                                draft[draftRef] ?: displayValue(values.opt(key)),
                                                            )
                                                            view = PresetSheetView.Editor
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                        colors = ButtonDefaults.buttonColors(
                                                            color = presetSheetColor(),
                                                            contentColor = MiuixTheme.colorScheme.onBackground,
                                                        ),
                                                    ) {
                                                        Text(stringResource(R.string.preset_edit), textAlign = TextAlign.Center)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            savedMessage.takeIf { it }?.let {
                                Text(
                                    text = stringResource(R.string.saved),
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AppActionButton(
                                    onClick = { view = PresetSheetView.Detail },
                                    modifier = Modifier.weight(1f),
                                    colors = presetButtonColors(),
                                ) {
                                    Text(stringResource(R.string.back))
                                }
                                AppActionButton(
                                    onClick = {
                                        val updated = buildEdited(effective, draft, deletedKeys)
                                        editedPreset = updated
                                        onSaveContent(updated)
                                        savedMessage = true
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(stringResource(R.string.save))
                                }
                            }
                        }
                    }
                }
                PresetSheetView.Detail -> {
                    val detailRows = ArrayList<Pair<String, String>>()
                    if (preset.content.isNotBlank()) {
                        detailRows += stringResource(R.string.preset_field_description) to preset.content
                    }
                    if (createdLabel.isNotBlank()) {
                        detailRows += stringResource(R.string.preset_field_time) to createdLabel
                    }

                    val detailLabelStyle = MiuixTheme.textStyles.body1
                    val textMeasurer = rememberTextMeasurer()
                    val density = LocalDensity.current
                    val detailLabelWidth = remember(
                        detailRows.joinToString("|") { it.first },
                        detailLabelStyle,
                        density,
                    ) {
                        val widest = detailRows.maxOfOrNull { row ->
                            textMeasurer.measure("${row.first}:", detailLabelStyle).size.width
                        } ?: 0
                        with(density) { widest.toDp() } + 2.dp
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 600.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = sheetBottomPadding(16.dp)),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (detailRows.isNotEmpty()) {
                            item {
                                AppCard(modifier = Modifier.fillMaxWidth(), colors = presetCardColors()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        detailRows.forEach { (label, value) ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.Top,
                                            ) {
                                                Text(
                                                    text = "$label:",
                                                    modifier = Modifier.width(detailLabelWidth),
                                                    style = detailLabelStyle,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    maxLines = 1,
                                                )
                                                Spacer(Modifier.width(16.dp))
                                                Text(
                                                    text = value,
                                                    modifier = Modifier.weight(1f),
                                                    style = detailLabelStyle,
                                                    color = MiuixTheme.colorScheme.onSurfaceContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (sectionTree.isNotEmpty()) {
                            item {
                                AppCard(modifier = Modifier.fillMaxWidth(), colors = presetCardColors()) {
                                    ConfigSectionTree(
                                        sections = sectionTree,
                                        selectedLeafIds = selectedIds,
                                        onSelectedLeafIdsChange = { selectedIds = it },
                                        counts = sectionCounts,
                                    )
                                }
                            }
                        }
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                AppActionButton(
                                    onClick = { onModifyRequest(effective) },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = presetButtonColors(),
                                ) {
                                    Text(stringResource(R.string.preset_modify_config), textAlign = TextAlign.Center)
                                }
                                if (includedIds.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        AppActionButton(
                                            onClick = ::openContent,
                                            modifier = Modifier.weight(1f),
                                            colors = presetButtonColors(),
                                        ) {
                                            Text(stringResource(R.string.preset_edit), textAlign = TextAlign.Center)
                                        }
                                        AppActionButton(
                                            onClick = { onCopy(effective) },
                                            modifier = Modifier.weight(1f),
                                            colors = presetButtonColors(),
                                        ) {
                                            Text(stringResource(R.string.preset_copy), textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AppActionButton(
                                        onClick = onDismiss,
                                        modifier = Modifier.weight(1f),
                                        colors = presetButtonColors(),
                                    ) {
                                        Text(stringResource(R.string.cancel))
                                    }
                                    AppActionButton(
                                        onClick = { onApply(effective, selectedIds) },
                                        enabled = selectedIds.isNotEmpty(),
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColorsPrimary(),
                                    ) {
                                        Text(stringResource(R.string.apply))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    PresetConfirmDialog(
        show = showDeleteConfirm,
        title = stringResource(R.string.preset_confirm_delete_title),
        message = stringResource(R.string.preset_confirm_delete_message),
        onConfirm = {
            showDeleteConfirm = false
            onDeleteConfirmed()
        },
        onDismiss = { showDeleteConfirm = false },
    )
}

private fun ConfigPreset.matchesQuery(keyword: String): Boolean =
    title.contains(keyword, ignoreCase = true) ||
        content.contains(keyword, ignoreCase = true) ||
        author.contains(keyword, ignoreCase = true)

private fun formatPresetTime(epochMillis: Long): String {
    if (epochMillis <= 0L) return ""
    return runCatching {
        Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
    }.getOrDefault("")
}

private fun draftKey(sectionId: String, key: String): String = "$sectionId|$key"

private fun displayValue(value: Any?): String = when (value) {
    null, JSONObject.NULL -> ""
    is String -> value
    else -> value.toString()
}

private fun coerceValue(original: Any?, text: String): Any = when (original) {
    is Boolean -> text.trim().equals("true", ignoreCase = true)
    is Int -> text.trim().toIntOrNull() ?: original
    is Long -> text.trim().toLongOrNull() ?: original
    is Double -> text.trim().toDoubleOrNull() ?: original
    is Float -> text.trim().toFloatOrNull() ?: original
    is JSONObject -> runCatching { JSONObject(text) }.getOrDefault(original)
    else -> text
}

private fun appSectionCount(id: String, values: JSONObject?): Int =
    if (parseAppConfigLeafId(id) != null) 0 else values?.length() ?: 0

@Composable
private fun configSectionTitle(id: String): String {
    val context = LocalContext.current
    parseAppConfigLeafId(id)?.let { (kind, packageName) ->
        val label = remember(packageName) { PresetStore.appLabel(context, packageName) }
        return stringResource(kind.titleRes) + " · " + label
    }
    return findConfigSection(id)?.let { stringResource(it.titleRes) } ?: id
}

private fun buildEdited(
    base: ConfigPreset,
    draft: Map<String, String>,
    deletedKeys: Set<String> = emptySet(),
): ConfigPreset {
    val sections = LinkedHashMap<String, JSONObject>()
    base.sections.forEach { (sectionId, values) ->
        val edited = JSONObject()
        values.keys().forEach { key ->
            val draftRef = draftKey(sectionId, key)
            if (draftRef in deletedKeys) return@forEach
            val original = values.opt(key)
            val text = draft[draftRef] ?: displayValue(original)
            edited.put(key, coerceValue(original, text))
        }
        if (edited.length() > 0) sections[sectionId] = edited
    }
    return base.copy(sections = sections)
}

private fun prettyJson(text: String): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return text
    return runCatching {
        when {
            trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
            trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
            else -> text
        }
    }.getOrDefault(text)
}

@Composable
private fun ContentBackInterceptor(enabled: Boolean, onBack: () -> Unit) {
    val view = LocalView.current
    val currentOnBack by rememberUpdatedState(onBack)
    val dispatcher = remember(view) {
        view.findViewTreeNavigationEventDispatcherOwner()?.navigationEventDispatcher
    }
    val handler = remember(dispatcher) {
        dispatcher?.let {
            object : NavigationEventHandler<NavigationEventInfo>(
                initialInfo = NavigationEventInfo.None,
                isBackEnabled = enabled,
            ) {
                override fun onBackCompleted() {
                    currentOnBack()
                }
            }
        }
    }
    DisposableEffect(dispatcher, handler) {
        if (dispatcher != null && handler != null) {
            dispatcher.addHandler(handler, NavigationEventDispatcher.PRIORITY_OVERLAY)
        }
        onDispose { handler?.remove() }
    }
    SideEffect {
        handler?.isBackEnabled = enabled
    }
}

@Composable
private fun ContentEntryRow(
    entryKey: String,
    value: String,
    onSelect: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = entryKey,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(4.dp))
        AppTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { if (it.isFocused) onSelect() },
            singleLine = true,
            colors = TextFieldDefaults.textFieldColors(
                backgroundColor = presetSheetColor(),
                labelColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            ),
        )
    }
}
