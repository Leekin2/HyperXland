package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdownWithSummary
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository

@Composable
internal fun IslandLookSection(prefs: FlutterPrefsRepository) {
    var look by remember(prefs) { mutableStateOf(prefs.look()) }
    var hasOwn by remember(prefs) { mutableStateOf(prefs.hasOwnLook()) }
    DisposableEffect(prefs) {
        val stop = prefs.addChangeListener { key ->
            if (key == KEY_OWN_LOOK) hasOwn = prefs.hasOwnLook()
            else if (LOOK_VALUES.any { it.key == key }) look = prefs.look()
        }
        onDispose(stop)
    }
    val looks = IslandLook.entries.filter { it != IslandLook.OWN || look == IslandLook.OWN || hasOwn }
    val items = looks.map { choice ->
        when (choice) {
            IslandLook.HYPEROS -> "HyperOS" to stringResource(R.string.look_hyperos_summary)
            IslandLook.IOS -> stringResource(R.string.look_ios) to stringResource(R.string.look_ios_summary)
            IslandLook.OWN -> stringResource(R.string.look_own) to stringResource(R.string.look_own_summary)
        }
    }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        PreferenceDropdownWithSummary(
            title = stringResource(R.string.look_title),
            summary = items[looks.indexOf(look)].second,
            icon = null,
            items = items,
            selectedIndex = looks.indexOf(look),
        ) { prefs.chooseLook(looks[it]) }
    }
}
