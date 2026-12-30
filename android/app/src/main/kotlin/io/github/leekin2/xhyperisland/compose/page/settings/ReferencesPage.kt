package io.github.leekin2.xhyperisland.compose.page.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.BarBackdropContent
import io.github.leekin2.xhyperisland.compose.component.BarBlurHost
import io.github.leekin2.xhyperisland.compose.component.DetailPage
import io.github.leekin2.xhyperisland.compose.component.PredictiveNavigationBackHandler
import io.github.leekin2.xhyperisland.compose.component.PredictiveNavigationBackdrop
import io.github.leekin2.xhyperisland.compose.component.PredictiveNavigationLayer
import io.github.leekin2.xhyperisland.compose.component.SectionTitle
import io.github.leekin2.xhyperisland.compose.component.SettingsAction
import io.github.leekin2.xhyperisland.compose.component.SettingsActionWithArrow
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.component.leftToRight
import io.github.leekin2.xhyperisland.compose.component.predictiveNavigationBackground
import io.github.leekin2.xhyperisland.compose.component.rememberPredictiveNavigationLayerState
import io.github.leekin2.xhyperisland.compose.component.requiresBackdropCapture
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberLongPreference
import io.github.leekin2.xhyperisland.compose.theme.DEFAULT_PREDICTIVE_BACK_TRANSLATION_PERCENT
import io.github.leekin2.xhyperisland.compose.theme.PREF_PREDICTIVE_BACK_MAX_TRANSLATION
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class ReferenceProject(
    val name: String,
    val url: String,
)

private data class LicenseDocument(
    val assetPath: String,
    @StringRes val titleRes: Int? = null,
    val fixedTitle: String? = null,
    val summary: String,
)

