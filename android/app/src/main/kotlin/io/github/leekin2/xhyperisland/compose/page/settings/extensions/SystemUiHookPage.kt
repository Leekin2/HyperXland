package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarIconLook
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarIconsHook
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.LongPreferenceSlider
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.SliderUnit
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.component.PreferenceSlider
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsAction
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberLongPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.data.SystemUiEffectLevel
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import io.github.leekin2.xhyperisland.xposed.hook.SystemUI.extensions.StatusBarScrollToTopHook.StatusBarScrollToTopMode
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward

@Composable
internal fun SystemUiHookPage(
    prefs: FlutterPrefsRepository,
    onOpenDetail: (ExtensionSettingsDetail) -> Unit,
    onBack: () -> Unit,
) {
    val actions = rememberHookScopeActions()
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val restartRequired = stringResource(R.string.restart_scope_app)
    val restartAction = stringResource(R.string.home_restart_action)
    val enabledText = stringResource(R.string.state_enabled)
    val disabledText = stringResource(R.string.state_disabled)

    val smooth = rememberBooleanPreference(prefs, KEY_SMOOTH_ISLAND, false)
    var showSmoothWarning by remember { mutableStateOf(false) }
    val smoothingState = remember(KEY_SMOOTHING) {
        mutableFloatStateOf(prefs.getDouble(KEY_SMOOTHING, DEFAULT_SMOOTHING).toFloat())
    }
    val lockscreenNegativePage = rememberBooleanPreference(
        prefs,
        KEY_LOCKSCREEN_NEGATIVE_PAGE_ENABLED,
        prefs.getBoolean(KEY_LOCKSCREEN_DEVICE_CENTER, false) ||
            prefs.getString(KEY_LOCKSCREEN_NEGATIVE_PAGE_MODE, LOCKSCREEN_PAGE_MODE_DEVICE_CENTER) ==
            LOCKSCREEN_PAGE_MODE_WIDGETS,
    )
    val unlockAll = rememberBooleanPreference(prefs, KEY_UNLOCK_ALL_FOCUS, false)
    val hideFaceIcon = rememberBooleanPreference(prefs, KEY_HIDE_FACE_UNLOCK_ICON, false)
    val iconAdjustment = rememberBooleanPreference(prefs, KEY_SMALL_ICON_ADJUSTMENT, false)
    val iconOpacityState = remember(KEY_SMALL_ICON_OPACITY) {
        mutableFloatStateOf(prefs.getDouble(KEY_SMALL_ICON_OPACITY, DEFAULT_ICON_OPACITY).toFloat())
    }
    val wifiTileDisconnect = rememberBooleanPreference(prefs, KEY_WIFI_TILE_DISCONNECT, false)
    val disableBleUnlockToast = rememberBooleanPreference(prefs, KEY_DISABLE_BLE_UNLOCK_TOAST, false)
    val disableStatusBarPrivacyDot = rememberBooleanPreference(
        prefs,
        KEY_DISABLE_STATUS_BAR_PRIVACY_DOT,
        false,
    )
    val hideStatusBar = rememberBooleanPreference(prefs, KEY_HIDE_STATUS_BAR, false)
    val hideStatusBarLockscreen = rememberBooleanPreference(prefs, KEY_HIDE_STATUS_BAR_LOCKSCREEN, false)

    val scrollToTopMode = rememberStringPreference(
        prefs,
        StatusBarScrollToTopMode.KEY,
        StatusBarScrollToTopMode.SYSTEM.storedValue,
    )
    val effectLevel = rememberLongPreference(
        prefs,
        SystemUiEffectLevel.KEY,
        SystemUiEffectLevel.SYSTEM.toLong(),
    )

    val android16SystemUi = remember { HyperOsVersionUtil.hasAndroid16SystemUi() }
    val statusBarTapSupported = remember { HyperOsVersionUtil.isStatusBarTapSupported() }

    val applySmoothIsland: (Boolean) -> Unit = { value ->
        if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
            smooth.value = value
            prefs.putBoolean(KEY_SMOOTH_ISLAND, value)
        }
    }

    HookExtensionScaffold(
        title = stringResource(R.string.system_ui),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(actions.snackbar) },
        restartPackages = RESTART_SCOPE_SYSTEM_UI,
        restartDialogState = actions.restartDialogVisible,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceDropdown(
                    title = stringResource(R.string.ext_system_ui_effect_level),
                    summary = stringResource(R.string.ext_system_ui_effect_level_summary),
                    icon = null,
                    items = listOf(stringResource(R.string.follow_system)) +
                        SystemUiEffectLevel.levels.map { it.toString() },
                    selectedIndex = SystemUiEffectLevel.fromStoredValue(effectLevel.value),
                ) { index ->
                    if (index != SystemUiEffectLevel.fromStoredValue(effectLevel.value) &&
                        actions.request(index != SystemUiEffectLevel.SYSTEM, listOf(PKG_SYSTEM_UI), scopeFailed)
                    ) {
                        effectLevel.value = index.toLong()
                        prefs.putLong(SystemUiEffectLevel.KEY, index.toLong())
                        actions.showRestart(restartRequired, restartAction)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.smooth_island),
                    summary = stringResource(R.string.smooth_island_summary),
                    icon = null,
                    checked = smooth.value,
                ) { value ->
                    if (value) {
                        showSmoothWarning = true
                    } else {
                        applySmoothIsland(false)
                    }
                }
                AnimatedVisibility(smooth.value) {
                    PreferenceSlider(
                        title = stringResource(R.string.ext_smoothing),
                        icon = null,
                        value = smoothingState.floatValue,
                        valueText = "%.2f".format(smoothingState.floatValue),
                        valueRange = 0f..1f,
                        steps = 19,
                        resetVisible = smoothingState.floatValue.toDouble() != DEFAULT_SMOOTHING,
                        onReset = {
                            smoothingState.floatValue = DEFAULT_SMOOTHING.toFloat()
                            prefs.remove(KEY_SMOOTHING)
                        },
                        onValueChange = { smoothingState.floatValue = it },
                        onValueChangeFinished = {
                            prefs.putDouble(KEY_SMOOTHING, smoothingState.floatValue.toDouble())
                        },
                    )
                }
                SettingsAction(
                    title = stringResource(R.string.ext_lockscreen_negative_page),
                    summary = stringResource(
                        when {
                            !android16SystemUi -> R.string.requires_android_16
                            lockscreenNegativePage.value -> R.string.state_enabled
                            else -> R.string.state_disabled
                        },
                    ),
                    endIcon = if (android16SystemUi) MiuixIcons.Symbol.ChevronForward.imageVector else null,
                    enabled = android16SystemUi,
                ) { onOpenDetail(ExtensionSettingsDetail.LockscreenNegativePage) }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_unlock_all_focus),
                    summary = stringResource(R.string.ext_unlock_all_focus_summary),
                    icon = null,
                    checked = unlockAll.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        unlockAll.value = value
                        prefs.putBoolean(KEY_UNLOCK_ALL_FOCUS, value)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_hide_face_icon),
                    summary = stringResource(R.string.ext_hide_face_icon_summary),
                    icon = null,
                    checked = hideFaceIcon.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        hideFaceIcon.value = value
                        prefs.putBoolean(KEY_HIDE_FACE_UNLOCK_ICON, value)
                        actions.showRestart(restartRequired, restartAction)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_small_icon),
                    summary = if (iconAdjustment.value) {
                        stringResource(R.string.ext_small_icon_enabled)
                    } else {
                        stringResource(R.string.ext_small_icon_disabled)
                    },
                    icon = null,
                    checked = iconAdjustment.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        iconAdjustment.value = value
                        prefs.putBoolean(KEY_SMALL_ICON_ADJUSTMENT, value)
                    }
                }
                AnimatedVisibility(iconAdjustment.value) {
                    PreferenceSlider(
                        title = stringResource(R.string.ext_opacity),
                        icon = null,
                        value = iconOpacityState.floatValue,
                        valueText = stringResource(R.string.percent_value, (iconOpacityState.floatValue * 100).toInt()),
                        valueRange = 0f..1f,
                        steps = 19,
                        resetVisible = iconOpacityState.floatValue.toDouble() != DEFAULT_ICON_OPACITY,
                        onReset = {
                            iconOpacityState.floatValue = DEFAULT_ICON_OPACITY.toFloat()
                            prefs.remove(KEY_SMALL_ICON_OPACITY)
                        },
                        onValueChange = { iconOpacityState.floatValue = it },
                        onValueChangeFinished = {
                            prefs.putDouble(KEY_SMALL_ICON_OPACITY, iconOpacityState.floatValue.toDouble())
                        },
                    )
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_wifi_tile_disconnect),
                    summary = stringResource(R.string.ext_wifi_tile_disconnect_summary),
                    icon = null,
                    checked = wifiTileDisconnect.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        wifiTileDisconnect.value = value
                        prefs.putBoolean(KEY_WIFI_TILE_DISCONNECT, value)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_disable_ble_unlock_toast),
                    summary = null,
                    icon = null,
                    checked = disableBleUnlockToast.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        disableBleUnlockToast.value = value
                        prefs.putBoolean(KEY_DISABLE_BLE_UNLOCK_TOAST, value)
                    }
                }
                PreferenceDropdown(
                    title = stringResource(R.string.ext_status_bar_scroll_to_top),
                    summary = if (statusBarTapSupported) null else stringResource(R.string.requires_hyperos_3_0_300),
                    icon = null,
                    enabled = statusBarTapSupported,
                    items = listOf(
                        stringResource(R.string.follow_system),
                        stringResource(R.string.ext_status_bar_scroll_double_tap),
                        stringResource(R.string.ext_status_bar_scroll_disabled),
                        stringResource(R.string.ext_status_bar_scroll_long_press),
                    ),
                    selectedIndex = StatusBarScrollToTopMode.fromStoredValue(scrollToTopMode.value).ordinal,
                ) { index ->
                    val mode = StatusBarScrollToTopMode.entries[index]
                    if (mode.storedValue != scrollToTopMode.value &&
                        actions.request(mode != StatusBarScrollToTopMode.SYSTEM, listOf(PKG_SYSTEM_UI), scopeFailed)
                    ) {
                        scrollToTopMode.value = mode.storedValue
                        prefs.putString(StatusBarScrollToTopMode.KEY, mode.storedValue)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_disable_status_bar_privacy_dot),
                    summary = stringResource(R.string.ext_disable_status_bar_privacy_dot_summary),
                    icon = null,
                    checked = disableStatusBarPrivacyDot.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        disableStatusBarPrivacyDot.value = value
                        prefs.putBoolean(KEY_DISABLE_STATUS_BAR_PRIVACY_DOT, value)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_hide_status_bar),
                    summary = stringResource(R.string.ext_hide_status_bar_summary),
                    icon = null,
                    checked = hideStatusBar.value,
                ) { value ->
                    if (actions.request(value, listOf(PKG_SYSTEM_UI), scopeFailed)) {
                        hideStatusBar.value = value
                        prefs.putBoolean(KEY_HIDE_STATUS_BAR, value)
                    }
                }
                AnimatedVisibility(hideStatusBar.value) {
                    PreferenceSwitch(
                        title = stringResource(R.string.ext_hide_status_bar_lockscreen),
                        summary = stringResource(R.string.ext_hide_status_bar_lockscreen_summary),
                        icon = null,
                        checked = hideStatusBarLockscreen.value,
                    ) { value ->
                        hideStatusBarLockscreen.value = value
                        prefs.putBoolean(KEY_HIDE_STATUS_BAR_LOCKSCREEN, value)
                    }
                }
            }
        }
        item {
            SectionTitle(stringResource(R.string.ext_status_bar_icons))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                LongPreferenceSlider(
                    prefs = prefs,
                    key = StatusBarIconsHook.PREF_SCALE,
                    titleRes = R.string.ext_status_bar_icon_size,
                    minimum = StatusBarIconLook.SCALE.first.toLong(),
                    maximum = StatusBarIconLook.SCALE.last.toLong(),
                    default = StatusBarIconLook.DEFAULT_SCALE.toLong(),
                    increment = 5,
                    unit = SliderUnit.Percent,
                    followSystemAtDefault = true,
                )
                LongPreferenceSlider(
                    prefs = prefs,
                    key = StatusBarIconsHook.PREF_OFFSET_Y,
                    titleRes = R.string.ext_status_bar_icon_height,
                    minimum = StatusBarIconLook.OFFSET_Y.first.toLong(),
                    maximum = StatusBarIconLook.OFFSET_Y.last.toLong(),
                    default = 0,
                )
                LongPreferenceSlider(
                    prefs = prefs,
                    key = StatusBarIconsHook.PREF_SIDE_INSET,
                    titleRes = R.string.ext_status_bar_icon_side,
                    minimum = StatusBarIconLook.SIDE_INSET.first.toLong(),
                    maximum = StatusBarIconLook.SIDE_INSET.last.toLong(),
                    default = 0,
                )
            }
        }
    }

    AppDialog(
        show = showSmoothWarning,
        title = stringResource(R.string.smooth_island_warning_title),
        summary = stringResource(R.string.smooth_island_warning_message),
        onDismissRequest = { showSmoothWarning = false },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppActionTextButton(
                text = stringResource(R.string.cancel),
                onClick = { showSmoothWarning = false },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            AppActionTextButton(
                text = stringResource(R.string.confirm),
                onClick = {
                    showSmoothWarning = false
                    applySmoothIsland(true)
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}
