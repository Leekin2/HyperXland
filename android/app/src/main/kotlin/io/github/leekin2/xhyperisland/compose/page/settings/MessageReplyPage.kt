package io.github.leekin2.xhyperisland.compose.page.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.AppTextField
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberStringPreference
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.xposed.reply.QuickReplies
import io.github.leekin2.xhyperisland.xposed.reply.ReplyDemo
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MessageReplyPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val islandReply = rememberBooleanPreference(prefs, CorePrefKeys.PREF_ISLAND_REPLY, false)
    val quickRepliesEnabled = rememberBooleanPreference(prefs, CorePrefKeys.PREF_ISLAND_QUICK_REPLIES, false)
    val quickRepliesRaw = rememberStringPreference(prefs, CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS, "")
    val recentMessages = rememberBooleanPreference(prefs, CorePrefKeys.PREF_RECENT_MESSAGES, false)
    val copyCode = rememberBooleanPreference(prefs, CorePrefKeys.PREF_COPY_CODE, false)
    val callIsland = rememberBooleanPreference(prefs, CorePrefKeys.PREF_CALL_ISLAND, false)
    val xiaomiReplyBox = rememberBooleanPreference(prefs, CorePrefKeys.PREF_XIAOMI_REPLY_BOX, false)
    var showQuickRepliesDialog by remember { mutableStateOf(false) }

    val quickReplies = remember(quickRepliesRaw.value, quickRepliesEnabled.value) {
        if (prefs.contains(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS)) {
            QuickReplies.decode(quickRepliesRaw.value)
        } else {
            QuickReplies.defaults(context)
        }
    }

    DetailPage(title = stringResource(R.string.settings_messages_reply), onBack = onBack) {
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    stringResource(R.string.island_reply),
                    stringResource(R.string.island_reply_summary),
                    null,
                    islandReply.value,
                ) { islandReply.value = it; prefs.putBoolean(CorePrefKeys.PREF_ISLAND_REPLY, it) }
                if (islandReply.value) {
                    PreferenceSwitch(
                        stringResource(R.string.island_quick_replies),
                        stringResource(R.string.island_quick_replies_summary),
                        null,
                        quickRepliesEnabled.value,
                    ) { enabled ->
                        if (enabled && !prefs.contains(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS)) {
                            val seeded = QuickReplies.encode(QuickReplies.defaults(context))
                            quickRepliesRaw.value = seeded
                            prefs.putString(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS, seeded)
                        }
                        quickRepliesEnabled.value = enabled
                        prefs.putBoolean(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES, enabled)
                    }
                    if (quickRepliesEnabled.value) {
                        SettingsActionWithArrow(
                            title = stringResource(R.string.island_quick_replies_edit),
                            summary = quickReplies.takeIf { it.isNotEmpty() }?.joinToString(" · ")
                                ?: stringResource(R.string.island_quick_replies_empty),
                        ) { showQuickRepliesDialog = true }
                    }
                }
                // The sample does not need the switch, so people can look before turning it on.
                SettingsActionWithArrow(
                    stringResource(R.string.island_reply_test),
                    summary = stringResource(R.string.island_reply_test_summary),
                ) { ReplyDemo.open(context) }
                PreferenceSwitch(
                    stringResource(R.string.recent_messages),
                    stringResource(R.string.recent_messages_summary),
                    null,
                    recentMessages.value,
                ) { recentMessages.value = it; prefs.putBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, it) }
                PreferenceSwitch(
                    stringResource(R.string.copy_code),
                    stringResource(R.string.copy_code_summary),
                    null,
                    copyCode.value,
                ) { copyCode.value = it; prefs.putBoolean(CorePrefKeys.PREF_COPY_CODE, it) }
                PreferenceSwitch(
                    stringResource(R.string.call_island),
                    stringResource(R.string.call_island_summary),
                    null,
                    callIsland.value,
                ) { callIsland.value = it; prefs.putBoolean(CorePrefKeys.PREF_CALL_ISLAND, it) }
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

    QuickRepliesEditDialog(
        show = showQuickRepliesDialog,
        items = quickReplies,
        onDismiss = { showQuickRepliesDialog = false },
        onSave = { updated ->
            val encoded = QuickReplies.encode(updated)
            quickRepliesRaw.value = encoded
            prefs.putString(CorePrefKeys.PREF_ISLAND_QUICK_REPLIES_ITEMS, encoded)
            showQuickRepliesDialog = false
        },
    )
}

@Composable
private fun QuickRepliesEditDialog(
    show: Boolean,
    items: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val slots = remember(show, items) {
        mutableStateListOf<String>().apply {
            for (index in 0 until QuickReplies.MAX_COUNT) {
                add(items.getOrElse(index) { "" })
            }
        }
    }

    AppDialog(
        show = show,
        title = stringResource(R.string.island_quick_replies_edit),
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (index in 0 until QuickReplies.MAX_COUNT) {
                AppTextField(
                    value = slots[index],
                    onValueChange = { candidate ->
                        slots[index] = QuickReplies.sanitizeDraftInput(candidate)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = stringResource(R.string.island_quick_replies_hint, index + 1),
                    useLabelAsPlaceholder = true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = if (index == QuickReplies.MAX_COUNT - 1) ImeAction.Done else ImeAction.Next,
                    ),
                )
            }
            Text(
                text = stringResource(R.string.island_quick_replies_limit_note),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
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
                    onClick = { onSave(slots.toList()) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }
}
