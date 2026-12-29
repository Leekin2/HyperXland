package io.github.leekin2.xhyperisland.compose.page.settings.extensions.homeassistant

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import io.github.leekin2.xhyperisland.compose.component.rememberLocalNetworkAccess
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppTextField
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.PreferenceDropdown
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsAction
import io.github.leekin2.xhyperisland.compose.component.SettingsItemMargin
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.KEY_HOME_ASSISTANT
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.KEY_HOME_ASSISTANT_SCREEN_OFF_POWER_SAVE
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.KEY_HOME_ASSISTANT_SUBSCRIPTIONS
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.KEY_HOME_ASSISTANT_TOKEN
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.KEY_HOME_ASSISTANT_URL
import io.github.leekin2.xhyperisland.compose.service.XposedScopeService
import io.github.leekin2.xhyperisland.core.net.LocalNetwork
import io.github.leekin2.xhyperisland.homeassistant.HaError
import io.github.leekin2.xhyperisland.homeassistant.HaSubscription
import io.github.leekin2.xhyperisland.homeassistant.HomeAssistantContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Home Assistant 拓展设置页。
 *
 * 总开关关闭时下面所有设置一律禁用（含右下角的新增按钮），符合「开启后才进行 Hook 与配置」的约定。
 * 通知链路本身在 SystemUI 进程里跑（见 `HomeAssistantIslandHook`），本页只负责写配置、
 * 热通知 Hook、并额外维持一条只读连接用于实体状态预览。
 */
