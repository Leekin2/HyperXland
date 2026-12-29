package io.github.leekin2.xhyperisland.compose.page.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppTextField
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AiCustomFieldsDialog
import io.github.leekin2.xhyperisland.compose.component.AiModelPickerDialog
import io.github.leekin2.xhyperisland.compose.component.aiErrorText
import io.github.leekin2.xhyperisland.compose.component.rememberLocalNetworkAccess
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.PreferenceSlider
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.WarningBannerCard
import io.github.leekin2.xhyperisland.compose.data.AiConfigSettings
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.service.AiConfigService
import io.github.leekin2.xhyperisland.compose.service.TestNotificationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
internal fun AiConfigPage(
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarState = remember { SnackbarHostState() }
    val network = rememberLocalNetworkAccess()
    val initial = remember { prefs.aiConfigSettings() }
    val defaults = remember { AiConfigSettings() }
    var saved by remember { mutableStateOf(initial) }
    var draft by remember { mutableStateOf(initial) }
    var notificationContent by rememberSaveable {
        mutableStateOf(context.getString(R.string.ai_default_notification))
    }
    var keyObscured by remember { mutableStateOf(true) }
    var showModels by remember { mutableStateOf(false) }
    var showCustomFields by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var sendingNormal by remember { mutableStateOf(false) }
    var sendingAi by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<AiTestResult?>(null) }

    val urlEmpty = stringResource(R.string.ai_url_empty)
    val savedMessage = stringResource(R.string.ai_saved)
    val notificationSent = stringResource(R.string.ai_notification_sent)
    val aiNotificationSent = stringResource(R.string.ai_ai_notification_sent)
    val previewUnavailable = stringResource(R.string.island_preview_unavailable)
    val defaultNotification = stringResource(R.string.ai_default_notification)
    val testNotificationTitle = stringResource(R.string.ai_test_notification_title)
    val testSample = stringResource(R.string.ai_test_sample)
    val thinkingError = stringResource(R.string.ai_thinking_error)
    val invalidJsonError = stringResource(R.string.ai_invalid_json)
    val emptyJsonError = stringResource(R.string.ai_empty_json)
    val localNetworkNeeded = stringResource(R.string.local_network_needed)

    fun persistImmediate(update: (AiConfigSettings) -> AiConfigSettings) {
        draft = update(draft)
        saved = update(saved)
        prefs.setAiConfigSettings(saved)
    }

    fun save() {
        val value = draft.copy(
            url = draft.url.trim(),
            apiKey = draft.apiKey.trim(),
            model = draft.model.trim(),
            prompt = draft.prompt.trim(),
        )
        draft = value
        saved = value
        prefs.setAiConfigSettings(value)
        scope.launch { snackbarState.showText(savedMessage) }
    }

    fun testConnection() {
        if (draft.url.isBlank()) {
            testResult = AiTestResult(false, urlEmpty)
            return
        }
        testing = true
        testResult = null
        network.whenAsked(draft.url) { allowed ->
            scope.launch {
                testResult = if (!allowed) AiTestResult(false, localNetworkNeeded) else runCatching {
                    withContext(Dispatchers.IO) { AiConfigService.testConnection(draft, testSample) }
                }.fold(
                    onSuccess = { AiTestResult(true, it) },
                    onFailure = { AiTestResult(false, aiErrorText(context, it)) },
                )
                testing = false
            }
        }
    }

    /** Runs [action] when there is an address and the server behind it may be reached. */
    fun withServer(action: () -> Unit) {
        if (draft.url.isBlank()) {
            scope.launch { snackbarState.showText(urlEmpty) }
            return
        }
        network.whenAsked(draft.url) { allowed ->
            if (allowed) action() else scope.launch { snackbarState.showText(localNetworkNeeded) }
        }
    }

    fun sendNotification(useAi: Boolean) {
        scope.launch {
            if (useAi) sendingAi = true else sendingNormal = true
            runCatching {
                val content = notificationContent.trim().ifEmpty { defaultNotification }
                val (sendTitle, sendBody) = if (useAi) {
                    withContext(Dispatchers.IO) {
                        AiConfigService.requestNotificationText(
                            settings = draft,
                            sampleTitle = testNotificationTitle,
                            sampleBody = content,
                            thinkingError = thinkingError,
                            invalidJsonError = invalidJsonError,
                            emptyJsonError = emptyJsonError,
                        )
                    }
                } else {
                    testNotificationTitle to content
                }
                suspendCancellableCoroutine<Boolean> { cont ->
                    TestNotificationService.sendCustom(context, sendTitle, sendBody, true, true) { ok ->
                        if (cont.isActive) cont.resume(ok)
                    }
                }
            }.onSuccess { posted ->
                snackbarState.showText(
                    when {
                        !posted -> previewUnavailable
                        useAi -> aiNotificationSent
                        else -> notificationSent
                    },
                )
            }.onFailure {
                snackbarState.showText(aiErrorText(context, it))
            }
            if (useAi) sendingAi = false else sendingNormal = false
        }
    }

    DetailPage(
        title = stringResource(R.string.ai_summary),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbarState) },
    ) {
        item {
            SectionTitle(stringResource(R.string.ai_section))
            AppCard {
                SwitchPreference(
                    checked = draft.enabled,
                    onCheckedChange = { enabled -> persistImmediate { it.copy(enabled = enabled) } },
                    title = stringResource(R.string.ai_enabled),
                    summary = stringResource(R.string.ai_enabled_summary),
                    insideMargin = ITEM_MARGIN,
                )
            }
        }

        item {
            WarningBannerCard(text = stringResource(R.string.ai_warning))
        }

        item {
            SectionTitle(stringResource(R.string.ai_api_section))
            AppCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    AppTextField(
                        value = draft.url,
                        onValueChange = { draft = draft.copy(url = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.ai_url),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                    )
                    AppTextField(
                        value = draft.apiKey,
                        onValueChange = { draft = draft.copy(apiKey = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.ai_api_key),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        visualTransformation = if (keyObscured) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                        trailingIcon = {
                            IconButton(onClick = { keyObscured = !keyObscured }) {
                                Icon(
                                    if (keyObscured) MiuixIcons.Symbol.Show.imageVector else MiuixIcons.Symbol.Hide.imageVector,
                                    contentDescription = stringResource(
                                        if (keyObscured) R.string.show_secret else R.string.hide_secret,
                                    ),
                                )
                            }
                        },
                    )
                    AppTextField(
                        value = draft.model,
                        onValueChange = { draft = draft.copy(model = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.ai_model),
                        useLabelAsPlaceholder = true,
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { withServer { showModels = true } }) {
                                Icon(
                                    MiuixIcons.Symbol.Search.imageVector,
                                    contentDescription = stringResource(R.string.ai_model_picker_title),
                                )
                            }
                        },
                    )
                    AppTextField(
                        value = draft.prompt,
                        onValueChange = { draft = draft.copy(prompt = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.ai_prompt),
                        useLabelAsPlaceholder = true,
                        minLines = 2,
                        maxLines = 10,
                    )
                    Text(
                        text = stringResource(R.string.ai_prompt_hint),
                        modifier = Modifier.padding(horizontal = 4.dp),
                        fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                ArrowPreference(
                    title = stringResource(R.string.ai_custom_fields),
                    summary = stringResource(R.string.ai_custom_fields_summary),
                    insideMargin = ITEM_MARGIN,
                    onClick = { showCustomFields = true },
                )
                SwitchPreference(
                    checked = draft.promptInUser,
                    onCheckedChange = { enabled ->
                        persistImmediate { it.copy(promptInUser = enabled) }
                    },
                    title = stringResource(R.string.ai_prompt_in_user),
                    summary = stringResource(R.string.ai_prompt_in_user_summary),
                    insideMargin = ITEM_MARGIN,
                )
                PreferenceSlider(
                    value = draft.timeout.toFloat(),
                    onValueChange = {
                        draft = draft.copy(timeout = it.roundToInt().coerceIn(3, 15))
                    },
                    title = stringResource(R.string.ai_timeout),
                    icon = null,
                    valueText = stringResource(R.string.ai_timeout_value, draft.timeout),
                    valueRange = 3f..15f,
                    steps = 11,
                    resetVisible = draft.timeout != defaults.timeout,
                    onReset = {
                        persistImmediate { it.copy(timeout = defaults.timeout) }
                    },
                    onValueChangeFinished = {
                        val value = draft.timeout
                        persistImmediate { it.copy(timeout = value) }
                    },
                )
                PreferenceSlider(
                    value = draft.triggerCharCount.toFloat(),
                    onValueChange = {
                        val value = ((it / 5f).roundToInt() * 5).coerceIn(0, 100)
                        draft = draft.copy(triggerCharCount = value)
                    },
                    title = stringResource(R.string.ai_trigger_count),
                    icon = null,
                    summary = stringResource(
                        if (draft.triggerCharCount == 0) {
                            R.string.ai_trigger_always
                        } else {
                            R.string.ai_trigger_count_summary
                        },
                    ),
                    valueRange = 0f..100f,
                    steps = 19,
                    valueText = draft.triggerCharCount.toString(),
                    resetVisible = draft.triggerCharCount != defaults.triggerCharCount,
                    onReset = {
                        persistImmediate { it.copy(triggerCharCount = defaults.triggerCharCount) }
                    },
                    onValueChangeFinished = {
                        val value = draft.triggerCharCount
                        persistImmediate { it.copy(triggerCharCount = value) }
                    },
                )
                PreferenceSlider(
                    value = draft.temperature.toFloat(),
                    onValueChange = {
                        draft = draft.copy(
                            temperature = ((it * 10).roundToInt() / 10.0).coerceIn(0.0, 1.0),
                        )
                    },
                    title = stringResource(R.string.ai_temperature),
                    icon = null,
                    summary = stringResource(R.string.ai_temperature_summary),
                    valueRange = 0f..1f,
                    steps = 9,
                    valueText = "%.1f".format(draft.temperature),
                    resetVisible = draft.temperature != defaults.temperature,
                    onReset = {
                        persistImmediate { it.copy(temperature = defaults.temperature) }
                    },
                    onValueChangeFinished = {
                        val value = draft.temperature
                        persistImmediate { it.copy(temperature = value) }
                    },
                )
                PreferenceSlider(
                    value = draft.maxTokens.toFloat(),
                    onValueChange = {
                        draft = draft.copy(maxTokens = it.roundToInt().coerceIn(20, 100))
                    },
                    title = stringResource(R.string.ai_max_tokens),
                    icon = null,
                    summary = stringResource(R.string.ai_max_tokens_summary),
                    valueRange = 20f..100f,
                    steps = 79,
                    valueText = draft.maxTokens.toString(),
                    resetVisible = draft.maxTokens != defaults.maxTokens,
                    onReset = {
                        persistImmediate { it.copy(maxTokens = defaults.maxTokens) }
                    },
                    onValueChangeFinished = {
                        val value = draft.maxTokens
                        persistImmediate { it.copy(maxTokens = value) }
                    },
                )
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppActionButton(
                            onClick = ::testConnection,
                            enabled = !testing,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            if (testing) CircularProgressIndicator(size = 18.dp)
                            else Text(stringResource(R.string.ai_test_connection), textAlign = TextAlign.Center)
                        }
                        AppActionButton(
                            onClick = ::save,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(stringResource(R.string.save))
                        }
                    }
                    testResult?.let { result ->
                        AppCard(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(
                                color = if (result.success) {
                                    MiuixTheme.colorScheme.primaryContainer
                                } else {
                                    MiuixTheme.colorScheme.errorContainer
                                },
                                contentColor = if (result.success) {
                                    MiuixTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MiuixTheme.colorScheme.onErrorContainer
                                },
                            ),
                        ) {
                            Text(
                                text = result.message,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = if (result.success) {
                                    MiuixTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MiuixTheme.colorScheme.onErrorContainer
                                },
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionTitle(stringResource(R.string.notification_test))
            AppCard(insideMargin = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    AppTextField(
                        value = notificationContent,
                        onValueChange = { notificationContent = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = stringResource(R.string.ai_notification_content),
                        useLabelAsPlaceholder = true,
                        minLines = 2,
                        maxLines = 4,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppActionButton(
                            onClick = { sendNotification(false) },
                            enabled = !sendingNormal && !sendingAi,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            if (sendingNormal) CircularProgressIndicator(size = 18.dp)
                            else Text(stringResource(R.string.ai_send_notification), textAlign = TextAlign.Center)
                        }
                        AppActionButton(
                            onClick = { withServer { sendNotification(true) } },
                            enabled = !sendingNormal && !sendingAi,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            if (sendingAi) CircularProgressIndicator(size = 18.dp)
                            else Text(stringResource(R.string.ai_send_ai_notification), textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }

        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.ai_tips),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }

    AiModelPickerDialog(
        show = showModels,
        chatUrl = draft.url,
        apiKey = draft.apiKey,
        currentModel = draft.model,
        onDismiss = { showModels = false },
        onSelected = {
            draft = draft.copy(model = it)
            showModels = false
        },
    )
    AiCustomFieldsDialog(
        show = showCustomFields,
        initialJson = draft.customFields,
        onDismiss = { showCustomFields = false },
        onSave = { json ->
            persistImmediate { it.copy(customFields = json) }
            showCustomFields = false
        },
    )
}

private data class AiTestResult(val success: Boolean, val message: String)

private val ITEM_MARGIN = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
