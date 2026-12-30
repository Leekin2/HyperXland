package io.github.leekin2.xhyperisland.compose.page.settings.appearance

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdownWithSummary
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun IslandLookSection(prefs: FlutterPrefsRepository) {
    val context = LocalContext.current
    var look by remember(prefs) { mutableStateOf(prefs.look(context)) }
    var hasOwn by remember(prefs) { mutableStateOf(prefs.hasOwnLook()) }
    DisposableEffect(prefs) {
        val stop = prefs.addChangeListener { key ->
            if (key == KEY_OWN_LOOK) hasOwn = prefs.hasOwnLook()
            else if (key in ALL_LOOK_WATCHED_KEYS) look = prefs.look(context)
        }
        onDispose(stop)
    }
    val looks = IslandLook.entries.filter { it != IslandLook.OWN || look == IslandLook.OWN || hasOwn }
    val items = looks.map { choice ->
        when (choice) {
            IslandLook.HYPEROS -> stringResource(R.string.look_plain) to stringResource(R.string.look_hyperos_summary)
            IslandLook.IOS -> stringResource(R.string.look_ios) to stringResource(R.string.look_ios_summary)
            IslandLook.SOFT_GLASS -> stringResource(R.string.look_soft_glass) to stringResource(R.string.look_soft_glass_credit)
            IslandLook.OWN -> stringResource(R.string.look_own) to stringResource(R.string.look_own_summary)
        }
    }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            IslandLookPreview(
                look = look,
                modifier = Modifier.padding(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 6.dp),
            )
            PreferenceDropdownWithSummary(
                title = stringResource(R.string.look_title),
                summary = items[looks.indexOf(look)].second,
                icon = null,
                items = items,
                selectedIndex = looks.indexOf(look),
            ) { prefs.chooseLook(context, looks[it]) }
            if (look == IslandLook.SOFT_GLASS) {
                Text(
                    text = stringResource(R.string.look_soft_glass_credit),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                )
            }
        }
    }
}
