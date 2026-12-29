package io.github.leekin2.xhyperisland.compose.page.apps

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.BarBackdropContent
import io.github.leekin2.xhyperisland.compose.component.BarBlurHost
import io.github.leekin2.xhyperisland.compose.component.LocalRootBottomBarPadding
import io.github.leekin2.xhyperisland.compose.component.LocalSharedPageWallpaper
import io.github.leekin2.xhyperisland.compose.component.LocalWallpaperCardBackdrop
import io.github.leekin2.xhyperisland.compose.component.PageSearchField
import io.github.leekin2.xhyperisland.compose.component.PageTopAppBar
import io.github.leekin2.xhyperisland.compose.component.PageTopBarIconButton
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.uiGlassBackdrop
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.data.InstalledAppsRepository
import io.github.leekin2.xhyperisland.compose.theme.uiGlassPopupVisuals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal enum class AppListKind {
    Island,
    Toast,
}

@Composable
internal fun AppListScreen(
    prefs: FlutterPrefsRepository,
    kind: AppListKind,
    isActive: Boolean,
    onOpenApp: (InstalledApp) -> Unit,
    onOpenBatchSettings: (Set<String>) -> Unit,
    onBack: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val appsRepository = remember(context) { InstalledAppsRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val scrollBehavior = MiuixScrollBehavior()
    val appMenuExpanded = remember { mutableStateOf(false) }
    val appMenuAnchor = rememberGlassPopupAnchor()

    var allApps by remember { mutableStateOf(appsRepository.cachedApps()) }
    var initialLoading by remember { mutableStateOf(allApps.isEmpty()) }
    var showInitialLoadingIndicator by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showSystemApps by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedPackages by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet()) }
    var showEnableAllConfirm by remember { mutableStateOf(false) }
    var configRevision by remember { mutableIntStateOf(0) }

    fun currentEnabledPackages(apps: List<InstalledApp>): Set<String> = when (kind) {
        AppListKind.Island -> prefs.enabledPackages()
        AppListKind.Toast -> apps.asSequence()
            .filter { prefs.isToastEnabled(it.packageName) }
            .map { it.packageName }
            .toSet()
    }

    var sortEnabledSnapshot by remember { mutableStateOf(currentEnabledPackages(allApps)) }

    fun refreshSnapshot(apps: List<InstalledApp> = allApps) {
        sortEnabledSnapshot = currentEnabledPackages(apps)
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            appMenuExpanded.value = false
        } else {
            refreshSnapshot()
        }
    }

    fun loadApps(forceRefresh: Boolean) {
        scope.launch {
            if (forceRefresh) refreshing = true else initialLoading = allApps.isEmpty()
            try {
                val loadedApps = withContext(Dispatchers.IO) {
                    runCatching { appsRepository.load(forceRefresh) }.getOrNull()
                }
                if (loadedApps != null) {
                    allApps = loadedApps
                    refreshSnapshot(loadedApps)
                }
            } finally {
                initialLoading = false
                refreshing = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        loadApps(forceRefresh = false)
    }
    LaunchedEffect(Unit) {
        if (allApps.isEmpty()) {
            if (appsRepository.needsAppListPermission()) permissionLauncher.launch(APP_LIST_PERMISSION)
            else loadApps(forceRefresh = false)
        }
    }
    LaunchedEffect(initialLoading) {
        if (!initialLoading) {
            showInitialLoadingIndicator = false
            return@LaunchedEffect
        }
        delay(INITIAL_LOADING_INDICATOR_DELAY_MILLIS)
        showInitialLoadingIndicator = true
    }
    DisposableEffect(prefs) {
        val removeListener = prefs.addChangeListener { key ->
            if (key == "pref_generic_whitelist" || key.startsWith("pref_app_config_")) configRevision++
        }
        onDispose(removeListener)
    }

    val enabledPackages = remember(allApps, configRevision, kind) { currentEnabledPackages(allApps) }
    val grouped = remember(allApps, query, showSystemApps, sortEnabledSnapshot) {
        groupInstalledApps(
            apps = allApps,
            query = query,
            showSystemApps = showSystemApps,
            snapshotEnabledPackages = sortEnabledSnapshot,
        )
    }
    val visibleApps = grouped.visibleApps
    val allVisibleSelected = visibleApps.isNotEmpty() && visibleApps.all { it.packageName in selectedPackages }

    fun leaveSelectionMode() {
        selectionMode = false
        selectedPackages = emptySet()
    }

    BackHandler(enabled = isActive && selectionMode, onBack = ::leaveSelectionMode)

    fun setPackagesEnabled(packages: Collection<String>, enabled: Boolean) {
        when (kind) {
            AppListKind.Island -> prefs.setAppsEnabled(packages, enabled)
            AppListKind.Toast -> prefs.setToastEnabled(packages, enabled)
        }
    }

    fun setSingleEnabled(packageName: String, enabled: Boolean) {
        when (kind) {
            AppListKind.Island -> prefs.setAppEnabled(packageName, enabled)
            AppListKind.Toast -> prefs.setToastEnabled(packageName, enabled)
        }
    }

    val normalMenuEntries = listOf(
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = stringResource(R.string.apps_menu_select),
                    enabled = !initialLoading && !refreshing && visibleApps.isNotEmpty(),
                    onClick = {
                        appMenuExpanded.value = false
                        selectionMode = true
                        selectedPackages = emptySet()
                    },
                ),
            ),
        ),
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = stringResource(R.string.enable_all),
                    enabled = visibleApps.isNotEmpty(),
                    onClick = {
                        appMenuExpanded.value = false
                        showEnableAllConfirm = true
                    },
                ),
                DropdownItem(
                    text = stringResource(R.string.disable_all),
                    enabled = visibleApps.isNotEmpty(),
                    onClick = {
                        appMenuExpanded.value = false
                        setPackagesEnabled(visibleApps.map { it.packageName }, false)
                        refreshSnapshot()
                    },
                ),
            ),
        ),
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = stringResource(R.string.apps_menu_show_system),
                    selected = showSystemApps,
                    onClick = {
                        appMenuExpanded.value = false
                        showSystemApps = !showSystemApps
                    },
                ),
            ),
        ),
    )

    val selectionMenuEntries = listOf(
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = stringResource(R.string.select_enabled_apps),
                    onClick = {
                        appMenuExpanded.value = false
                        selectedPackages = visibleApps
                            .asSequence()
                            .map { it.packageName }
                            .filter { it in enabledPackages }
                            .toSet()
                    },
                ),
            ),
        ),
        DropdownEntry(
            items = listOf(
                DropdownItem(
                    text = stringResource(
                        if (kind == AppListKind.Island) R.string.batch_channel_settings else R.string.batch_toast_settings,
                    ),
                    enabled = selectedPackages.isNotEmpty(),
                    onClick = {
                        appMenuExpanded.value = false
                        onOpenBatchSettings(selectedPackages)
                        leaveSelectionMode()
                    },
                ),
                DropdownItem(
                    text = stringResource(R.string.batch_enable),
                    enabled = selectedPackages.isNotEmpty(),
                    onClick = {
                        appMenuExpanded.value = false
                        setPackagesEnabled(selectedPackages, true)
                        leaveSelectionMode()
                        refreshSnapshot()
                    },
                ),
                DropdownItem(
                    text = stringResource(R.string.batch_disable),
                    enabled = selectedPackages.isNotEmpty(),
                    onClick = {
                        appMenuExpanded.value = false
                        setPackagesEnabled(selectedPackages, false)
                        leaveSelectionMode()
                        refreshSnapshot()
                    },
                ),
            ),
        ),
    )

    val titleRes = if (kind == AppListKind.Island) R.string.nav_apps else R.string.toast_mode
    val bottomPadding = if (onBack == null) 28.dp + LocalRootBottomBarPadding.current else 28.dp

    BarBlurHost {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                containerColor = if (LocalSharedPageWallpaper.current != null) {
                    Color.Transparent
                } else {
                    MiuixTheme.colorScheme.surface
                },
                topBar = {
                    PageTopAppBar(
                        title = if (selectionMode) {
                            stringResource(R.string.selected_count, selectedPackages.size)
                        } else {
                            stringResource(titleRes)
                        },
                        scrollBehavior = scrollBehavior,
                        navigationIcon = {
                            if (selectionMode) {
                                PageTopBarIconButton(onClick = ::leaveSelectionMode) {
                                    Icon(MiuixIcons.Symbol.Close1.imageVector, stringResource(R.string.cancel_selection))
                                }
                            } else if (onBack != null) {
                                PageTopBarIconButton(onClick = onBack) {
                                    Icon(MiuixIcons.Symbol.Back.imageVector, stringResource(R.string.back))
                                }
                            }
                        },
                        actions = {
                            if (selectionMode) {
                                PageTopBarIconButton(
                                    onClick = {
                                        val allVisible = visibleApps.mapTo(HashSet()) { it.packageName }
                                        selectedPackages = if (allVisibleSelected) {
                                            selectedPackages - allVisible
                                        } else {
                                            selectedPackages + allVisible
                                        }
                                    },
                                ) {
                                    Icon(
                                        MiuixIcons.Symbol.SelectAll.imageVector,
                                        stringResource(
                                            if (allVisibleSelected) R.string.deselect_all else R.string.select_all,
                                        ),
                                    )
                                }
                            }
                            PageTopBarIconButton(
                                onClick = { appMenuExpanded.value = true },
                                modifier = Modifier
                                    .padding(start = if (selectionMode) 8.dp else 0.dp)
                                    .glassPopupAnchor(
                                        anchor = appMenuAnchor,
                                        cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                                    ),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.More.imageVector,
                                    stringResource(R.string.list_actions),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.glassPopupAnchorContent(appMenuAnchor),
                                )
                            }
                        },
                        bottomContent = {
                            PageSearchField(
                                label = stringResource(R.string.search_apps),
                                query = query,
                                onQueryChange = { query = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                            )
                        },
                    )
                },
            ) { padding ->
                BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                    PullToRefresh(
                        isRefreshing = refreshing,
                        onRefresh = { loadApps(forceRefresh = true) },
                        topAppBarScrollBehavior = scrollBehavior,
                        contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                        modifier = Modifier.fillMaxSize(),
                        refreshTexts = listOf("", "", "", ""),
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .overScrollVertical()
                                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                                contentPadding = PaddingValues(
                                    start = 14.dp,
                                    top = padding.calculateTopPadding() + 4.dp,
                                    end = 14.dp,
                                    bottom = bottomPadding,
                                ),
                            ) {
                                if (kind == AppListKind.Toast) {
                                    item(key = "toast_hint") {
                                        Text(
                                            text = stringResource(R.string.toast_mode_hint),
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                } else if (!initialLoading && query.isBlank() && enabledPackages.isEmpty()) {
                                    item(key = "empty_selection_hint") {
                                        Text(
                                            text = stringResource(R.string.apps_empty_hint),
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                                if (!initialLoading && grouped.isEmpty) {
                                    item(key = "no_apps") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 64.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = if (query.isEmpty()) {
                                                    stringResource(R.string.no_apps_found)
                                                } else {
                                                    stringResource(R.string.no_matching_apps)
                                                },
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            )
                                        }
                                    }
                                } else {
                                    val enabledHeaderRes = if (kind == AppListKind.Island) {
                                        R.string.home_apps_title
                                    } else {
                                        R.string.toast_apps_enabled_group
                                    }
                                    appGroupSection(
                                        groupKey = "enabled",
                                        headerRes = enabledHeaderRes,
                                        apps = grouped.enabled,
                                        appsRepository = appsRepository,
                                        enabledPackages = enabledPackages,
                                        query = query,
                                        duplicateNames = grouped.duplicateNames,
                                        selectionMode = selectionMode,
                                        selectedPackages = selectedPackages,
                                        onToggleEnabled = ::setSingleEnabled,
                                        onClickApp = { app ->
                                            if (selectionMode) {
                                                selectedPackages = if (app.packageName in selectedPackages) {
                                                    selectedPackages - app.packageName
                                                } else {
                                                    selectedPackages + app.packageName
                                                }
                                            } else {
                                                focusManager.clearFocus()
                                                onOpenApp(app)
                                            }
                                        },
                                        onLongPressApp = { app ->
                                            focusManager.clearFocus()
                                            selectionMode = true
                                            selectedPackages = selectedPackages + app.packageName
                                        },
                                    )
                                    if (grouped.enabled.isNotEmpty() && grouped.other.isNotEmpty()) {
                                        item(key = "group_gap") { Spacer(Modifier.height(10.dp)) }
                                    }
                                    appGroupSection(
                                        groupKey = "other",
                                        headerRes = R.string.apps_group_other,
                                        apps = grouped.other,
                                        appsRepository = appsRepository,
                                        enabledPackages = enabledPackages,
                                        query = query,
                                        duplicateNames = grouped.duplicateNames,
                                        selectionMode = selectionMode,
                                        selectedPackages = selectedPackages,
                                        onToggleEnabled = ::setSingleEnabled,
                                        onClickApp = { app ->
                                            if (selectionMode) {
                                                selectedPackages = if (app.packageName in selectedPackages) {
                                                    selectedPackages - app.packageName
                                                } else {
                                                    selectedPackages + app.packageName
                                                }
                                            } else {
                                                focusManager.clearFocus()
                                                onOpenApp(app)
                                            }
                                        },
                                        onLongPressApp = { app ->
                                            focusManager.clearFocus()
                                            selectionMode = true
                                            selectedPackages = selectedPackages + app.packageName
                                        },
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = showInitialLoadingIndicator,
                                modifier = Modifier.align(Alignment.Center),
                                enter = fadeIn(tween(LOADING_ANIMATION_DURATION_MILLIS)),
                                exit = fadeOut(tween(LOADING_ANIMATION_DURATION_MILLIS)),
                            ) {
                                InfiniteProgressIndicator()
                            }
                        }
                    }
                }
            }
            GlassIconDropdownMenu(
                show = appMenuExpanded.value,
                onDismissRequest = { appMenuExpanded.value = false },
                anchor = appMenuAnchor,
                anchorContent = {
                    Icon(
                        MiuixIcons.Symbol.More.imageVector,
                        stringResource(R.string.list_actions),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                },
                entries = if (selectionMode) selectionMenuEntries else normalMenuEntries,
                backdrop = uiGlassBackdrop(),
                visuals = uiGlassPopupVisuals(),
            )
        }
    }

    val enableCount = visibleApps.count { it.packageName !in enabledPackages }
    AppDialog(
        show = showEnableAllConfirm,
        title = stringResource(R.string.enable_all),
        summary = pluralStringResource(
            R.plurals.apps_enable_all_confirm,
            visibleApps.size,
            visibleApps.size,
        ),
        onDismissRequest = { showEnableAllConfirm = false },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppActionTextButton(
                text = stringResource(R.string.cancel),
                onClick = { showEnableAllConfirm = false },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            AppActionButton(
                onClick = {
                    showEnableAllConfirm = false
                    if (enableCount > 0 || visibleApps.isNotEmpty()) {
                        setPackagesEnabled(visibleApps.map { it.packageName }, true)
                        refreshSnapshot()
                    }
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(stringResource(R.string.confirm))
            }
        }
    }
}