@Composable
internal fun ReferencesPage(
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var activeLicense by remember { mutableStateOf<LicenseDocument?>(null) }
    var displayedLicense by remember { mutableStateOf<LicenseDocument?>(null) }
    val licenseShown = activeLicense != null
    val licenseNavigation = rememberPredictiveNavigationLayerState()
    val predictiveBackMaxTranslation = rememberLongPreference(
        prefs,
        PREF_PREDICTIVE_BACK_MAX_TRANSLATION,
        DEFAULT_PREDICTIVE_BACK_TRANSLATION_PERCENT,
    )

    PredictiveNavigationBackHandler(
        visible = licenseShown,
        enabled = licenseShown,
        state = licenseNavigation,
        maxTranslationPercent = predictiveBackMaxTranslation.value,
        onDismiss = { activeLicense = null },
    )

    BarBlurHost(
        captureForEffects = licenseNavigation.requiresBackdropCapture(licenseShown),
        preserveWallpaperAtEdges = true,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            BarBackdropContent(modifier = Modifier.fillMaxSize(), showWallpaper = false) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .predictiveNavigationBackground(licenseNavigation),
                ) {
                    DetailPage(
                        title = stringResource(R.string.about_sources_licenses),
                        onBack = onBack,
                    ) {
                        item {
                            AppCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.references_fork_notice),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.references_description),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                            }
                        }
                        item {
                            SectionTitle(stringResource(R.string.licenses_section))
                            AppCard(modifier = Modifier.fillMaxWidth()) {
                                licenseDocuments.forEach { doc ->
                                    val title = doc.titleRes?.let { stringResource(it) } ?: doc.fixedTitle.orEmpty()
                                    SettingsActionWithArrow(
                                        title = title,
                                        summary = doc.summary,
                                    ) {
                                        displayedLicense = doc
                                        activeLicense = doc
                                    }
                                }
                            }
                        }
                        item {
                            SectionTitle(stringResource(R.string.reference_projects))
                            AppCard(modifier = Modifier.fillMaxWidth()) {
                                referenceProjects.forEach { project ->
                                    SettingsAction(
                                        title = project.name,
                                        summary = leftToRight(project.url),
                                        endIcon = MiuixIcons.Symbol.Link.imageVector,
                                    ) {
                                        context.openUrl(project.url)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PredictiveNavigationBackdrop(
                state = licenseNavigation,
                modifier = Modifier.fillMaxSize(),
            )
            PredictiveNavigationLayer(
                visible = licenseShown,
                state = licenseNavigation,
                maxTranslationPercent = predictiveBackMaxTranslation.value,
            ) {
                displayedLicense?.let { doc ->
                    LicenseTextPage(
                        document = doc,
                        onBack = { activeLicense = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun LicenseTextPage(
    document: LicenseDocument,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val title = document.titleRes?.let { stringResource(it) } ?: document.fixedTitle.orEmpty()
    val state by produceState<Result<List<String>>?>(initialValue = null, document.assetPath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(document.assetPath).bufferedReader(Charsets.UTF_8).use { it.readLines() }
            }
        }
    }

    DetailPage(
        title = title,
        onBack = onBack,
        verticalSpacing = 0.dp,
    ) {
        val loaded = state
        when {
            loaded == null -> Unit
            loaded.isFailure -> {
                item(key = "error") {
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.license_load_failed),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            else -> {
                val lines = loaded.getOrDefault(emptyList())
                itemsIndexed(
                    items = lines,
                    key = { index, _ -> index },
                ) { _, line ->
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = line.ifEmpty { " " },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

private fun Context.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

private val licenseDocuments = listOf(
    LicenseDocument(
        assetPath = "LICENSES/AGPL-3.0.txt",
        fixedTitle = "GNU AGPL v3.0",
        summary = "LICENSES/AGPL-3.0.txt",
    ),
    LicenseDocument(
        assetPath = "NOTICE",
        titleRes = R.string.license_notice_title,
        summary = "NOTICE",
    ),
    LicenseDocument(
        assetPath = "LICENSES/GPL-3.0.txt",
        fixedTitle = "GNU GPL v3.0",
        summary = "LICENSES/GPL-3.0.txt",
    ),
    LicenseDocument(
        assetPath = "LICENSES/LGPL-3.0.txt",
        fixedTitle = "GNU LGPL v3.0",
        summary = "LICENSES/LGPL-3.0.txt",
    ),
    LicenseDocument(
        assetPath = "LICENSES/HyperIsland-MIT.txt",
        fixedTitle = "HyperIsland (MIT)",
        summary = "LICENSES/HyperIsland-MIT.txt",
    ),
    LicenseDocument(
        assetPath = "LICENSES/Apache-2.0.txt",
        fixedTitle = "Apache 2.0",
        summary = "LICENSES/Apache-2.0.txt",
    ),
)

private val referenceProjects = listOf(
    ReferenceProject(
        name = "HyperIsland",
        url = "https://github.com/1812z/HyperIsland",
    ),
    ReferenceProject(
        name = "HyperTweak",
        url = "https://github.com/TakeKazeX/HyperTweak",
    ),
    ReferenceProject(
        name = "Miuix",
        url = "https://github.com/compose-miuix-ui/miuix",
    ),
    ReferenceProject(
        name = "HyperIsland ToolKit",
        url = "https://github.com/D4vidDf/HyperIsland-ToolKit",
    ),
    ReferenceProject(
        name = "libxposed API",
        url = "https://github.com/libxposed/api",
    ),
    ReferenceProject(
        name = "MIUISmoothIsland",
        url = "https://github.com/Leaf-tk/MIUISmoothIsland",
    ),
    ReferenceProject(
        name = "SukiSU-Ultra",
        url = "https://github.com/SukiSU-Ultra/SukiSU-Ultra",
    ),
    ReferenceProject(
        name = "HyperLight",
        url = "https://github.com/KiminonawaResa/HyperLight",
    ),
    ReferenceProject(
        name = "HyperCeiler",
        url = "https://github.com/ReChronoRain/HyperCeiler",
    ),
    ReferenceProject(
        name = "AndroidX Graphics Shapes",
        url = "https://github.com/androidx/androidx/tree/androidx-main/graphics/graphics-shapes",
    ),
    ReferenceProject(
        name = "DexKit",
        url = "https://github.com/LuckyPray/DexKit",
    ),
    ReferenceProject(
        name = "Android-Iconics",
        url = "https://github.com/mikepenz/Android-Iconics",
    ),
    ReferenceProject(
        name = "HyperLyric",
        url = "https://github.com/limczhh/HyperLyric",
    ),
    ReferenceProject(
        name = "HyperSpectrum",
        url = "https://github.com/wxxsfxyzm/HyperSpectrum",
    ),
    ReferenceProject(
        name = "RRRick777",
        url = "https://github.com/RRRick777",
    ),
)
