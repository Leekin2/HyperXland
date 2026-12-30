package io.github.leekin2.xhyperisland.compose.page.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import io.github.leekin2.xhyperisland.compose.component.LimitedFontScale
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.SettingsItemMargin
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.ALL_LOOK_WATCHED_KEYS
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.IslandLook
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.KEY_OWN_LOOK
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.look
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.lookShortLabel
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
    prefs: FlutterPrefsRepository,
    state: HomeOverviewState,
    isActive: Boolean,
    onOpenApps: () -> Unit,
    onOpenAppearance: () -> Unit,
    onImportOriginal: () -> Unit,
) {
    val context = LocalContext.current
    var showCustomTest by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }
    var showCustomTimeoutDialog by remember { mutableStateOf(false) }
    var restartPreselected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var currentLook by remember(prefs) { mutableStateOf(prefs.look(context)) }

    DisposableEffect(prefs) {
        val stop = prefs.addChangeListener { key ->
            if (key == KEY_OWN_LOOK || key in ALL_LOOK_WATCHED_KEYS) {
                currentLook = prefs.look(context)
            }
        }
        onDispose(stop)
    }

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
    LaunchedEffect(isActive, lifecycleOwner) {
        if (isActive) lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { state.refresh(context) }
    }
    LaunchedEffect(state.whitelistRevision) {
        if (state.whitelistRevision > 0) state.refreshApps(context)
    }

    val lookLabel = lookShortLabel(currentLook)

    CollapsingPage(
        title = stringResource(R.string.app_name),
        navigationIcon = {
            Image(
                painter = painterResource(R.drawable.ic_launcher),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 16.dp)
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
        },
        actions = {
            HomeStatusPill(
                kind = decision.kind,
                modifier = Modifier.padding(end = 14.dp),
            )
        },
        horizontalContentPadding = 14.dp,
        topContentPadding = 4.dp,
        bottomContentPadding = 24.dp,
    ) {
        item(key = "stage") {
            HomeStageCard(
                decision = decision,
                look = currentLook,
                lookLabel = lookLabel,
                appsPreview = state.appsPreview,
                appIcons = state.appIcons,
                onOpenApps = onOpenApps,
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
        item(key = "quick_switches") {
            HomeQuickSwitchesCard(
                islandReplyEnabled = state.islandReplyEnabled,
                onIslandReplyChange = state::updateIslandReply,
                copyCodeEnabled = state.copyCodeEnabled,
                onCopyCodeChange = state::updateCopyCode,
                keepUntilReadEnabled = state.keepUntilReadEnabled,
                onKeepUntilReadChange = state::updateKeepUntilRead,
                recentMessagesEnabled = state.recentMessagesEnabled,
                onRecentMessagesChange = state::updateRecentMessages,
                timeoutSecs = state.defaultTimeoutSecs,
                onSelectTimeoutSeconds = state::updateTimeoutSeconds,
                onOpenCustomTimeout = { showCustomTimeoutDialog = true },
                lookLabel = lookLabel,
                onOpenAppearance = onOpenAppearance,
                modifier = Modifier.animateItem(),
            )
        }
    }

    CustomTimeoutDialog(
        show = showCustomTimeoutDialog,
        currentSeconds = state.defaultTimeoutSecs,
        onDismiss = { showCustomTimeoutDialog = false },
        onSave = { seconds ->
            state.updateTimeoutSeconds(seconds)
            showCustomTimeoutDialog = false
        },
    )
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
private fun HomeQuickSwitchesCard(
    islandReplyEnabled: Boolean,
    onIslandReplyChange: (Boolean) -> Unit,
    copyCodeEnabled: Boolean,
    onCopyCodeChange: (Boolean) -> Unit,
    keepUntilReadEnabled: Boolean,
    onKeepUntilReadChange: (Boolean) -> Unit,
    recentMessagesEnabled: Boolean,
    onRecentMessagesChange: (Boolean) -> Unit,
    timeoutSecs: Long,
    onSelectTimeoutSeconds: (Long) -> Unit,
    onOpenCustomTimeout: () -> Unit,
    lookLabel: String,
    onOpenAppearance: () -> Unit,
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
        PreferenceSwitch(
            title = stringResource(R.string.keep_until_read),
            summary = stringResource(R.string.keep_until_read_summary),
            icon = null,
            checked = keepUntilReadEnabled,
            onCheckedChange = onKeepUntilReadChange,
        )
        PreferenceSwitch(
            title = stringResource(R.string.recent_messages),
            summary = stringResource(R.string.recent_messages_summary),
            icon = null,
            checked = recentMessagesEnabled,
            onCheckedChange = onRecentMessagesChange,
        )
        HomeTimeoutRow(
            timeoutSecs = timeoutSecs,
            keepUntilRead = keepUntilReadEnabled,
            onSelectSeconds = onSelectTimeoutSeconds,
            onOpenCustom = onOpenCustomTimeout,
        )
        BasicComponent(
            title = stringResource(R.string.home_appearance),
            endActions = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = lookLabel,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        softWrap = false,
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
            insideMargin = SettingsItemMargin,
            onClick = onOpenAppearance,
        )
    }
}

@Composable
private fun HomeTimeoutRow(
    timeoutSecs: Long,
    keepUntilRead: Boolean,
    onSelectSeconds: (Long) -> Unit,
    onOpenCustom: () -> Unit,
) {
    val activeSlot = resolveHomeTimeoutSlot(timeoutSecs, keepUntilRead)
    val customLabel = if (isCustomHomeTimeout(timeoutSecs)) {
        stringResource(R.string.seconds_value, timeoutSecs)
    } else {
        stringResource(R.string.message_stay_custom)
    }
    val fontScale = LocalDensity.current.fontScale

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(SettingsItemMargin),
    ) {
        val stackVertically = maxWidth < 340.dp || fontScale >= 1.25f
        val pills: @Composable (Boolean) -> Unit = { fillWidth ->
            HomeTimeoutPills(
                activeSlot = activeSlot,
                customLabel = customLabel,
                fillWidth = fillWidth,
                onSelect5 = { onSelectSeconds(5L) },
                onSelect10 = { onSelectSeconds(10L) },
                onSelectCustom = onOpenCustom,
            )
        }
        if (stackVertically) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_duration_title),
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                pills(true)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.home_duration_title),
                    style = MiuixTheme.textStyles.headline1,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                pills(false)
            }
        }
    }
}