private fun LazyListScope.appGroupSection(
    groupKey: String,
    headerRes: Int,
    apps: List<InstalledApp>,
    appsRepository: InstalledAppsRepository,
    enabledPackages: Set<String>,
    query: String,
    duplicateNames: Set<String>,
    selectionMode: Boolean,
    selectedPackages: Set<String>,
    onToggleEnabled: (String, Boolean) -> Unit,
    onClickApp: (InstalledApp) -> Unit,
    onLongPressApp: (InstalledApp) -> Unit,
) {
    if (apps.isEmpty()) return
    item(key = "${groupKey}_header") {
        SectionTitle(stringResource(headerRes))
    }
    itemsIndexed(
        items = apps,
        key = { _, app -> "${groupKey}_${app.packageName}" },
    ) { index, app ->
        val icon by produceState<ImageBitmap?>(
            appsRepository.cachedIcon(app.packageName),
            app.packageName,
        ) {
            if (value == null) {
                value = withContext(Dispatchers.IO) {
                    appsRepository.loadIcon(app.packageName)
                }
            }
        }
        GroupedAppRow(
            app = app,
            icon = icon,
            enabled = app.packageName in enabledPackages,
            showPackageName = shouldShowPackageName(app, query, duplicateNames),
            selectionMode = selectionMode,
            selected = app.packageName in selectedPackages,
            shape = groupedRowShape(index, apps.size),
            showDivider = index < apps.lastIndex,
            onEnabledChange = { value -> onToggleEnabled(app.packageName, value) },
            onClick = { onClickApp(app) },
            onLongPress = { onLongPressApp(app) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupedAppRow(
    app: InstalledApp,
    icon: ImageBitmap?,
    enabled: Boolean,
    showPackageName: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    shape: Shape,
    showDivider: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val hasWallpaperGlass = LocalWallpaperCardBackdrop.current != null
    val cardColor = MiuixTheme.colorScheme.surfaceContainer.let {
        if (hasWallpaperGlass) it.copy(alpha = 0.72f) else it
    }
    val placeholderColor = MiuixTheme.colorScheme.secondaryContainer
    val iconShape = RoundedCornerShape(9.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardColor, shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongPress,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(iconShape)
                    .background(placeholderColor, iconShape),
                contentAlignment = Alignment.Center,
            ) {
                val iconAlpha by animateFloatAsState(
                    targetValue = if (icon == null) 0f else 1f,
                    animationSpec = tween(APP_ICON_FADE_DURATION_MILLIS),
                    label = "appIconAlpha",
                )
                if (icon != null) {
                    Image(
                        bitmap = icon,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = iconAlpha },
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showPackageName) {
                    Text(
                        text = app.packageName,
                        fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            if (selectionMode) {
                Checkbox(
                    state = if (selected) ToggleableState.On else ToggleableState.Off,
                    onClick = onClick,
                )
            } else {
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                )
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 66.dp, end = 16.dp)
                    .height(0.5.dp)
                    .background(MiuixTheme.colorScheme.dividerLine),
            )
        }
    }
}

private fun groupedRowShape(index: Int, count: Int): Shape = when {
    count <= 1 -> RoundedCornerShape(GROUP_CORNER_RADIUS)
    index == 0 -> RoundedCornerShape(topStart = GROUP_CORNER_RADIUS, topEnd = GROUP_CORNER_RADIUS)
    index == count - 1 -> RoundedCornerShape(bottomStart = GROUP_CORNER_RADIUS, bottomEnd = GROUP_CORNER_RADIUS)
    else -> RectangleShape
}

private const val APP_LIST_PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
private const val INITIAL_LOADING_INDICATOR_DELAY_MILLIS = 300L
private const val LOADING_ANIMATION_DURATION_MILLIS = 180
private const val APP_ICON_FADE_DURATION_MILLIS = 120
private val GROUP_CORNER_RADIUS = 20.dp
private val StringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)
