package io.github.leekin2.xhyperisland.compose.page.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsItemMargin
import io.github.leekin2.xhyperisland.compose.data.PresetStore
import io.github.leekin2.xhyperisland.compose.service.ConfigBackupService
import io.github.leekin2.xhyperisland.compose.service.InvalidConfigException
import io.github.leekin2.xhyperisland.compose.service.OriginalSettingsException
import io.github.leekin2.xhyperisland.compose.service.OriginalSettingsReader
import io.github.leekin2.xhyperisland.data.ScopePackages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun BackupRestorePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarState = remember { SnackbarHostState() }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var busyAction by remember { mutableStateOf<BackupAction?>(null) }
    var confirmCleanup by remember { mutableStateOf<CleanupAction?>(null) }
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }

    val invalidFormat = stringResource(R.string.backup_error_invalid_format)
    val noFileSelected = stringResource(R.string.backup_error_no_file_selected)
    val emptyClipboard = stringResource(R.string.backup_error_empty_clipboard)
    val exportFailed = stringResource(R.string.backup_export_failed)
    val importFailed = stringResource(R.string.backup_import_failed)
    val exported = stringResource(R.string.backup_exported)
    val copied = stringResource(R.string.backup_copied)
    val imported = stringResource(R.string.backup_imported)
    val cleaned = stringResource(R.string.backup_cleaned)
    val cleanFailed = stringResource(R.string.backup_clean_failed)
    val originalUnreadable = stringResource(R.string.import_original_no_access)
    val originalEmpty = stringResource(R.string.import_original_empty)
    val originalInstalled = remember { ScopePackages.isInstalled(context, ScopePackages.ORIGINAL_HYPERISLAND) }

    fun errorText(error: Throwable): String = when (error) {
        is InvalidConfigException -> invalidFormat
        is OriginalSettingsException -> if (error.empty) originalEmpty else originalUnreadable
        else -> error.message ?: error.toString()
    }

    fun showMessage(message: String) {
        scope.launch { snackbarState.showText(message) }
    }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = pendingExport
        pendingExport = null
        if (uri == null || json == null) {
            busyAction = null
            if (uri == null) showMessage(noFileSelected)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")
                        ?.bufferedWriter(Charsets.UTF_8)
                        ?.use { it.write(json) }
                        ?: error("Cannot open output stream")
                }
            }
            busyAction = null
            showMessage(result.fold({ exported }, { "$exportFailed: ${errorText(it)}" }))
        }
    }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            busyAction = null
            showMessage(noFileSelected)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val json = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: error("Cannot open input stream")
                    PendingImport(json, ConfigBackupService.previewImport(context, json))
                }
            }
            busyAction = null
            result.fold({ pendingImport = it }, { showMessage("$importFailed: ${errorText(it)}") })
        }
    }

    fun confirmImport(pending: PendingImport) {
        pendingImport = null
        if (busyAction != null) return
        busyAction = if (pending.original) BackupAction.ImportOriginal else BackupAction.ImportFile
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val presets = pending.presets?.let { PresetStore.addMissing(context, it) } ?: 0
                    ConfigBackupService.importJson(context, pending.json) + presets
                }
            }
            busyAction = null
            showMessage(result.fold({ imported.format(it) }, { "$importFailed: ${errorText(it)}" }))
        }
    }

    fun exportFile() {
        if (busyAction != null) return
        busyAction = BackupAction.ExportFile
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { ConfigBackupService.exportJson(context) } }
                .onSuccess {
                    pendingExport = it
                    createDocument.launch("xhyperisland_config.json")
                }
                .onFailure {
                    busyAction = null
                    showMessage("$exportFailed: ${errorText(it)}")
                }
        }
    }

    fun exportClipboard() {
        if (busyAction != null) return
        busyAction = BackupAction.ExportClipboard
        scope.launch {
            val result = runCatching {
                val json = withContext(Dispatchers.IO) { ConfigBackupService.exportJson(context) }
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), json))
            }
            busyAction = null
            showMessage(result.fold({ copied }, { "$exportFailed: ${errorText(it)}" }))
        }
    }

    fun importClipboard() {
        if (busyAction != null) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val raw = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (raw.isEmpty()) {
            showMessage(emptyClipboard)
            return
        }
        busyAction = BackupAction.ImportClipboard
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { PendingImport(raw, ConfigBackupService.previewImport(context, raw)) }
            }
            busyAction = null
            result.fold({ pendingImport = it }, { showMessage("$importFailed: ${errorText(it)}") })
        }
    }

    fun importOriginal() {
        if (busyAction != null) return
        busyAction = BackupAction.ImportOriginal
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val settings = OriginalSettingsReader.read(context)
                    PendingImport(
                        json = settings.backup,
                        preview = ConfigBackupService.previewImport(context, settings.backup),
                        original = true,
                        presets = settings.presets,
                        newPresets = settings.presets?.let { PresetStore.countMissing(context, it) } ?: 0,
                    )
                }
            }
            busyAction = null
            result.fold({ pendingImport = it }, { showMessage(errorText(it)) })
        }
    }

    fun clean(action: CleanupAction) {
        confirmCleanup = null
        if (busyAction != null) return
        busyAction = action.busyAction
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    when (action) {
                        CleanupAction.Uninstalled -> ConfigBackupService.cleanUninstalled(context)
                        CleanupAction.Disabled -> ConfigBackupService.cleanDisabled(context)
                    }
                }
            }
            busyAction = null
            showMessage(result.fold({ cleaned.format(it) }, { "$cleanFailed: ${errorText(it)}" }))
        }
    }

    DetailPage(
        title = stringResource(R.string.backup_restore),
        onBack = onBack,
        snackbarHost = { AppSnackbarHost(snackbarState) },
    ) {
        if (originalInstalled) {
            item {
                AppCard(modifier = Modifier.fillMaxWidth()) {
                    BackupRow(
                        title = stringResource(R.string.import_original),
                        summary = stringResource(R.string.import_original_summary),
                        loading = busyAction == BackupAction.ImportOriginal,
                        enabled = busyAction == null,
                        onClick = ::importOriginal,
                    )
                }
            }
        }
        item {
            SectionTitle(stringResource(R.string.config))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                BackupRow(
                    title = stringResource(R.string.backup_export_file),
                    summary = stringResource(R.string.backup_export_file_summary),
                    loading = busyAction == BackupAction.ExportFile,
                    enabled = busyAction == null,
                    onClick = ::exportFile,
                )
                BackupRow(
                    title = stringResource(R.string.export_to_clipboard),
                    summary = stringResource(R.string.backup_export_clipboard_summary),
                    loading = busyAction == BackupAction.ExportClipboard,
                    enabled = busyAction == null,
                    onClick = ::exportClipboard,
                )
                BackupRow(
                    title = stringResource(R.string.backup_import_file),
                    summary = stringResource(R.string.backup_import_file_summary),
                    loading = busyAction == BackupAction.ImportFile,
                    enabled = busyAction == null,
                    onClick = {
                        busyAction = BackupAction.ImportFile
                        openDocument.launch(arrayOf("application/json", "text/json", "text/plain"))
                    },
                )
                BackupRow(
                    title = stringResource(R.string.import_from_clipboard),
                    summary = stringResource(R.string.backup_import_clipboard_summary),
                    loading = busyAction == BackupAction.ImportClipboard,
                    enabled = busyAction == null,
                    onClick = ::importClipboard,
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.backup_cleanup_section))
            AppCard(modifier = Modifier.fillMaxWidth()) {
                BackupRow(
                    title = stringResource(R.string.backup_clean_uninstalled),
                    summary = stringResource(R.string.backup_clean_uninstalled_summary),
                    loading = busyAction == BackupAction.CleanUninstalled,
                    enabled = busyAction == null,
                    onClick = { confirmCleanup = CleanupAction.Uninstalled },
                )
                BackupRow(
                    title = stringResource(R.string.backup_clean_disabled),
                    summary = stringResource(R.string.backup_clean_disabled_summary),
                    loading = busyAction == BackupAction.CleanDisabled,
                    enabled = busyAction == null,
                    onClick = { confirmCleanup = CleanupAction.Disabled },
                )
            }
        }
    }

    val importing = pendingImport
    // Keeps the text steady while the dialog animates out.
    var shownImport by remember { mutableStateOf<PendingImport?>(null) }
    if (importing != null) shownImport = importing
    val fromOriginal = shownImport?.original == true
    AppDialog(
        show = importing != null,
        title = stringResource(
            if (fromOriginal) R.string.import_original_confirm_title else R.string.backup_import_confirm_title,
        ),
        onDismissRequest = { pendingImport = null },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val changed = shownImport?.preview?.changed ?: 0
            val presets = shownImport?.newPresets ?: 0
            val skipped = shownImport?.preview?.skipped ?: 0
            val lines = buildList {
                if (changed > 0) add(pluralStringResource(R.plurals.backup_import_confirm_message, changed, changed))
                if (presets > 0) add(pluralStringResource(R.plurals.import_original_presets, presets, presets))
                if (isEmpty()) add(stringResource(R.string.backup_import_confirm_none))
                if (skipped > 0) add(pluralStringResource(R.plurals.backup_import_skipped, skipped, skipped))
            }
            Text(
                text = lines.joinToString("\n\n"),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = { pendingImport = null },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                AppActionButton(
                    onClick = { importing?.let(::confirmImport) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(
                        stringResource(
                            if (fromOriginal) R.string.import_original_button else R.string.backup_import_confirm_button,
                        ),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    val cleanup = confirmCleanup
    AppDialog(
        show = cleanup != null,
        title = cleanup?.let { stringResource(it.title) }.orEmpty(),
        onDismissRequest = { confirmCleanup = null },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = cleanup?.let { stringResource(it.message) }.orEmpty(),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = { confirmCleanup = null },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                AppActionButton(
                    onClick = { cleanup?.let(::clean) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.confirm))
                }
            }
        }
    }
}

@Composable
private fun BackupRow(
    title: String,
    summary: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    BasicComponent(
        title = title,
        summary = summary,
        enabled = enabled,
        insideMargin = SettingsItemMargin,
        endActions = {
            if (loading) CircularProgressIndicator(size = 20.dp)
        },
        onClick = onClick,
    )
}

/** Settings waiting for the user's confirmation; nothing is written yet. */
private class PendingImport(
    val json: String,
    val preview: ConfigBackupService.ImportPreview,
    /** Read from the HyperIsland app on this device instead of a backup. */
    val original: Boolean = false,
    val presets: String? = null,
    val newPresets: Int = 0,
)

private enum class BackupAction {
    ExportFile,
    ExportClipboard,
    ImportFile,
    ImportClipboard,
    ImportOriginal,
    CleanUninstalled,
    CleanDisabled,
}

private enum class CleanupAction(
    val title: Int,
    val message: Int,
    val busyAction: BackupAction,
) {
    Uninstalled(
        R.string.backup_clean_uninstalled,
        R.string.backup_clean_uninstalled_confirm,
        BackupAction.CleanUninstalled,
    ),
    Disabled(
        R.string.backup_clean_disabled,
        R.string.backup_clean_disabled_confirm,
        BackupAction.CleanDisabled,
    ),
}
