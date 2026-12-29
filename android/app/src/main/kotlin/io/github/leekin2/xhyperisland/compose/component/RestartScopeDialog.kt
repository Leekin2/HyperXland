package io.github.leekin2.xhyperisland.compose.component

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.service.RestartScopeService
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import io.github.leekin2.xhyperisland.data.ScopePackages
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class RestartScopeTarget(
    val packageName: String,
    @StringRes val label: Int,
    val command: String,
)

internal val RestartScopeTargets = listOf(
    RestartScopeTarget(
        packageName = "com.android.systemui",
        label = R.string.system_ui,
        command = "killall com.android.systemui",
    ),
    RestartScopeTarget(
        packageName = "com.milink.service",
        label = R.string.milink_service,
        command = "am force-stop com.milink.service",
    ),
    RestartScopeTarget(
        packageName = "com.android.settings",
        label = R.string.system_settings,
        command = "am force-stop com.android.settings",
    ),
    RestartScopeTarget(
        packageName = "com.xiaomi.xmsf",
        label = R.string.xmsf,
        command = "am force-stop com.xiaomi.xmsf",
    ),
    RestartScopeTarget(
        packageName = "com.android.providers.downloads",
        label = R.string.download_manager,
        command = "am force-stop com.android.providers.downloads",
    ),
    RestartScopeTarget(
        packageName = "com.miui.screenrecorder",
        label = R.string.screen_recorder,
        command = "am force-stop com.miui.screenrecorder",
    ),
    RestartScopeTarget(
        packageName = "com.miui.screenshot",
        label = R.string.ext_screenshot,
        command = "am force-stop com.miui.screenshot",
    ),
    RestartScopeTarget(
        packageName = "com.miui.securitycenter",
        label = R.string.security_center,
        command = "am force-stop com.miui.securitycenter",
    ),
    RestartScopeTarget(
        packageName = "com.lbe.security.miui",
        label = R.string.ext_permission_manager,
        command = "am force-stop com.lbe.security.miui",
    ),
)

/**
 * 重启作用域弹窗。
 *
 * @param allowedPackages null 表示显示全部作用域（主页面）；非 null 时仅显示列表内作用域。
 *   Targets missing on this phone are never listed ([ScopePackages]).
 * @param preselectedPackages 进入页面时默认勾选的作用域，会与 [allowedPackages] 求交集。
 */