@Composable
internal fun HomeAssistantPage(
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scopeFailed = stringResource(R.string.ext_scope_failed)

    fun show(message: String) {
        scope.launch { snackbar.showText(message) }
    }

    val enabled = rememberBooleanPreference(prefs, KEY_HOME_ASSISTANT, false)
    // 息屏省电：默认关闭。开启后 Hook 会在息屏时停收 WS 事件，并在息屏满 1 分钟后断开连接。
    val screenOffPowerSave = rememberBooleanPreference(
        prefs,
        KEY_HOME_ASSISTANT_SCREEN_OFF_POWER_SAVE,
        false,
    )
    // 地址 / 令牌用草稿态：输入过程中不落盘、也不重连，避免每敲一个字就断一次连接。
    var savedUrl by remember { mutableStateOf(prefs.getString(KEY_HOME_ASSISTANT_URL, "")) }
    var savedToken by remember { mutableStateOf(prefs.getString(KEY_HOME_ASSISTANT_TOKEN, "")) }
    var draftUrl by rememberSaveable { mutableStateOf(savedUrl) }
    var draftToken by remember { mutableStateOf(savedToken) }
    var tokenObscured by remember { mutableStateOf(true) }

    var subscriptionsRaw by remember {
        mutableStateOf(prefs.getString(KEY_HOME_ASSISTANT_SUBSCRIPTIONS, ""))
    }
    val subscriptions = remember(subscriptionsRaw) { HaSubscription.parseList(subscriptionsRaw) }

    val network = rememberLocalNetworkAccess()
    // The islands come from System UI, which may reach the home network; this page needs the user's permission for it.
    val blocked by produceState(false, enabled.value, savedUrl, network.granted) {
        value = enabled.value && !network.granted &&
            withContext(Dispatchers.IO) { LocalNetwork.isNearbyServer(savedUrl) }
    }
    val connection = rememberHomeAssistantConnection(enabled.value && !blocked, savedUrl, savedToken)

    var sheetShown by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<HaSubscription?>(null) }
    var pendingDelete by remember { mutableStateOf<HaSubscription?>(null) }

    /** 热更新 Hook：值随 extra 一起带过去，避免与 RemotePreferences 同步产生竞态。 */
    fun notifyRuntime(
        enabledValue: Boolean = enabled.value,
        urlValue: String = savedUrl,
        tokenValue: String = savedToken,
        subscriptionList: List<HaSubscription> = subscriptions,
        screenOffPowerSaveValue: Boolean = screenOffPowerSave.value,
    ) {
        context.sendBroadcast(
            Intent(HomeAssistantContract.ACTION_CONFIG_CHANGED).apply {
                setPackage("com.android.systemui")
                putExtra(HomeAssistantContract.EXTRA_ENABLED, enabledValue)
                putExtra(HomeAssistantContract.EXTRA_URL, urlValue)
                putExtra(HomeAssistantContract.EXTRA_TOKEN, tokenValue)
                putExtra(
                    HomeAssistantContract.EXTRA_SUBSCRIPTIONS,
                    HaSubscription.encode(subscriptionList),
                )
                putExtra(
                    HomeAssistantContract.EXTRA_SCREEN_OFF_POWER_SAVE,
                    screenOffPowerSaveValue,
                )
            },
        )
    }

    fun persistServer(url: String, token: String) {
        val nextUrl = url.trim()
        val nextToken = token.trim()
        draftUrl = nextUrl
        draftToken = nextToken
        savedUrl = nextUrl
        savedToken = nextToken
        prefs.putString(KEY_HOME_ASSISTANT_URL, nextUrl)
        prefs.putString(KEY_HOME_ASSISTANT_TOKEN, nextToken)
    }

    fun persistSubscriptions(list: List<HaSubscription>) {
        val raw = HaSubscription.encode(list)
        subscriptionsRaw = raw
        prefs.putString(KEY_HOME_ASSISTANT_SUBSCRIPTIONS, raw)
        notifyRuntime(subscriptionList = list)
    }

    val statusText = if (blocked) stringResource(R.string.local_network_needed) else when (connection.status) {
        HaUiStatus.Disabled -> stringResource(R.string.ha_status_disabled)
        HaUiStatus.Unconfigured -> stringResource(R.string.ha_status_unconfigured)
        HaUiStatus.Connecting -> stringResource(R.string.ha_status_connecting)
        HaUiStatus.Connected -> stringResource(R.string.ha_status_connected, connection.entities.size)
        HaUiStatus.AuthFailed -> stringResource(R.string.ha_status_auth_failed)
        HaUiStatus.Failed -> stringResource(R.string.ha_status_failed)
    }
    val errorDetail = connection.error?.let { haErrorMessage(it) }
    val statusDisplay = buildString {
        append(statusText)
        errorDetail?.takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
        // 只有「已连接但一个实体都没拿到」时把服务端回执摊出来，平时保持干净。
        if (connection.status == HaUiStatus.Connected && connection.entities.isEmpty()) {
            connection.diagnostics?.takeIf { it.isNotBlank() }?.let { append('\n').append(it) }
        }
    }

    DetailPage(
        title = stringResource(R.string.ext_home_assistant),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbar) },
        floatingActionButton = {
            if (enabled.value) {
                // 位置交给 Scaffold（FabPosition.End），它已经处理了 FabSpacing 与导航条 inset。
                FloatingActionButton(
                    onClick = {
                        editing = null
                        sheetShown = true
                    },
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Add.imageVector,
                        contentDescription = stringResource(R.string.ha_add),
                        tint = MiuixTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        },
        // 总开关打开时右下角才有「+」悬浮按钮；把列表底部留白抬到按钮之上，
        // 否则最后一条订阅会被按钮压住（FAB 本体 60dp + 12dp 间距）。
        bottomContentPadding = if (enabled.value) 96.dp else 28.dp,
    ) {
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.ext_home_assistant_enable),
                    summary = stringResource(R.string.ext_home_assistant_enable_summary),
                    icon = null,
                    checked = enabled.value,
                ) { value ->
                    val granted = !value || XposedScopeService.requestScope(
                        context,
                        listOf("com.android.systemui"),
                    ).onFailure { show(it.message ?: scopeFailed) }.isSuccess
                    if (granted) {
                        enabled.value = value
                        prefs.putBoolean(KEY_HOME_ASSISTANT, value)
                        // 打开总开关时顺手把草稿存下来，否则 Hook 拿到的还是空地址。
                        if (value) persistServer(draftUrl, draftToken)
                        notifyRuntime(
                            enabledValue = value,
                            urlValue = draftUrl.trim(),
                            tokenValue = draftToken.trim(),
                        )
                        if (value) {
                            if (draftUrl.isBlank()) show(context.getString(R.string.ha_url_empty)) else network.whenAsked(draftUrl)
                        }
                    }
                }
                AnimatedVisibility(enabled.value) {
                    Column {
                        PreferenceSwitch(
                            title = stringResource(R.string.ha_screen_off_power_save),
                            summary = stringResource(R.string.ha_screen_off_power_save_summary),
                            icon = null,
                            checked = screenOffPowerSave.value,
                        ) { value ->
                            screenOffPowerSave.value = value
                            prefs.putBoolean(KEY_HOME_ASSISTANT_SCREEN_OFF_POWER_SAVE, value)
                            notifyRuntime(screenOffPowerSaveValue = value)
                        }
                        AppTextField(
                            value = draftUrl,
                            onValueChange = { draftUrl = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 6.dp),
                            label = stringResource(R.string.ha_server),
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                        )
                        Text(
                            text = stringResource(R.string.ha_server_hint),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 18.dp),
                            fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        AppTextField(
                            value = draftToken,
                            onValueChange = { draftToken = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 6.dp),
                            label = stringResource(R.string.ha_token),
                            useLabelAsPlaceholder = true,
                            singleLine = true,
                            visualTransformation = if (tokenObscured) {
                                PasswordVisualTransformation()
                            } else {
                                VisualTransformation.None
                            },
                            trailingIcon = {
                                IconButton(onClick = { tokenObscured = !tokenObscured }) {
                                    Icon(
                                        if (tokenObscured) MiuixIcons.Symbol.Show.imageVector else MiuixIcons.Symbol.Hide.imageVector,
                                        contentDescription = stringResource(
                                            if (tokenObscured) R.string.show_secret else R.string.hide_secret,
                                        ),
                                    )
                                }
                            },
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AppActionButton(
                                onClick = {
                                    persistServer(draftUrl, draftToken)
                                    notifyRuntime(
                                        urlValue = draftUrl.trim(),
                                        tokenValue = draftToken.trim(),
                                    )
                                    show(context.getString(R.string.saved))
                                    network.whenAsked(draftUrl)
                                },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                colors = ButtonDefaults.buttonColorsPrimary(),
                            ) {
                                Text(stringResource(R.string.save))
                            }
                            AppActionButton(
                                onClick = {
                                    persistServer(draftUrl, draftToken)
                                    network.whenAsked(draftUrl) { allowed ->
                                        if (allowed) connection.reconnect(draftUrl.trim(), draftToken.trim())
                                    }
                                },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            ) {
                                Text(stringResource(R.string.ha_reconnect), textAlign = TextAlign.Center)
                            }
                        }
                        BasicComponent(
                            title = stringResource(R.string.ha_connection),
                            summary = statusDisplay,
                            insideMargin = SettingsItemMargin,
                            onClick = if (blocked) ({ network.whenAsked(savedUrl) }) else null,
                        )
                    }
                }
            }
        }

        item {
            SectionTitle(stringResource(R.string.ha_subscriptions))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                if (subscriptions.isEmpty()) {
                    Text(
                        text = stringResource(
                            if (enabled.value) R.string.ha_subscriptions_empty else R.string.ha_subscriptions_enable_first,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    subscriptions.forEach { subscription ->
                        SubscriptionRow(
                            subscription = subscription,
                            
                            enabled = enabled.value,
                            onToggle = { checked ->
                                persistSubscriptions(
                                    subscriptions.map {
                                        if (it.id == subscription.id) {
                                            it.copy(enabled = checked)
                                        } else {
                                            it
                                        }
                                    },
                                )
                            },
                            onClick = {
                                editing = subscription
                                sheetShown = true
                            },
                        )
                    }
                }
            }
        }
    }

    // sheet 与确认框必须是同一父组合下的兄弟节点，才是两个独立窗口叠在一起。
    HomeAssistantSubscriptionSheet(
        show = sheetShown,
        initial = editing,
        entities = connection.entities,
        status = if (blocked) HaUiStatus.Failed else connection.status,
        onDismiss = { sheetShown = false },
        onDelete = { subscription -> pendingDelete = subscription },
        onSave = { subscription ->
            val exists = subscriptions.any { it.id == subscription.id }
            val next = if (exists) {
                subscriptions.map { if (it.id == subscription.id) subscription else it }
            } else {
                subscriptions + subscription
            }
            persistSubscriptions(next)
            sheetShown = false
            show(context.getString(R.string.saved))
        },
        onRetry = { if (blocked) network.whenAsked(savedUrl) else connection.reconnect() },
    )

    AppDialog(
        show = pendingDelete != null,
        title = stringResource(R.string.delete),
        summary = stringResource(R.string.ha_delete_confirm),
        onDismissRequest = { pendingDelete = null },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppActionButton(
                onClick = {
                    val target = pendingDelete
                    if (target != null) {
                        persistSubscriptions(subscriptions.filterNot { it.id == target.id })
                    }
                    pendingDelete = null
                    sheetShown = false
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = haButtonColors(),
            ) {
                Text(stringResource(R.string.confirm))
            }
            AppActionButton(
                onClick = { pendingDelete = null },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
private fun haErrorMessage(error: HaError): String = stringResource(
    when (error.kind) {
        HaError.Kind.ADDRESS -> R.string.ha_error_address
        HaError.Kind.NOT_FOUND -> R.string.ha_error_not_found
        HaError.Kind.BLOCKED -> R.string.ha_error_blocked
        HaError.Kind.GATEWAY -> R.string.ha_error_gateway
        HaError.Kind.HANDSHAKE -> R.string.ha_error_handshake
        HaError.Kind.AUTH -> R.string.ha_error_auth
        HaError.Kind.TLS -> R.string.ha_error_tls
        HaError.Kind.DNS -> R.string.ha_error_dns
        HaError.Kind.TIMEOUT -> R.string.ha_error_timeout
        HaError.Kind.HEARTBEAT -> R.string.ha_error_heartbeat
        HaError.Kind.REFUSED -> R.string.ha_error_refused
        HaError.Kind.CLOSED -> R.string.ha_error_closed
        HaError.Kind.PROTOCOL -> R.string.ha_error_protocol
        HaError.Kind.COMMAND -> R.string.ha_error_command
        HaError.Kind.UNKNOWN -> R.string.ha_error_unknown
    },
)

@Composable
private fun SubscriptionRow(
    subscription: HaSubscription,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val title = subscription.name.ifBlank { stringResource(R.string.ha_subscription_unnamed) }

    BasicComponent(
        title = title,
        summary = null,
        endActions = {
            Switch(
                checked = subscription.enabled,
                onCheckedChange = onToggle,
                enabled = enabled,
            )
        },
        insideMargin = SettingsItemMargin,
        enabled = enabled,
        onClick = onClick,
    )
}
