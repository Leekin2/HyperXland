package io.github.leekin2.xhyperisland.compose.page.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.xposed.reply.ReplyDemo

@Composable
internal fun MessageReplyPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val islandReply = rememberBooleanPreference(prefs, CorePrefKeys.PREF_ISLAND_REPLY, false)
    val copyCode = rememberBooleanPreference(prefs, CorePrefKeys.PREF_COPY_CODE, false)
    val xiaomiReplyBox = rememberBooleanPreference(prefs, CorePrefKeys.PREF_XIAOMI_REPLY_BOX, false)

    DetailPage(title = stringResource(R.string.settings_messages_reply), onBack = onBack) {
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    stringResource(R.string.island_reply),
                    stringResource(R.string.island_reply_summary),
                    null,
                    islandReply.value,
                ) { islandReply.value = it; prefs.putBoolean(CorePrefKeys.PREF_ISLAND_REPLY, it) }
                // The sample does not need the switch, so people can look before turning it on.
                SettingsActionWithArrow(
                    stringResource(R.string.island_reply_test),
                    summary = stringResource(R.string.island_reply_test_summary),
                ) { ReplyDemo.open(context) }
                PreferenceSwitch(
                    stringResource(R.string.copy_code),
                    stringResource(R.string.copy_code_summary),
                    null,
                    copyCode.value,
                ) { copyCode.value = it; prefs.putBoolean(CorePrefKeys.PREF_COPY_CODE, it) }
            }
        }
        item {
            SectionTitle(stringResource(R.string.notification_panel_section))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    stringResource(R.string.xiaomi_reply_box),
                    stringResource(R.string.xiaomi_reply_box_summary),
                    null,
                    xiaomiReplyBox.value,
                ) { xiaomiReplyBox.value = it; prefs.putBoolean(CorePrefKeys.PREF_XIAOMI_REPLY_BOX, it) }
            }
        }
    }
}
