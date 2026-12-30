package io.github.leekin2.xhyperisland.compose.page.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsItemMargin
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.leftToRight
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.service.StatusReportService
import io.github.leekin2.xhyperisland.data.StatusReport
import io.github.leekin2.xhyperisland.data.StatusReport.Finding
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Says in plain words why islands may not appear, and prepares a report the user can hand on. */
@Composable
internal fun StatusReportPage(prefs: FlutterPrefsRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<StatusReport?>(null) }
    LaunchedEffect(round) {
        report = null
        report = StatusReportService.create(context, prefs)
    }
    DetailPage(
        title = stringResource(R.string.status_report),
        onBack = onBack,
        actionIcon = MiuixIcons.Symbol.Refresh.imageVector,
        actionDescription = stringResource(R.string.status_report_refresh),
        onAction = { round++ },
    ) {
        val ready = report
        if (ready == null) {
            item {
                AppCard(modifier = Modifier.fillMaxWidth()) {
                    BasicComponent(title = stringResource(R.string.status_report_loading))
                }
            }
            return@DetailPage
        }
        val text = ready.toText()
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                ready.findings().forEach { FindingRow(it, ready) }
            }
        }
        item {
            SectionTitle(stringResource(R.string.status_report_device_info))
            DeviceSummaryCard(ready)
        }
        item {
            Text(
                text = stringResource(R.string.status_report_privacy),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.preset_copy),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onClick = { context.copyReport(text) },
                )
                AppActionTextButton(
                    text = stringResource(R.string.status_report_share),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    onClick = { context.shareReport(text) },
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.status_report_details))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SelectionContainer {
                    Text(
                        text = text,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = MiuixTheme.textStyles.body2.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            textDirection = TextDirection.Ltr,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceSummaryCard(report: StatusReport) {
    val unknown = stringResource(R.string.unknown)
    val device = remember(report.device) { report.device.toMap() }
    val systemVersion = device["HyperOS"]?.takeIf { it.isNotBlank() && !it.startsWith("-") }
        ?: device["Android"]?.ifBlank { unknown }
        ?: unknown
    val appVersion = leftToRight("${report.appVersion} (${report.versionCode})")
    val framework = if (report.framework.isNotBlank()) {
        leftToRight("${report.framework} API ${report.apiVersion}")
    } else {
        unknown
    }
    val model = device["Model"]?.ifBlank { unknown } ?: unknown
    AppCard(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(R.string.system_version),
            summary = leftToRight(systemVersion),
            insideMargin = SettingsItemMargin,
        )
        BasicComponent(
            title = stringResource(R.string.app_version),
            summary = appVersion,
            insideMargin = SettingsItemMargin,
        )
        BasicComponent(
            title = stringResource(R.string.xposed_framework),
            summary = framework,
            insideMargin = SettingsItemMargin,
        )
        BasicComponent(
            title = stringResource(R.string.device_model),
            summary = leftToRight(model),
            insideMargin = SettingsItemMargin,
        )
    }
}

@Composable
private fun FindingRow(finding: Finding, report: StatusReport) {
    val (title, summary) = when (finding) {
        Finding.LSPOSED_MISSING ->
            stringResource(R.string.lsposed_service_unavailable) to
                stringResource(R.string.lsposed_service_unavailable_summary)
        Finding.SCOPE_MISSING ->
            stringResource(R.string.systemui_scope_missing) to stringResource(R.string.enable_systemui_scope)
        Finding.LSPOSED_SAFE_MODE ->
            stringResource(R.string.lsposed_safe_mode) to stringResource(R.string.lsposed_safe_mode_summary)
        Finding.ORIGINAL_ACTIVE ->
            stringResource(R.string.status_original_active) to stringResource(R.string.status_original_active_summary)
        Finding.ORIGINAL_UNKNOWN ->
            stringResource(R.string.status_original_unknown) to stringResource(R.string.status_original_unknown_summary)
        Finding.ORIGINAL_DISABLED ->
            stringResource(R.string.status_original_disabled) to stringResource(R.string.status_original_disabled_summary)
        Finding.CRASH_GUARD ->
            stringResource(R.string.crash_guard_title) to stringResource(R.string.crash_guard_summary)
        Finding.SYSTEM_UI_SILENT ->
            stringResource(R.string.status_system_ui_silent) to stringResource(R.string.status_system_ui_silent_summary)
        Finding.SYSTEM_UI_OLD ->
            stringResource(R.string.status_system_ui_old) to stringResource(R.string.status_system_ui_old_summary)
        Finding.ISLAND_UNSUPPORTED ->
            stringResource(R.string.system_not_supported) to stringResource(R.string.system_not_supported_summary)
        Finding.ISLAND_SWITCHED_OFF ->
            stringResource(R.string.status_island_switched_off) to
                stringResource(R.string.status_island_switched_off_summary)
        Finding.ISLAND_PLUGIN_OFF ->
            stringResource(R.string.status_island_plugin_off) to
                stringResource(R.string.status_island_plugin_off_summary)
        Finding.ISLAND_CLOSED ->
            stringResource(R.string.status_island_closed) to stringResource(R.string.status_island_closed_summary)
        Finding.NO_APPS -> stringResource(R.string.status_no_apps) to stringResource(R.string.home_choose_apps)
        Finding.HOOK_ERRORS ->
            stringResource(R.string.status_hook_errors) to stringResource(R.string.status_hook_errors_summary)
        Finding.SYSTEM_UI_READY -> stringResource(R.string.status_system_ui_ready) to null
        Finding.ISLAND_OPEN -> stringResource(R.string.status_island_open) to null
        Finding.APPS_CHOSEN -> stringResource(R.string.status_apps_chosen, report.chosenApps) to null
    }
    BasicComponent(
        title = title,
        summary = summary,
        startAction = {
            Icon(
                imageVector = (if (finding.problem) MiuixIcons.Symbol.Error1 else MiuixIcons.Symbol.Ok).imageVector,
                contentDescription = null,
                modifier = Modifier.padding(end = 12.dp),
                tint = if (finding.problem) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
            )
        },
    )
}

private fun Context.copyReport(text: String) {
    getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText(getString(R.string.status_report), text))
    Toast.makeText(this, R.string.status_report_copied, Toast.LENGTH_SHORT).show()
}

private fun Context.shareReport(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { startActivity(Intent.createChooser(send, getString(R.string.status_report))) }
}
