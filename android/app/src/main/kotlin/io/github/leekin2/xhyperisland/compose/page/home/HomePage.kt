package io.github.leekin2.xhyperisland.compose.page.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.AppTextField
import io.github.leekin2.xhyperisland.compose.component.CollapsingPage
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.SettingsItemMargin
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.service.TestNotificationService
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Next
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomePage(
    state: HomeOverviewState,
    isActive: Boolean,
    onOpenApps: () -> Unit,
    onOpenAppearance: () -> Unit,
    onImportOriginal: () -> Unit,
) {
    val context = LocalContext.current
    var showCustomTest by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }
    var restartPreselected by remember { mutableStateOf<Set<String>>(emptySet()) }

    val decision = remember(
        state.status,
        state.systemInfo,
        state.crashGuardActive,
        state.originalHyperIslandState,
        state.runWithOriginal,
        state.originalConfirmedOff,
    ) {
        decideHomeStatus(
            HomeStatusInput(
                status = state.status,
                info = state.systemInfo,
                crashGuardActive = state.crashGuardActive,
                originalState = state.originalHyperIslandState,
                runWithOriginal = state.runWithOriginal,
                originalConfirmedOff = state.originalConfirmedOff,
            ),
        )
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    // Also when the user comes back: after a restart of System UI the page must not keep asking for it.
    LaunchedEffect(isActive, lifecycleOwner) {
        if (isActive) lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { state.refresh(context) }
    }
    LaunchedEffect(state.whitelistRevision) {
        if (state.whitelistRevision > 0) state.refreshApps(context)
    }

    CollapsingPage(
        title = stringResource(R.string.app_name),
        horizontalContentPadding = 14.dp,
        topContentPadding = 8.dp,
        bottomContentPadding = 24.dp,
    ) {
        item(key = "stage") {
            HomeStageCard(
                decision = decision,
                onSendTest = { TestNotificationService.sendDefault(context) },
                onCustomTest = { showCustomTest = true },
                modifier = Modifier.animateItem(),
            )
        }
        val alert = decision.alert
        if (alert != null) {
            item(key = "alert") {
                HomeAlertCard(
                    alert = alert,
                    onAction = { action ->
                        when (action) {
                            HomeAlertAction.RestartSystemUi -> {
                                restartPreselected = setOf(HOME_SYSTEM_UI_PACKAGE)
                                showRestartDialog = true
                            }
                            HomeAlertAction.RetryCrashGuard -> {
                                state.resetCrashGuard()
                                restartPreselected = setOf(HOME_SYSTEM_UI_PACKAGE)
                                showRestartDialog = true
                            }
                            HomeAlertAction.ImportOriginal -> onImportOriginal()
                            HomeAlertAction.StartWithoutOriginal -> state.confirmOriginalOff()
                        }
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
        item(key = "apps") {
            HomeAppsCard(
                preview = state.appsPreview,
                icons = state.appIcons,
                onClick = onOpenApps,
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "quick_switches") {
            HomeQuickSwitchesCard(
                islandReplyEnabled = state.islandReplyEnabled,
                onIslandReplyChange = state::updateIslandReply,
                copyCodeEnabled = state.copyCodeEnabled,
                onCopyCodeChange = state::updateCopyCode,
                downloadsVisible = isDownloadsRowVisible(state.downloadsInstalled),
                downloadsEnabled = state.downloadsEnabled,
                onDownloadsChange = state::updateDownloads,
                modifier = Modifier.animateItem(),
            )
        }
        item(key = "appearance") {
            AppCard(modifier = Modifier.fillMaxWidth().animateItem()) {
                SettingsActionWithArrow(
                    title = stringResource(R.string.home_appearance),
                    onClick = onOpenAppearance,
                )
            }
        }
    }

    CustomTestDialog(
        show = showCustomTest,
        enabled = state.status?.active == true,
        onDismiss = { showCustomTest = false },
        onSend = { title, content, clearPrevious, enableFloat ->
            TestNotificationService.sendCustom(
                context = context,
                title = title,
                content = content,
                clearPrevious = clearPrevious,
                enableFloat = enableFloat,
                expandFirst = enableFloat,
            )
        },
    )
    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = { showRestartDialog = false },
        preselectedPackages = restartPreselected,
    )
}

@Composable
private fun HomeAlertCard(
    alert: HomeAlertModel,
    onAction: (HomeAlertAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (titleRes, messageRes) = when (alert.kind) {
        HomeAlertKind.LsposedUnavailable ->
            R.string.lsposed_service_unavailable to R.string.lsposed_service_unavailable_summary
        HomeAlertKind.VersionUnsupported ->
            R.string.lsposed_version_unsupported to R.string.update_lsposed
        HomeAlertKind.SystemUiScopeMissing ->
            R.string.systemui_scope_missing to R.string.enable_systemui_scope
        HomeAlertKind.CrashGuard ->
            R.string.crash_guard_title to R.string.crash_guard_summary
        HomeAlertKind.SystemNotSupported ->
            R.string.system_not_supported to R.string.system_not_supported_summary
        HomeAlertKind.OriginalHyperIsland ->
            R.string.original_hyperisland_installed_title to R.string.original_hyperisland_installed_summary
        HomeAlertKind.OriginalHyperIslandUnknown ->
            R.string.original_hyperisland_unknown_title to R.string.original_hyperisland_unknown_summary
        HomeAlertKind.OriginalHyperIslandDisabled ->
            R.string.original_hyperisland_disabled_title to R.string.original_hyperisland_disabled_summary
        HomeAlertKind.ModuleNotStarted ->
            R.string.module_not_started to R.string.module_not_started_summary
        HomeAlertKind.OldVersionRunning ->
            R.string.status_system_ui_old to R.string.status_system_ui_old_summary
        HomeAlertKind.Android15Limited ->
            R.string.android_15_limited to R.string.android_15_limited_summary
    }
    val actionLabelRes = when (alert.action) {
        HomeAlertAction.RestartSystemUi -> R.string.home_restart_action
        HomeAlertAction.RetryCrashGuard -> R.string.crash_guard_try_again
        HomeAlertAction.ImportOriginal -> R.string.import_original
        HomeAlertAction.StartWithoutOriginal -> R.string.original_hyperisland_start_action
        null -> null
    }
    AppCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(titleRes),
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.headline1,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(messageRes),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                style = MiuixTheme.textStyles.body2,
            )
            if (actionLabelRes != null && alert.action != null) {
                Spacer(Modifier.height(8.dp))
                AppActionButton(
                    onClick = { onAction(alert.action) },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = stringResource(actionLabelRes),
                        color = MiuixTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeAppsCard(
    preview: HomeAppsPreview,
    icons: Map<String, ImageBitmap?>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasApps = preview.count > 0
    val title = stringResource(if (hasApps) R.string.home_apps_title else R.string.home_apps_empty_title)
    val summary = if (hasApps) {
        pluralStringResource(R.plurals.home_apps_count, preview.count, preview.count)
    } else {
        stringResource(R.string.home_apps_empty_summary)
    }

    AppCard(modifier = modifier.fillMaxWidth()) {
        BasicComponent(
            title = title,
            summary = summary,
            endActions = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hasApps && preview.previewPackages.isNotEmpty()) {
                        StackedAppIcons(
                            packages = preview.previewPackages,
                            icons = icons,
                        )
                    }
                    Icon(
                        imageVector = MiuixIcons.Symbol.Next.imageVector,
                        contentDescription = null,
                        modifier = Modifier.size(width = 10.dp, height = 16.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            },
            insideMargin = SettingsItemMargin,
            onClick = onClick,
        )
    }
}

@Composable
private fun StackedAppIcons(
    packages: List<String>,
    icons: Map<String, ImageBitmap?>,
) {
    val borderColor = MiuixTheme.colorScheme.surfaceContainer
    val placeholderColor = MiuixTheme.colorScheme.secondaryContainer
    val iconShape = RoundedCornerShape(11.dp)
    Row(
        horizontalArrangement = Arrangement.spacedBy((-8).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        packages.forEach { pkg ->
            val bitmap = icons[pkg]
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .border(2.dp, borderColor, iconShape)
                    .padding(2.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(placeholderColor),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeQuickSwitchesCard(
    islandReplyEnabled: Boolean,
    onIslandReplyChange: (Boolean) -> Unit,
    copyCodeEnabled: Boolean,
    onCopyCodeChange: (Boolean) -> Unit,
    downloadsVisible: Boolean,
    downloadsEnabled: Boolean,
    onDownloadsChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    AppCard(modifier = modifier.fillMaxWidth()) {
        PreferenceSwitch(
            title = stringResource(R.string.island_reply),
            summary = stringResource(R.string.home_reply_summary),
            icon = null,
            checked = islandReplyEnabled,
            onCheckedChange = onIslandReplyChange,
        )
        PreferenceSwitch(
            title = stringResource(R.string.home_copy_code_title),
            summary = stringResource(R.string.home_copy_code_summary),
            icon = null,
            checked = copyCodeEnabled,
            onCheckedChange = onCopyCodeChange,
        )
        if (downloadsVisible) {
            PreferenceSwitch(
                title = stringResource(R.string.home_downloads_title),
                summary = stringResource(R.string.home_downloads_summary),
                icon = null,
                checked = downloadsEnabled,
                onCheckedChange = onDownloadsChange,
            )
        }
    }
}

@Composable
private fun CustomTestDialog(
    show: Boolean,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSend: (String, String, Boolean, Boolean) -> Unit,
) {
    var title by rememberSaveable(show) { mutableStateOf("") }
    var content by rememberSaveable(show) { mutableStateOf("") }
    var clearPrevious by rememberSaveable(show) { mutableStateOf(true) }
    var enableFloat by rememberSaveable(show) { mutableStateOf(true) }

    AppDialog(
        show = show,
        title = stringResource(R.string.custom_test_notification),
        onDismissRequest = onDismiss,
        insideMargin = DpSize(0.dp, DialogContentPadding),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppTextField(
                value = title,
                onValueChange = { title = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DialogContentPadding),
                label = stringResource(R.string.field_title),
                useLabelAsPlaceholder = true,
                singleLine = true,
            )
            AppTextField(
                value = content,
                onValueChange = { content = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DialogContentPadding),
                label = stringResource(R.string.custom_test_content),
                useLabelAsPlaceholder = true,
                minLines = 2,
                maxLines = 4,
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    checked = clearPrevious,
                    onCheckedChange = { clearPrevious = it },
                    title = stringResource(R.string.clear_previous_notification),
                    summary = stringResource(R.string.clear_previous_notification_summary),
                    insideMargin = SwitchRowMargin,
                )
                SwitchPreference(
                    checked = enableFloat,
                    onCheckedChange = { enableFloat = it },
                    title = stringResource(R.string.auto_expand_notification),
                    summary = stringResource(R.string.enable_float_summary),
                    insideMargin = SwitchRowMargin,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(horizontal = DialogContentPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.close),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                AppActionButton(
                    onClick = { onSend(title, content, clearPrevious, enableFloat) },
                    enabled = enabled,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        text = stringResource(R.string.send_test_notification),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val DialogContentPadding = 24.dp
private val SwitchRowMargin = PaddingValues(horizontal = DialogContentPadding, vertical = 14.dp)
