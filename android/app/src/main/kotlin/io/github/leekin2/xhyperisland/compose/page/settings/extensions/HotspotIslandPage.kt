package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.ColorPaletteDialog
import io.github.leekin2.xhyperisland.compose.component.ColorSwatchPreview
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsAction
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.parseHexColor
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.compose.component.toArgbHex
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val DEFAULT_HOTSPOT_ICON_COLOR = Color(0xFF34C759)

@Composable
internal fun HotspotIslandPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scopeFailed = stringResource(R.string.ext_scope_failed)

    val enabled = rememberBooleanPreference(prefs, KEY_HOTSPOT_ISLAND, false)
    val showZero = rememberBooleanPreference(prefs, KEY_HOTSPOT_SHOW_ZERO, false)
    val leftMode = rememberStringPreference(prefs, KEY_HOTSPOT_LEFT_MODE, HOTSPOT_MODE_CLIENTS)
    val rightMode = rememberStringPreference(prefs, KEY_HOTSPOT_RIGHT_MODE, HOTSPOT_MODE_SPEED)
    val iconColor = rememberStringPreference(prefs, KEY_HOTSPOT_ICON_COLOR, "")
    val showColorDialog = remember { mutableStateOf(false) }

    val modeValues = listOf(
        HOTSPOT_MODE_CLIENTS,
        HOTSPOT_MODE_DATA,
        HOTSPOT_MODE_SPEED,
        HOTSPOT_MODE_NONE,
    )
    val modeLabels = listOf(
        stringResource(R.string.ext_hotspot_mode_clients),
        stringResource(R.string.ext_hotspot_mode_data),
        stringResource(R.string.ext_hotspot_mode_speed),
        stringResource(R.string.ext_hotspot_mode_none),
    )

    fun show(message: String) {
        scope.launch { snackbar.showText(message) }
    }

    HookExtensionScaffold(
        title = stringResource(R.string.hotspot_island),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbar) },
        restartPackages = RESTART_SCOPE_ISLAND,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_hotspot_enable),
                    summary = stringResource(R.string.ext_hotspot_summary),
                    icon = null,
                    checked = enabled.value,
                ) { value ->
                    val granted = !value || XposedScopeService.requestScope(
                        context,
                        listOf(PKG_SYSTEM_UI),
                    ).onFailure { show(it.message ?: scopeFailed) }.isSuccess
                    if (granted) {
                        enabled.value = value
                        prefs.putBoolean(KEY_HOTSPOT_ISLAND, value)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_hotspot_show_zero),
                    summary = stringResource(R.string.ext_hotspot_show_zero_summary),
                    icon = null,
                    checked = showZero.value,
                    enabled = enabled.value,
                ) { value ->
                    showZero.value = value
                    prefs.putBoolean(KEY_HOTSPOT_SHOW_ZERO, value)
                }
                PreferenceDropdown(
                    title = stringResource(R.string.ext_hotspot_left_mode),
                    summary = null,
                    icon = null,
                    items = modeLabels,
                    selectedIndex = modeValues.indexOf(leftMode.value).coerceAtLeast(0),
                    enabled = enabled.value,
                ) { index ->
                    leftMode.value = modeValues[index]
                    prefs.putString(KEY_HOTSPOT_LEFT_MODE, modeValues[index])
                }
                PreferenceDropdown(
                    title = stringResource(R.string.ext_hotspot_right_mode),
                    summary = null,
                    icon = null,
                    items = modeLabels,
                    selectedIndex = modeValues.indexOf(rightMode.value).coerceAtLeast(0),
                    enabled = enabled.value,
                ) { index ->
                    rightMode.value = modeValues[index]
                    prefs.putString(KEY_HOTSPOT_RIGHT_MODE, modeValues[index])
                }
                SettingsAction(
                    title = stringResource(R.string.ext_hotspot_icon_color),
                    summary = iconColor.value.ifBlank { stringResource(R.string.default_option) },
                    endContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ColorSwatchPreview(
                                colorHex = iconColor.value,
                                fallback = DEFAULT_HOTSPOT_ICON_COLOR,
                                enabled = enabled.value,
                                modifier = Modifier.padding(end = 10.dp),
                            )
                            top.yukonga.miuix.kmp.basic.Icon(
                                imageVector = MiuixIcons.Symbol.ChevronForward.imageVector,
                                contentDescription = null,
                                tint = if (enabled.value) {
                                    MiuixTheme.colorScheme.onSurfaceVariantActions
                                } else {
                                    MiuixTheme.colorScheme.disabledOnSurface
                                },
                            )
                        }
                    },
                    enabled = enabled.value,
                ) { showColorDialog.value = true }
            }
        }
    }

    ColorPaletteDialog(
        show = showColorDialog.value,
        title = stringResource(R.string.ext_hotspot_icon_color),
        initialColor = parseHexColor(iconColor.value, DEFAULT_HOTSPOT_ICON_COLOR),
        onDismiss = { showColorDialog.value = false },
        onDelete = {
            iconColor.value = ""
            prefs.remove(KEY_HOTSPOT_ICON_COLOR)
            showColorDialog.value = false
        },
    ) { color ->
        iconColor.value = color.toArgbHex()
        prefs.putString(KEY_HOTSPOT_ICON_COLOR, iconColor.value)
        showColorDialog.value = false
    }
}
