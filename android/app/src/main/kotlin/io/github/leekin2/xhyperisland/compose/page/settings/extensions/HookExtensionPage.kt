package io.github.leekin2.xhyperisland.compose.page.settings.extensions

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.SettingsItemMargin
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.data.ScopePackages
import io.github.leekin2.xhyperisland.utils.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppRecording
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Community
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.ScreenCapture
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class HookAppEntry(
    val detail: HookExtensionDetail,
    val packages: List<String>,
    @StringRes val title: Int,
    val fallbackIcon: ImageVector,
)

@Composable
internal fun HookExtensionPage(
    prefs: FlutterPrefsRepository,
    onOpenDetail: (HookExtensionDetail) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val entries = remember {
        val all = listOf(
            HookAppEntry(
                detail = HookExtensionDetail.SystemUi,
                packages = listOf(PKG_SYSTEM_UI),
                title = R.string.system_ui,
                fallbackIcon = MiuixIcons.Symbol.Layers.imageVector,
            ),
            HookAppEntry(
                detail = HookExtensionDetail.SystemSettings,
                packages = listOf(PKG_SETTINGS),
                title = R.string.system_settings,
                fallbackIcon = MiuixIcons.Symbol.Settings.imageVector,
            ),
            HookAppEntry(
                detail = HookExtensionDetail.SecurityCenter,
                packages = listOf(ScopePackages.clipboardToastPackage()),
                title = R.string.ext_permission_manager,
                fallbackIcon = MiuixIcons.Symbol.Blocklist.imageVector,
            ),
            HookAppEntry(
                detail = HookExtensionDetail.Xmsf,
                packages = listOf(PKG_XMSF),
                title = R.string.xmsf,
                fallbackIcon = MiuixIcons.Symbol.Community.imageVector,
            ),
            HookAppEntry(
                detail = HookExtensionDetail.ScreenRecorder,
                packages = listOf(PKG_SCREEN_RECORDER),
                title = R.string.screen_recording,
                fallbackIcon = MiuixIcons.Symbol.AppRecording.imageVector,
            ),
            HookAppEntry(
                detail = HookExtensionDetail.Screenshot,
                packages = listOf(PKG_SCREENSHOT),
                title = R.string.ext_screenshot,
                fallbackIcon = MiuixIcons.Symbol.ScreenCapture.imageVector,
            ),
            HookAppEntry(
                detail = HookExtensionDetail.DownloadManager,
                packages = listOf(PKG_DOWNLOAD_MANAGER),
                title = R.string.ext_download_manager,
                fallbackIcon = MiuixIcons.Symbol.Download.imageVector,
            ),
        )
        val installed = ScopePackages.installed(context, all.flatMap { it.packages })
        val globalRom = ScopePackages.isGlobalRom()
        all.filter { ScopePackages.visible(it.packages, installed, globalRom) }
    }

    HookExtensionScaffold(
        title = stringResource(R.string.hook_extension),
        onBack = onBack,
    ) {
        item {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                entries.forEach { entry ->
                    HookAppRow(
                        entry = entry,
                        onClick = { onOpenDetail(entry.detail) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HookAppRow(
    entry: HookAppEntry,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(initialValue = null, entry.packages) {
        value = withContext(Dispatchers.IO) {
            entry.packages.firstNotNullOfOrNull { packageName ->
                loadAppIcon(context, packageName)
            }
        }
    }
    val fallbackTitle = stringResource(entry.title)
    val appLabel = remember(entry.packages) {
        entry.packages.firstNotNullOfOrNull { packageName -> loadAppLabel(context, packageName) }
    }
    val title = appLabel ?: fallbackTitle
    val summary = entry.packages.firstOrNull { packageName ->
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess
    } ?: entry.packages.first()

    BasicComponent(
        startAction = {
            Box(
                modifier = Modifier.padding(end = 16.dp).size(AppIconSize),
                contentAlignment = Alignment.Center,
            ) {
                val currentIcon = icon
                when {
                    // 关联应用：直接画应用图标。
                    currentIcon != null -> Image(
                        bitmap = currentIcon,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> Icon(
                        imageVector = entry.fallbackIcon,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }
        },
        endActions = {
            Icon(
                imageVector = MiuixIcons.Symbol.ChevronForward.imageVector,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        insideMargin = SettingsItemMargin,
        onClick = onClick,
    ) {
        Text(
            text = title,
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = summary,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun loadAppIcon(context: Context, packageName: String): ImageBitmap? = runCatching {
    context.packageManager.getApplicationIcon(packageName).toBitmap(APP_ICON_SIZE).asImageBitmap()
}.getOrNull()

private fun loadAppLabel(context: Context, packageName: String): String? = runCatching {
    val packageManager = context.packageManager
    packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
}.getOrNull()

private const val APP_ICON_SIZE = 144
private val AppIconSize = 40.dp
