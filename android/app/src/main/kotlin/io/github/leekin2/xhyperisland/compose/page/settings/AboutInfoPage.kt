package io.github.leekin2.xhyperisland.compose.page.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.SettingsAction
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.leftToRight
import io.github.leekin2.xhyperisland.compose.page.SettingsCatalog
import io.github.leekin2.xhyperisland.compose.service.UpdateService
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AboutInfoPage(
    isCheckingUpdate: Boolean,
    onCheckUpdate: () -> Unit,
    onOpenReferences: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val projectRepo = BuildConfig.PROJECT_REPO.trim()

    DetailPage(
        title = stringResource(R.string.about),
        onBack = onBack,
    ) {
        item(key = "about_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val iconShape = RoundedCornerShape(18.dp)
                val isDark = isDarkTheme()
                Image(
                    painter = painterResource(R.drawable.ic_launcher),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(iconShape)
                        .then(
                            if (isDark) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.14f), iconShape)
                            else Modifier,
                        ),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = leftToRight("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        item(key = "about_links") {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                SettingsAction(
                    title = stringResource(R.string.about_developer),
                    summary = leftToRight(stringResource(R.string.developer_name)),
                    endIcon = MiuixIcons.Symbol.Link.imageVector,
                ) {
                    context.openExternalUrl(DEVELOPER_GITHUB_URL)
                }
                if (projectRepo.isNotEmpty()) {
                    SettingsAction(
                        title = stringResource(R.string.about_source_code),
                        summary = leftToRight(projectRepo),
                        endIcon = MiuixIcons.Symbol.Link.imageVector,
                    ) {
                        context.openExternalUrl("https://github.com/$projectRepo")
                    }
                }
                if (UpdateService.available) {
                    SettingsAction(
                        title = stringResource(R.string.check_update_action),
                        endContent = if (isCheckingUpdate) {
                            {
                                Box(
                                    modifier = Modifier.size(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(size = 18.dp)
                                }
                            }
                        } else {
                            null
                        },
                        enabled = !isCheckingUpdate,
                        onClick = onCheckUpdate,
                    )
                }
                SettingsCatalog.aboutRows.forEach { row ->
                    SettingsActionWithArrow(
                        title = stringResource(row.title),
                        onClick = onOpenReferences,
                    )
                }
            }
        }
    }
}

private fun Context.openExternalUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private const val DEVELOPER_GITHUB_URL = "https://github.com/Leekin2"
