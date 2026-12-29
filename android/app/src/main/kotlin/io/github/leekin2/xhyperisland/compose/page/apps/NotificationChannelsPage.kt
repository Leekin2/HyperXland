package io.github.leekin2.xhyperisland.compose.page.apps

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.BarBackdropContent
import io.github.leekin2.xhyperisland.compose.component.BarBlurHost
import io.github.leekin2.xhyperisland.compose.component.LocalSharedPageWallpaper
import io.github.leekin2.xhyperisland.compose.component.PageTopAppBar
import io.github.leekin2.xhyperisland.compose.component.PageTopBarIconButton
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.compose.component.uiGlassBackdrop
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.data.InstalledAppsRepository
import io.github.leekin2.xhyperisland.compose.data.MediaNotificationSettings
import io.github.leekin2.xhyperisland.compose.data.NotificationChannelInfo
import io.github.leekin2.xhyperisland.compose.data.NotificationChannelsRepository
import io.github.leekin2.xhyperisland.compose.theme.uiGlassPopupVisuals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
internal fun NotificationChannelsPage(
    app: InstalledApp,
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
    onOpenToastSettings: () -> Unit,
    onOpenMediaSettings: () -> Unit,
    onOpenChannelSettings: (NotificationChannelInfo) -> Unit,
    onOpenBatchChannelSettings: (Set<String>) -> Unit,
) {
    val context = LocalContext.current
    val appsRepository = remember(context) { InstalledAppsRepository(context.applicationContext) }
    val repository = remember { NotificationChannelsRepository() }
    val scope = rememberCoroutineScope()
    val snackbarState = remember { SnackbarHostState() }
    val scrollBehavior = MiuixScrollBehavior()
    val menuExpanded = remember { mutableStateOf(false) }
    val menuAnchor = rememberGlassPopupAnchor()

    var channels by remember(app.packageName) { mutableStateOf(emptyList<NotificationChannelInfo>()) }
    var enabledChannelIds by remember(app.packageName) { mutableStateOf(prefs.enabledChannelIds(app.packageName)) }
    var appEnabled by remember(app.packageName) { mutableStateOf(app.packageName in prefs.enabledPackages()) }
    var toastEnabled by remember(app.packageName) { mutableStateOf(prefs.isToastEnabled(app.packageName)) }
    var mediaSettings by remember(app.packageName) { mutableStateOf(prefs.mediaNotificationSettings(app.packageName)) }
    var loading by remember(app.packageName) { mutableStateOf(true) }
    var rootMissing by remember(app.packageName) { mutableStateOf(false) }
    var refreshRevision by remember { mutableIntStateOf(0) }

    val appIcon by produceState<ImageBitmap?>(
        appsRepository.cachedIcon(app.packageName),
        app.packageName,
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { appsRepository.loadIcon(app.packageName) }
        }
    }

    val exportSuccess = stringResource(R.string.export_channels_success)
    val emptyClipboard = stringResource(R.string.import_empty_clipboard)
    val invalidJson = stringResource(R.string.import_invalid_json)
    val missingChannels = stringResource(R.string.import_missing_channels)
    val noMatch = stringResource(R.string.import_no_match)
    val importUnknown = stringResource(R.string.import_unknown_error)

    fun refresh() {
        refreshRevision++
    }

    fun showMessage(message: String) {
        scope.launch { snackbarState.showText(message) }
    }

    LaunchedEffect(app.packageName, refreshRevision) {
        loading = true
        val loaded = withContext(Dispatchers.IO) { repository.load(app.packageName) }
        if (loaded == null) {
            channels = emptyList()
            rootMissing = true
        } else {
            rootMissing = false
            channels = loaded
            withContext(Dispatchers.IO) {
                prefs.migrateRenamedChannels(app.packageName, loaded.mapTo(HashSet()) { it.id })
            }
        }
        enabledChannelIds = prefs.enabledChannelIds(app.packageName)
        appEnabled = app.packageName in prefs.enabledPackages()
        toastEnabled = prefs.isToastEnabled(app.packageName)
        mediaSettings = prefs.mediaNotificationSettings(app.packageName)
        loading = false
    }

    DisposableEffect(prefs, app.packageName) {
        val removeListener = prefs.addChangeListener { key ->
            if (key == "pref_generic_whitelist") {
                appEnabled = app.packageName in prefs.enabledPackages()
            } else if (key == "pref_app_config_${app.packageName}") {
                enabledChannelIds = prefs.enabledChannelIds(app.packageName)
                toastEnabled = prefs.isToastEnabled(app.packageName)
                mediaSettings = prefs.mediaNotificationSettings(app.packageName)
            }
        }
        onDispose(removeListener)
    }

    fun setAllChannelsEnabled() {
        enabledChannelIds = emptySet()
        prefs.setEnabledChannelIds(app.packageName, emptySet())
    }

    fun toggleChannel(channelId: String, enabled: Boolean) {
        if (!appEnabled) return
        val existingIds = channels.mapTo(HashSet(), NotificationChannelInfo::id)
        val next = if (enabledChannelIds.isEmpty()) {
            if (enabled) return
            existingIds.filterNot { it == channelId }.toSet()
        } else {
            enabledChannelIds.toMutableSet().apply {
                retainAll(existingIds)
                if (enabled) add(channelId) else remove(channelId)
            }.let { selected ->
                if (existingIds.isNotEmpty() && selected.size == existingIds.size) emptySet() else selected
            }
        }
        if (!enabled && next.isEmpty()) {
            // An empty selection means every channel, so without the last one the app itself is switched off.
            appEnabled = false
            prefs.setAppEnabled(app.packageName, false)
            return
        }
        enabledChannelIds = next
        prefs.setEnabledChannelIds(app.packageName, next)
    }

    fun exportChannels() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val json = prefs.exportChannelSettings(app.packageName, app.appName, channels)
        clipboard.setPrimaryClip(ClipData.newPlainText(app.appName, json))
        showMessage(exportSuccess)
    }

    fun importChannels() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (text.isEmpty()) {
            showMessage(emptyClipboard)
            return
        }
        try {
            val (matched, total) = prefs.importChannelSettings(
                app.packageName,
                channels.map(NotificationChannelInfo::id).toSet(),
                text,
            )
            if (matched == 0) {
                showMessage(noMatch)
            } else {
                enabledChannelIds = prefs.enabledChannelIds(app.packageName)
                appEnabled = true
                val message = context.resources.getQuantityString(
                    R.plurals.import_channels_success,
                    matched,
                    matched,
                ) + if (matched < total) {
                    context.getString(R.string.import_channels_partial, total, matched)
                } else {
                    ""
                }
                showMessage(message)
            }
        } catch (error: IllegalArgumentException) {
            showMessage(if (error.message == "missing_channels") missingChannels else invalidJson)
        } catch (_: JSONException) {
            showMessage(invalidJson)
        } catch (_: Exception) {
            showMessage(importUnknown)
        }
    }

    val menuEntry = DropdownEntry(
        items = listOf(
            DropdownItem(
                text = stringResource(R.string.enable_all_channels),
                enabled = channels.isNotEmpty(),
                onClick = {
                    menuExpanded.value = false
                    setAllChannelsEnabled()
                },
            ),
            DropdownItem(
                text = stringResource(R.string.batch_channel_settings),
                enabled = channels.isNotEmpty() && appEnabled,
                onClick = {
                    menuExpanded.value = false
                    val existingIds = channels.mapTo(HashSet()) { it.id }
                    onOpenBatchChannelSettings(
                        if (enabledChannelIds.isEmpty()) existingIds
                        else enabledChannelIds.filterTo(HashSet()) { it in existingIds },
                    )
                },
            ),
            DropdownItem(
                text = stringResource(R.string.export_channels),
                enabled = channels.isNotEmpty(),
                onClick = {
                    menuExpanded.value = false
                    exportChannels()
                },
            ),
            DropdownItem(
                text = stringResource(R.string.import_channels),
                enabled = channels.isNotEmpty(),
                onClick = {
                    menuExpanded.value = false
                    importChannels()
                },
            ),
        ),
    )

    val mediaStatus = if (mediaSettings == MediaNotificationSettings()) {
        stringResource(R.string.default_option)
    } else {
        stringResource(if (mediaSettings.enabled) R.string.enabled_option else R.string.disabled_option)
    }
    val toastStatus = stringResource(if (toastEnabled) R.string.enabled_option else R.string.disabled_option)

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
                        title = app.appName,
                        largeTitle = "",
                        scrollBehavior = scrollBehavior,
                        navigationIcon = {
                            PageTopBarIconButton(onClick = onBack) {
                                Icon(MiuixIcons.Symbol.Back.imageVector, stringResource(R.string.back))
                            }
                        },
                        actions = {
                            PageTopBarIconButton(
                                onClick = { menuExpanded.value = true },
                                modifier = Modifier.glassPopupAnchor(
                                    anchor = menuAnchor,
                                    cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
                                ),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.More.imageVector,
                                    stringResource(R.string.list_actions),
                                    tint = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.glassPopupAnchorContent(menuAnchor),
                                )
                            }
                        },
                    )
                },
                snackbarHost = { AppSnackbarHost(snackbarState) },
            ) { padding ->
                BarBackdropContent(modifier = Modifier.fillMaxSize()) {
                    PullToRefresh(
                        isRefreshing = loading,
                        onRefresh = ::refresh,
                        topAppBarScrollBehavior = scrollBehavior,
                        contentPadding = PaddingValues(top = padding.calculateTopPadding()),
                        modifier = Modifier.fillMaxSize(),
                        refreshTexts = listOf("", "", "", ""),
                    ) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .overScrollVertical()
                                .nestedScroll(scrollBehavior.nestedScrollConnection),
                            contentPadding = PaddingValues(
                                start = 14.dp,
                                top = padding.calculateTopPadding() + 4.dp,
                                end = 14.dp,
                                bottom = 28.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item(key = "app_header") {
                                AppPageHeader(
                                    appName = app.appName,
                                    icon = appIcon,
                                )
                            }
                            item(key = "app_enable_card") {
                                AppCard(modifier = Modifier.fillMaxWidth()) {
                                    PreferenceSwitch(
                                        title = stringResource(R.string.show_on_island),
                                        summary = null,
                                        icon = null,
                                        checked = appEnabled,
                                        insideMargin = CHANNEL_ITEM_MARGIN,
                                        onCheckedChange = { enabled ->
                                            appEnabled = enabled
                                            prefs.setAppEnabled(app.packageName, enabled)
                                        },
                                    )
                                }
                            }
                            item(key = "app_extra_rows") {
                                AppCard(modifier = Modifier.fillMaxWidth()) {
                                    AppValueArrowRow(
                                        title = stringResource(R.string.toast_mode),
                                        value = toastStatus,
                                        onClick = onOpenToastSettings,
                                    )
                                    AppValueArrowRow(
                                        title = stringResource(R.string.media_notification),
                                        value = mediaStatus,
                                        onClick = onOpenMediaSettings,
                                    )
                                }
                            }
                            if (loading && channels.isEmpty() && !rootMissing) {
                                item(key = "channels_loading") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                }
                            } else if (rootMissing) {
                                item(key = "channels_no_root") {
                                    AppCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(18.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.cannot_read_channels),
                                                color = MiuixTheme.colorScheme.onSurface,
                                                style = MiuixTheme.textStyles.headline1,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = stringResource(R.string.root_required_message),
                                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                style = MiuixTheme.textStyles.body2,
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            AppActionButton(
                                                onClick = ::refresh,
                                                colors = ButtonDefaults.buttonColorsPrimary(),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.retry),
                                                    color = MiuixTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (channels.isEmpty()) {
                                item(key = "channels_empty") {
                                    AppCard(modifier = Modifier.fillMaxWidth()) {
                                        BasicComponent(
                                            title = stringResource(R.string.no_channels_found),
                                            summary = stringResource(R.string.no_channels_found_summary),
                                            insideMargin = CHANNEL_ITEM_MARGIN,
                                        )
                                    }
                                }
                            } else {
                                item(key = "channels_card") {
                                    Column {
                                        SectionTitle(stringResource(R.string.notification_types))
                                        AppCard(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .alpha(if (appEnabled) 1f else 0.45f),
                                        ) {
                                            channels.forEach { channel ->
                                                val channelEnabled = appEnabled &&
                                                    (enabledChannelIds.isEmpty() || channel.id in enabledChannelIds)
                                                val summary = channelSummary(channel)
                                                BasicComponent(
                                                    title = channel.name,
                                                    summary = summary,
                                                    enabled = appEnabled,
                                                    endActions = {
                                                        Switch(
                                                            checked = channelEnabled,
                                                            enabled = appEnabled,
                                                            onCheckedChange = { toggleChannel(channel.id, it) },
                                                        )
                                                    },
                                                    insideMargin = CHANNEL_ITEM_MARGIN,
                                                    onClick = { onOpenChannelSettings(channel) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            GlassIconDropdownMenu(
                show = menuExpanded.value,
                onDismissRequest = { menuExpanded.value = false },
                anchor = menuAnchor,
                anchorContent = {
                    Icon(
                        MiuixIcons.Symbol.More.imageVector,
                        stringResource(R.string.list_actions),
                        tint = MiuixTheme.colorScheme.onSurface,
                    )
                },
                entries = listOf(menuEntry),
                backdrop = uiGlassBackdrop(),
                visuals = uiGlassPopupVisuals(),
            )
        }
    }
}

@Composable
private fun AppPageHeader(
    appName: String,
    icon: ImageBitmap?,
) {
    val iconShape = RoundedCornerShape(13.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(iconShape)
                .background(MiuixTheme.colorScheme.secondaryContainer, iconShape),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = appName,
            style = MiuixTheme.textStyles.title3,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AppValueArrowRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = title,
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value,
                    modifier = Modifier.padding(end = 8.dp),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = MiuixIcons.Symbol.Next.imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = CHANNEL_ITEM_MARGIN,
        onClick = onClick,
    )
}

@Composable
private fun channelSummary(channel: NotificationChannelInfo): String? = when {
    channel.description.isNotBlank() -> channel.description
    channel.importance <= 2 -> stringResource(R.string.channel_silent)
    else -> null
}

private val CHANNEL_ITEM_MARGIN = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
