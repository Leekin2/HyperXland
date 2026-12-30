package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.animation.AnimatedVisibility
import io.github.leekin2.xhyperisland.data.FeatureDefaults
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference

import androidx.compose.foundation.lazy.LazyListScope

@Composable
internal fun AppearanceIconPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    AppearanceDetailPage(title = stringResource(R.string.appearance_icon), onBack = onBack) {
        appearanceIconItems(prefs)
    }
}

internal fun LazyListScope.appearanceIconItems(prefs: FlutterPrefsRepository) {
    item {
        val roundIcon = rememberBooleanPreference(prefs, KEY_ROUND_ICON, FeatureDefaults.ROUND_ICON)
        AppCard(modifier = Modifier.fillMaxWidth()) {
            LongPreferenceSlider(prefs, KEY_ICON_SIZE, R.string.icon_size, 50, 150, 100, unit = SliderUnit.Percent)
            PreferenceSwitch(
                title = stringResource(R.string.round_icon),
                summary = stringResource(R.string.round_icon_summary),
                icon = null,
                checked = roundIcon.value,
            ) {
                roundIcon.value = it
                if (it) prefs.remove(KEY_ROUND_ICON) else prefs.putBoolean(KEY_ROUND_ICON, false)
            }
            AnimatedVisibility(roundIcon.value) {
                LongPreferenceSlider(prefs, KEY_ROUND_RADIUS, R.string.round_icon_radius, 0, 100, 40, unit = SliderUnit.Percent)
            }
            DoublePreferenceSlider(prefs, KEY_ICON_PADDING, R.string.icon_padding, 0.0, 10.0, 8.0, decimals = 1)
        }
    }
    item {
        AppCard(modifier = Modifier.fillMaxWidth()) {
            val iconColor = rememberStringPreference(prefs, KEY_ICON_COLOR, "default")
            val values = listOf("default", "black", "follow_status_bar", "invert_status_bar")
            PreferenceDropdown(
                title = stringResource(R.string.icon_color),
                summary = stringResource(R.string.icon_color_summary),
                icon = null,
                items = listOf(
                    stringResource(R.string.default_option),
                    stringResource(R.string.black),
                    stringResource(R.string.follow_status_bar),
                    stringResource(R.string.invert_status_bar),
                ),
                selectedIndex = values.indexOf(iconColor.value).coerceAtLeast(0),
            ) { index ->
                val value = values[index]
                iconColor.value = value
                if (value == "default") prefs.remove(KEY_ICON_COLOR)
                else prefs.putString(KEY_ICON_COLOR, value)
            }
        }
    }
}