@Composable
private fun HomeTimeoutPills(
    activeSlot: HomeTimeoutSlot,
    customLabel: String,
    fillWidth: Boolean,
    onSelect5: () -> Unit,
    onSelect10: () -> Unit,
    onSelectCustom: () -> Unit,
) {
    val trackShape = RoundedCornerShape(11.dp)
    val itemShape = RoundedCornerShape(9.dp)
    val trackColor = MiuixTheme.colorScheme.secondaryContainer
    val activeBg = MiuixTheme.colorScheme.surface
    val activeText = MiuixTheme.colorScheme.onSurface
    val inactiveText = MiuixTheme.colorScheme.onSurfaceVariantSummary

    LimitedFontScale(TIMEOUT_PILL_MAX_FONT_SCALE) {
        Row(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .clip(trackShape)
                .background(trackColor, trackShape)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val entries = listOf(
                Triple(stringResource(R.string.seconds_value, 5), activeSlot == HomeTimeoutSlot.Short5, onSelect5),
                Triple(stringResource(R.string.seconds_value, 10), activeSlot == HomeTimeoutSlot.Normal10, onSelect10),
                Triple(customLabel, activeSlot == HomeTimeoutSlot.Custom, onSelectCustom),
            )
            entries.forEach { (label, isSelected, onClick) ->
                Box(
                    modifier = Modifier
                        .then(if (fillWidth) Modifier.weight(1f) else Modifier)
                        .heightIn(min = 38.dp)
                        .clip(itemShape)
                        .then(if (isSelected) Modifier.background(activeBg, itemShape) else Modifier)
                        .semantics { selected = isSelected }
                        .clickable(role = Role.RadioButton, onClick = onClick)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) activeText else inactiveText,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomTimeoutDialog(
    show: Boolean,
    currentSeconds: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
) {
    var timeoutText by rememberSaveable(show) { mutableStateOf(currentSeconds.toString()) }
    AppDialog(
        show = show,
        title = stringResource(R.string.auto_disappear),
        summary = stringResource(R.string.auto_disappear_default_note),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AppTextField(
                value = timeoutText,
                onValueChange = { raw -> timeoutText = raw.filter(Char::isDigit).take(9) },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.seconds),
                useLabelAsPlaceholder = true,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                AppActionButton(
                    onClick = {
                        val parsed = timeoutText.toLongOrNull()?.takeIf { it >= 1L } ?: currentSeconds
                        onSave(parsed)
                    },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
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
private const val TIMEOUT_PILL_MAX_FONT_SCALE = 1.25f