@Composable
internal fun RestartScopeDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    allowedPackages: Set<String>? = null,
    preselectedPackages: Set<String> = emptySet(),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val targets = remember(allowedPackages, show) {
        val installed = ScopePackages.installed(context, RestartScopeTargets.map { it.packageName })
        val globalRom = ScopePackages.isGlobalRom()
        RestartScopeTargets.filter {
            (allowedPackages == null || it.packageName in allowedPackages) &&
                ScopePackages.usable(it.packageName, installed, globalRom)
        }
    }
    var selectedPackages by remember(show, targets) {
        mutableStateOf(preselectedPackages.intersect(targets.map { it.packageName }.toSet()))
    }
    var restarting by remember(show) { mutableStateOf(false) }
    // Restarting System UI does not help then; only a phone restart does.
    var lsposedSafeMode by remember(show) { mutableStateOf(false) }
    var secondsToWait by remember(show) { mutableIntStateOf(0) }
    var restartJob by remember { mutableStateOf<Job?>(null) }
    val canCancel = !restarting || secondsToWait > 0
    val cancel = {
        restartJob?.cancel()
        onDismiss()
    }
    var error by remember(show) { mutableStateOf<String?>(null) }
    val rootRequired = stringResource(R.string.restart_root_required)
    val errorTextColor = if (isDarkTheme()) RestartErrorColorDark else RestartErrorColorLight

    AppDialog(
        show = show,
        title = stringResource(if (lsposedSafeMode) R.string.lsposed_safe_mode else R.string.restart_scope),
        summary = stringResource(
            if (lsposedSafeMode) R.string.lsposed_safe_mode_summary else R.string.restart_scope_summary,
        ),
        onDismissRequest = { if (canCancel) cancel() },
    ) {
        if (!lsposedSafeMode) {
            RestartScopeList(
                targets = targets,
                selectedPackages = selectedPackages,
                enabled = !restarting,
                onSelect = { selectedPackages = it },
            )
        }
        Spacer(Modifier.height(12.dp))
        if (!lsposedSafeMode && SYSTEM_UI in selectedPackages) {
            Text(
                stringResource(R.string.restart_system_ui_locks),
                color = errorTextColor,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
            )
        }
        if (secondsToWait > 0) {
            Text(
                stringResource(R.string.restart_system_ui_wait, secondsToWait),
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
            )
        }
        error?.let {
            Text(
                it,
                color = errorTextColor,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppActionTextButton(
                text = stringResource(R.string.cancel),
                enabled = canCancel,
                onClick = cancel,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            AppActionTextButton(
                text = stringResource(if (lsposedSafeMode) R.string.restart_phone else R.string.confirm),
                enabled = !restarting && (lsposedSafeMode || selectedPackages.isNotEmpty()),
                onClick = {
                    val commands = if (lsposedSafeMode) {
                        listOf(RESTART_PHONE)
                    } else {
                        targets.filter { it.packageName in selectedPackages }.map { it.command }
                    }
                    restarting = true
                    error = null
                    restartJob = scope.launch {
                        if (!lsposedSafeMode && SYSTEM_UI in selectedPackages) {
                            if (RestartScopeService.lsposedSafeMode() == true) {
                                lsposedSafeMode = true
                                restarting = false
                                return@launch
                            }
                            secondsToWait = RestartScopeService.secondsUntilSystemUiMayRestart()
                            while (secondsToWait > 0) {
                                delay(1_000L)
                                secondsToWait--
                            }
                        }
                        RestartScopeService.restart(commands)
                            .onSuccess { onDismiss() }
                            .onFailure { error = rootRequired }
                        restarting = false
                    }
                },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
        }
    }
}

@Composable
private fun RestartScopeList(
    targets: List<RestartScopeTarget>,
    selectedPackages: Set<String>,
    enabled: Boolean,
    onSelect: (Set<String>) -> Unit,
) {
    val listState = rememberLazyListState()
    val hasMore by remember(listState) { derivedStateOf { listState.canScrollForward } }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp)
            .fadeBottom(hasMore),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(targets, key = { it.packageName }) { target ->
            val checked = target.packageName in selectedPackages
            RestartScopeRow(
                label = stringResource(target.label),
                checked = checked,
                enabled = enabled,
                onClick = {
                    onSelect(if (checked) selectedPackages - target.packageName else selectedPackages + target.packageName)
                },
            )
        }
    }
    if (hasMore) {
        Text(
            stringResource(R.string.scroll_for_more),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            style = MiuixTheme.textStyles.footnote1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun RestartScopeRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = MiuixTheme.colorScheme.onSurface,
            style = MiuixTheme.textStyles.headline1,
        )
        Spacer(Modifier.width(12.dp))
        Checkbox(
            state = ToggleableState(checked),
            onClick = onClick,
            enabled = enabled,
        )
    }
}

/** Fades the last rows out while there are more below them. */
private fun Modifier.fadeBottom(visible: Boolean): Modifier =
    if (!visible) {
        this
    } else {
        graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            val fade = 40.dp.toPx().coerceAtMost(size.height)
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startY = size.height - fade,
                    endY = size.height,
                ),
                blendMode = BlendMode.DstIn,
            )
        }
    }

private const val SYSTEM_UI = "com.android.systemui"
private const val RESTART_PHONE = "svc power reboot"
private val RestartErrorColorLight = Color(0xFFC62828)
private val RestartErrorColorDark = Color(0xFFFF6B63)
