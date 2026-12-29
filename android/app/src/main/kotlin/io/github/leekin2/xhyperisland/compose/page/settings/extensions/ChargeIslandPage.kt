package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppTextField
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberLongPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import io.github.leekin2.xhyperisland.utils.HyperOsVersionUtil
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHostState

@Composable
internal fun ChargeIslandPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scopeFailed = stringResource(R.string.ext_scope_failed)
    val enabled = rememberBooleanPreference(prefs, KEY_CHARGE_ISLAND, false)
    val blocked = rememberBooleanPreference(prefs, KEY_CHARGE_BLOCKED, false)
    val leftMode = rememberStringPreference(prefs, KEY_CHARGE_LEFT_MODE, MODE_DEFAULT)
    val rightMode = rememberStringPreference(prefs, KEY_CHARGE_RIGHT_MODE, MODE_DEFAULT)
    val durationMode = rememberStringPreference(prefs, KEY_CHARGE_DURATION_MODE, MODE_DEFAULT)
    val durationSeconds = rememberLongPreference(prefs, KEY_CHARGE_DURATION_SECONDS, DEFAULT_CHARGE_DURATION)
    val outerGlow = rememberBooleanPreference(prefs, KEY_CHARGE_OUTER_GLOW, false)
    val glowSupported = remember { HyperOsVersionUtil.hasAndroid16SystemUi() }
    val durationDraft = remember(durationSeconds.value) { mutableStateOf(durationSeconds.value.toString()) }
    val modeValues = listOf(MODE_DEFAULT, MODE_POWER, MODE_VOLTAGE, MODE_CURRENT, MODE_LEVEL, MODE_TEMPERATURE)
    val modeLabels = listOf(
        stringResource(R.string.default_option),
        stringResource(R.string.ext_power),
        stringResource(R.string.ext_voltage),
        stringResource(R.string.ext_current),
        stringResource(R.string.battery),
        stringResource(R.string.ext_battery_temperature),
    )
    val durationValues = listOf(MODE_DEFAULT, DURATION_CUSTOM, DURATION_PERSISTENT)

    fun show(message: String) { scope.launch { snackbar.showText(message) } }

    HookExtensionScaffold(
        title = stringResource(R.string.charge_island),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbar) },
        restartPackages = RESTART_SCOPE_ISLAND,
    ) {
        xAppsConflictNoteItem()
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_charge_enable),
                    summary = null,
                    icon = null,
                    checked = enabled.value,
                ) { value ->
                    val granted = !value || XposedScopeService.requestScope(
                        context,
                        listOf("com.android.systemui"),
                    ).onFailure { show(it.message ?: scopeFailed) }.isSuccess
                    if (granted) {
                        enabled.value = value
                        prefs.putBoolean(KEY_CHARGE_ISLAND, value)
                    }
                }
                PreferenceSwitch(
                    title = stringResource(R.string.ext_charge_block),
                    summary = null,
                    icon = null,
                    checked = blocked.value,
                    enabled = enabled.value,
                ) { value ->
                    blocked.value = value
                    prefs.putBoolean(KEY_CHARGE_BLOCKED, value)
                }
                AnimatedVisibility(visible = !blocked.value) {
                    Column {
                        PreferenceDropdown(
                            title = stringResource(R.string.ext_charge_left_mode),
                            summary = null,
                            icon = null,
                            items = modeLabels,
                            selectedIndex = modeValues.indexOf(leftMode.value).coerceAtLeast(0),
                            enabled = enabled.value,
                        ) { index -> leftMode.value = modeValues[index]; prefs.putString(KEY_CHARGE_LEFT_MODE, modeValues[index]) }
                        PreferenceDropdown(
                            title = stringResource(R.string.ext_charge_right_mode),
                            summary = null,
                            icon = null,
                            items = modeLabels,
                            selectedIndex = modeValues.indexOf(rightMode.value).coerceAtLeast(0),
                            enabled = enabled.value,
                        ) { index -> rightMode.value = modeValues[index]; prefs.putString(KEY_CHARGE_RIGHT_MODE, modeValues[index]) }
                        PreferenceDropdown(
                            title = stringResource(R.string.ext_duration),
                            summary = null,
                            icon = null,
                            items = listOf(
                                stringResource(R.string.default_option),
                                stringResource(R.string.ext_custom),
                                stringResource(R.string.ext_persistent),
                            ),
                            selectedIndex = durationValues.indexOf(durationMode.value).coerceAtLeast(0),
                            enabled = enabled.value,
                        ) { index ->
                            durationMode.value = durationValues[index]
                            prefs.putString(KEY_CHARGE_DURATION_MODE, durationValues[index])
                        }
                        AnimatedVisibility(enabled.value && durationMode.value == DURATION_CUSTOM) {
                            AppTextField(
                                value = durationDraft.value,
                                onValueChange = { input ->
                                    val digits = input.filter(Char::isDigit).take(5)
                                    durationDraft.value = digits
                                    digits.toLongOrNull()?.coerceIn(1L, 86400L)?.let { value ->
                                        durationSeconds.value = value
                                        prefs.putLong(KEY_CHARGE_DURATION_SECONDS, value)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                                label = stringResource(R.string.ext_custom_duration),
                                useLabelAsPlaceholder = true,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                        PreferenceSwitch(
                            title = stringResource(R.string.outer_glow),
                            summary = stringResource(
                                if (glowSupported) R.string.ext_charge_glow_summary else R.string.requires_android_16,
                            ),
                            icon = null,
                            checked = outerGlow.value && glowSupported,
                            enabled = enabled.value && glowSupported,
                        ) { value -> outerGlow.value = value; prefs.putBoolean(KEY_CHARGE_OUTER_GLOW, value) }
                    }
                }
            }
        }
    }
}
