package io.github.leekin2.xhyperisland.compose.navigation

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.leekin2.xhyperisland.compose.component.AppSnackbarHost
import io.github.leekin2.xhyperisland.compose.component.AppTabBar
import io.github.leekin2.xhyperisland.compose.component.AppTabItem
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.BuildConfig
import io.github.leekin2.xhyperisland.compose.component.showText
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.BarBackdropContent
import io.github.leekin2.xhyperisland.compose.component.BarBlurHost
import io.github.leekin2.xhyperisland.compose.component.LocalPageActive
import io.github.leekin2.xhyperisland.compose.component.LocalRootBottomBarPadding
import io.github.leekin2.xhyperisland.compose.component.LimitedFontScale
import io.github.leekin2.xhyperisland.compose.component.LiquidGlassNavigationBar
import io.github.leekin2.xhyperisland.compose.component.LAYER_EXIT_DURATION
import io.github.leekin2.xhyperisland.compose.component.PredictiveNavigationBackHandler
import io.github.leekin2.xhyperisland.compose.component.PredictiveNavigationBackdrop
import io.github.leekin2.xhyperisland.compose.component.PredictiveNavigationLayer
import io.github.leekin2.xhyperisland.compose.component.UpdateDialogHost
import io.github.leekin2.xhyperisland.compose.component.UpdateDialogState
import io.github.leekin2.xhyperisland.compose.component.barBackdrop
import io.github.leekin2.xhyperisland.compose.component.navigationBarBlur
import io.github.leekin2.xhyperisland.compose.component.predictiveNavigationBackground
import io.github.leekin2.xhyperisland.compose.component.rememberPredictiveNavigationLayerState
import io.github.leekin2.xhyperisland.compose.component.requiresBackdropCapture
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.data.channel.BatchChannelTarget
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.data.rememberLongPreference
import io.github.leekin2.xhyperisland.compose.page.AppsPage
import io.github.leekin2.xhyperisland.compose.page.apps.NotificationChannelsPage
import io.github.leekin2.xhyperisland.compose.page.apps.channel.ChannelEditorPage
import io.github.leekin2.xhyperisland.compose.page.apps.channel.BatchChannelSettingsPage
import io.github.leekin2.xhyperisland.compose.page.apps.MediaNotificationPage
import io.github.leekin2.xhyperisland.compose.page.apps.ToastAppsPage
import io.github.leekin2.xhyperisland.compose.page.apps.ToastSettingsPage
import io.github.leekin2.xhyperisland.compose.page.apps.toast.BatchToastSettingsPage
import io.github.leekin2.xhyperisland.compose.page.home.HomePage
import io.github.leekin2.xhyperisland.compose.page.home.rememberHomeOverviewState
import io.github.leekin2.xhyperisland.compose.page.onboarding.OnboardingPage
import io.github.leekin2.xhyperisland.compose.page.SettingsDetail
import io.github.leekin2.xhyperisland.pet.CatDenPage
import io.github.leekin2.xhyperisland.pet.CatDenSettings
import io.github.leekin2.xhyperisland.pet.PetModelsPage
import io.github.leekin2.xhyperisland.compose.page.SettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.AboutInfoPage
import io.github.leekin2.xhyperisland.compose.page.settings.AdvancedSettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.HelpSettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.HideBehaviorPage
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.AppearancePage
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.SoftGlassSceneBrightnessPage
import io.github.leekin2.xhyperisland.compose.page.settings.IslandMaterialPage
import io.github.leekin2.xhyperisland.compose.page.settings.DefaultConfigPage
import io.github.leekin2.xhyperisland.compose.page.settings.AiConfigPage
import io.github.leekin2.xhyperisland.compose.page.settings.BackupRestorePage
import io.github.leekin2.xhyperisland.compose.page.settings.BlurEffectSettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.DebugToolsPage
import io.github.leekin2.xhyperisland.compose.page.settings.FilterRulesPage
import io.github.leekin2.xhyperisland.compose.page.settings.IslandOtherPage
import io.github.leekin2.xhyperisland.compose.page.settings.KeepIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.MoreIslandsPage
import io.github.leekin2.xhyperisland.compose.page.settings.PrivacyIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.GeneralSettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.MessageReplyPage
import io.github.leekin2.xhyperisland.compose.page.settings.PresetConfigPage
import io.github.leekin2.xhyperisland.compose.page.settings.ReferencesPage
import io.github.leekin2.xhyperisland.compose.page.settings.StatusReportPage
import io.github.leekin2.xhyperisland.compose.page.settings.ThemeSettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.WallpaperSettingsPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.BluetoothIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.ChargeIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.DownloadManagerHookPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.FaceUnlockIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.HeartRateIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.HookExtensionDetail
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.HookExtensionPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.HotspotIslandPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.homeassistant.HomeAssistantPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.LockscreenNegativePage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.MusicIslandSpectrumPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.ScreenRecorderHookPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.ScreenshotHookPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.SecurityCenterHookPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.SystemSettingsHookPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.SystemUiHookPage
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.ExtensionSettingsDetail
import io.github.leekin2.xhyperisland.compose.page.settings.extensions.XmsfHookPage
import io.github.leekin2.xhyperisland.compose.service.UpdateService
import io.github.leekin2.xhyperisland.compose.theme.DEFAULT_PREDICTIVE_BACK_TRANSLATION_PERCENT
import io.github.leekin2.xhyperisland.compose.theme.LocalNavigationBarGlassSettings
import io.github.leekin2.xhyperisland.compose.theme.PREF_PREDICTIVE_BACK_MAX_TRANSLATION
import io.github.leekin2.xhyperisland.compose.theme.NavigationBarStyle
import io.github.leekin2.xhyperisland.compose.theme.isGlassEnabled
import io.github.leekin2.xhyperisland.compose.theme.rememberNavigationBarStyle
import io.github.leekin2.xhyperisland.compose.theme.uiGlassMaterial
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Pet
import top.yukonga.miuix.kmp.icon.symbol.Settings

private enum class RootDestination(@StringRes val title: Int, val icon: ImageVector) {
    Home(R.string.nav_home, MiuixIcons.Symbol.HomeScreen.imageVector),
    Apps(R.string.nav_apps, MiuixIcons.Symbol.GridView.imageVector),
    Den(R.string.cat_den_title, MiuixIcons.Symbol.Pet.imageVector),
    Settings(R.string.nav_settings, MiuixIcons.Symbol.Settings.imageVector),
}

private enum class ThemeSubpage { BlurEffects, Wallpaper }

@Composable
internal fun HyperIslandApp(
    prefs: FlutterPrefsRepository,
) {
    val context = LocalContext.current
    val denInBottomBar by rememberBooleanPreference(
        prefs, CatDenSettings.SHOW_IN_BOTTOM_BAR, CatDenSettings.SHOW_IN_BOTTOM_BAR_DEFAULT,
    )
    val destinations = remember(denInBottomBar) {
        RootDestination.entries.filter { it != RootDestination.Den || denInBottomBar }
    }
    var lastRootDestinationName by rememberSaveable { mutableStateOf(RootDestination.Home.name) }
    // A pager must keep the same page count and content for the lifetime of its layout.
    val pagerState = key(denInBottomBar) {
        val saved = RootDestination.entries.firstOrNull { it.name == lastRootDestinationName }
            ?: RootDestination.Home
        val initialPage = destinations.indexOf(saved).takeIf { it >= 0 }
            ?: destinations.indexOf(RootDestination.Settings).coerceAtLeast(0)
        rememberPagerState(initialPage = initialPage, pageCount = { destinations.size })
    }
    val pagerScope = key(denInBottomBar) { rememberCoroutineScope() }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            destinations.getOrNull(page)?.let { lastRootDestinationName = it.name }
        }
    }
    val homeOverviewState = rememberHomeOverviewState(prefs)
    val scope = rememberCoroutineScope()
    val rootSnackbarState = remember { SnackbarHostState() }
    val alreadyLatestMessage = stringResource(R.string.already_latest)
    var updateDialogState by remember { mutableStateOf<UpdateDialogState?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val navigationBarStyle = rememberNavigationBarStyle(prefs)
    val navigationBarGlass = LocalNavigationBarGlassSettings.current
    val navigationBarGlassEnabled = isGlassEnabled(navigationBarGlass)
    val predictiveBackMaxTranslation = rememberLongPreference(
        prefs,
        PREF_PREDICTIVE_BACK_MAX_TRANSLATION,
        DEFAULT_PREDICTIVE_BACK_TRANSLATION_PERCENT,
    )
    var visibleDetail by remember { mutableStateOf<SettingsDetail?>(null) }
    var detailParent by remember { mutableStateOf<SettingsDetail?>(null) }
    var nestedSettingsDetail by remember { mutableStateOf<SettingsDetail?>(null) }
    var renderedNestedSettingsDetail by remember { mutableStateOf<SettingsDetail?>(null) }
    var onboardingFromNested by remember { mutableStateOf(false) }
    var referencesFromNested by remember { mutableStateOf(false) }
    var themeSubFromNested by remember { mutableStateOf<ThemeSubpage?>(null) }
    val advancedListState = rememberLazyListState()
    val moreIslandsListState = rememberLazyListState()
    val toastAppsListState = rememberLazyListState()
    var visibleChannelApp by remember { mutableStateOf<InstalledApp?>(null) }
    var visibleToastApp by remember { mutableStateOf<InstalledApp?>(null) }
    var detailShown by remember { mutableStateOf(false) }
    var mediaShown by remember { mutableStateOf(false) }
    var toastFromChannelShown by remember { mutableStateOf(false) }
    var visibleChannelEditor by remember { mutableStateOf<io.github.leekin2.xhyperisland.compose.data.NotificationChannelInfo?>(null) }
    var batchChannelTarget by remember { mutableStateOf<BatchChannelTarget?>(null) }
    var batchToastPackages by remember { mutableStateOf<Set<String>?>(null) }
    var materialShown by remember { mutableStateOf(false) }
    var sceneBrightnessShown by remember { mutableStateOf(false) }
    var themeSubpage by remember { mutableStateOf(ThemeSubpage.Wallpaper) }
    var themeSubpageShown by remember { mutableStateOf(false) }
    var petModelsShown by remember { mutableStateOf(false) }
    var renderedPetModels by remember { mutableStateOf(false) }
    var denOpensOnSettings by remember { mutableStateOf(false) }
    var extensionDetail by remember { mutableStateOf<HookExtensionDetail?>(null) }
    var extensionSubDetail by remember { mutableStateOf<ExtensionSettingsDetail?>(null) }
    // Keep the last route composed until AnimatedVisibility finishes its exit transition.
    var renderedExtensionSubDetail by remember { mutableStateOf<ExtensionSettingsDetail?>(null) }
    val moreIslandDetailShown = visibleDetail == SettingsDetail.MoreIslands && extensionSubDetail != null
    val nestedPetModelsShown = petModelsShown && nestedSettingsDetail != null
    val toastSubInLayer2 = visibleDetail == SettingsDetail.ToastApps &&
        (visibleToastApp != null || batchToastPackages != null)
    val toastSubInLayer3 = nestedSettingsDetail == SettingsDetail.ToastApps &&
        (visibleToastApp != null || batchToastPackages != null)
    val nestedDetailShown = mediaShown || toastFromChannelShown || materialShown || sceneBrightnessShown ||
        themeSubpageShown || moreIslandDetailShown || toastSubInLayer2 ||
        (petModelsShown && nestedSettingsDetail == null) ||
        visibleChannelEditor != null || (visibleChannelApp != null && batchChannelTarget != null) ||
        extensionDetail != null || nestedSettingsDetail != null
    val extensionSubDetailShown = (extensionSubDetail != null && !moreIslandDetailShown) ||
        nestedPetModelsShown || onboardingFromNested || referencesFromNested ||
        themeSubFromNested != null || toastSubInLayer3
    val detailNavigationState = rememberPredictiveNavigationLayerState()
    val nestedNavigationState = rememberPredictiveNavigationLayerState()
    val extensionNavigationState = rememberPredictiveNavigationLayerState()
    val rootPetModelsShown = petModelsShown && !detailShown
    val bottomBarHidden = detailShown || rootPetModelsShown
    val rootNavigationState = if (!detailShown && renderedPetModels) {
        nestedNavigationState
    } else detailNavigationState
    val bottomBarProgress = remember { Animatable(0f) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    var bottomBarComposed by remember { mutableStateOf(true) }
    val density = LocalDensity.current

    fun openPetModels() {
        renderedPetModels = true
        petModelsShown = true
    }

    LaunchedEffect(petModelsShown, nestedNavigationState.isLayerComposed, extensionNavigationState.isLayerComposed) {
        if (!petModelsShown && !nestedNavigationState.isLayerComposed && !extensionNavigationState.isLayerComposed) {
            renderedPetModels = false
        }
    }

    LaunchedEffect(nestedSettingsDetail, nestedNavigationState.isLayerComposed) {
        if (nestedSettingsDetail == null && !nestedNavigationState.isLayerComposed) {
            renderedNestedSettingsDetail = null
        }
    }

    fun openExtensionSettings(detail: ExtensionSettingsDetail) {
        renderedExtensionSubDetail = detail
        extensionSubDetail = detail
    }

    fun openNestedSettingsDetail(detail: SettingsDetail) {
        if (detail == SettingsDetail.HookExtension && visibleDetail == SettingsDetail.Advanced) {
            // Keep HookExtension on Layer 1 so its 2 nested levels stay inside the 3-layer blur stack.
            detailParent = SettingsDetail.Advanced
            extensionDetail = null
            extensionSubDetail = null
            nestedSettingsDetail = null
            visibleDetail = SettingsDetail.HookExtension
            return
        }
        extensionSubDetail = null
        renderedNestedSettingsDetail = detail
        nestedSettingsDetail = detail
    }

    fun openSettingsDetail(detail: SettingsDetail) {
        batchChannelTarget = null
        batchToastPackages = null
        visibleChannelApp = null
        visibleToastApp = null
        visibleChannelEditor = null
        mediaShown = false
        toastFromChannelShown = false
        materialShown = false
        sceneBrightnessShown = false
        themeSubpageShown = false
        petModelsShown = false
        denOpensOnSettings = false
        extensionDetail = null
        extensionSubDetail = null
        detailParent = null
        nestedSettingsDetail = null
        onboardingFromNested = false
        referencesFromNested = false
        themeSubFromNested = null
        visibleDetail = detail
        detailShown = true
    }

    @Composable
    fun RootBottomBar(enabled: Boolean = true) {
        val backdrop = if (navigationBarGlassEnabled) barBackdrop() else null
        val surface = MiuixTheme.colorScheme.surface
        val surfaceContainer = MiuixTheme.colorScheme.surfaceContainer
        val onSelect: (Int) -> Unit = { index ->
            if (enabled && index in destinations.indices && pagerState.targetPage != index) {
                pagerScope.launch { pagerState.animateScrollToPage(index) }
            }
        }
        when (navigationBarStyle) {
            NavigationBarStyle.Pill -> AppTabBar(
                items = destinations.map { destination ->
                    val label = if (destination == RootDestination.Den) R.string.pet_den_tab_home else destination.title
                    AppTabItem(icon = destination.icon, label = stringResource(label))
                },
                selectedIndex = pagerState.currentPage.coerceAtMost(destinations.lastIndex),
                onSelect = onSelect,
                backdrop = backdrop,
                glassSettings = navigationBarGlass,
                enabled = enabled,
            )
            NavigationBarStyle.Default -> NavigationBar(
                modifier = Modifier.navigationBarBlur(backdrop, surface, navigationBarGlass),
                color = if (backdrop == null) surface else Color.Transparent,
            ) {
                destinations.forEachIndexed { index, destination ->
                    NavigationBarItem(
                        selected = pagerState.currentPage == index,
                        onClick = { onSelect(index) },
                        icon = destination.icon,
                        label = stringResource(destination.title),
                        enabled = enabled,
                    )
                }
            }
            NavigationBarStyle.Os3 -> FloatingNavigationBar(
                modifier = Modifier.navigationBarBlur(
                    backdrop,
                    surfaceContainer,
                    navigationBarGlass,
                    shape = RoundedCornerShape(FloatingToolbarDefaults.CornerRadius),
                ),
                color = if (backdrop == null) surfaceContainer else Color.Transparent,
            ) {
                destinations.forEachIndexed { index, destination ->
                    FloatingNavigationBarItem(
                        selected = pagerState.currentPage == index,
                        onClick = { onSelect(index) },
                        icon = destination.icon,
                        label = stringResource(destination.title),
                        enabled = enabled,
                    )
                }
            }
            NavigationBarStyle.Os4 -> GlassNavigationBar(
                selectedIndex = pagerState.currentPage.coerceAtMost(destinations.lastIndex),
                onSelect = onSelect,
                items = destinations.map { destination ->
                    GlassNavigationItem(icon = destination.icon, label = stringResource(destination.title))
                },
                backdrop = backdrop,
                material = uiGlassMaterial(GlassNavigationBarDefaults.material(), navigationBarGlass),
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .widthIn(max = 76.dp * destinations.size + GlassNavigationBarDefaults.ContentPaddingHorizontal * 2),
            )
            NavigationBarStyle.LiquidGlass -> LiquidGlassNavigationBar(
                selectedIndex = pagerState.settledPage.coerceAtMost(destinations.lastIndex),
                onTabSelected = onSelect,
                items = destinations.map { destination ->
                    val label = if (destination == RootDestination.Den) R.string.pet_den_tab_home else destination.title
                    NavigationItem(icon = destination.icon, label = stringResource(label))
                },
                backdrop = backdrop,
                blurRadius = navigationBarGlass.blurRadiusDp,
                tintStrength = navigationBarGlass.tintStrength,
                enabled = enabled,
            )
        }
    }

    fun requestUpdateCheck(showUpToDate: Boolean) {
        if (!UpdateService.available || isCheckingUpdate) return
        isCheckingUpdate = true
        scope.launch {
            var showAlreadyLatest = false
            try {
                val update = UpdateService.fetchIfNewer(BuildConfig.VERSION_NAME)
                if (update != null) {
                    updateDialogState = UpdateDialogState.Available(
                        currentVersion = BuildConfig.VERSION_NAME,
                        update = update,
                    )
                } else if (showUpToDate) {
                    showAlreadyLatest = true
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                updateDialogState = UpdateDialogState.Failure
            } finally {
                isCheckingUpdate = false
            }
            if (showAlreadyLatest) {
                rootSnackbarState.showText(alreadyLatestMessage)
            }
        }
    }

    LaunchedEffect(prefs) {
        if (UpdateService.available && prefs.getBoolean(PREF_CHECK_UPDATE_ON_LAUNCH, false)) {
            requestUpdateCheck(showUpToDate = false)
        }
    }

    fun closeDetail() {
        val parent = detailParent
        if (parent != null) {
            detailParent = null
            extensionDetail = null
            extensionSubDetail = null
            nestedSettingsDetail = null
            visibleDetail = parent
            return
        }
        extensionSubDetail = null
        nestedSettingsDetail = null
        onboardingFromNested = false
        referencesFromNested = false
        themeSubFromNested = null
        toastFromChannelShown = false
        detailShown = false
        themeSubpageShown = false
        petModelsShown = false
        visibleToastApp = null
        batchChannelTarget = null
        batchToastPackages = null
    }

    LaunchedEffect(bottomBarHidden, rootNavigationState.isBackActive) {
        if (rootNavigationState.isBackActive) {
            bottomBarComposed = true
        } else {
            if (!bottomBarHidden) bottomBarComposed = true
            bottomBarProgress.animateTo(
                if (bottomBarHidden) 1f else 0f,
                tween(
                    if (bottomBarHidden) BOTTOM_BAR_ENTER_DURATION else LAYER_EXIT_DURATION,
                    easing = FastOutSlowInEasing,
                ),
            )
            if (bottomBarHidden) bottomBarComposed = false
        }
    }

    BackHandler(enabled = detailShown && !nestedDetailShown && detailParent != null) {
        closeDetail()
    }

    PredictiveNavigationBackHandler(
        visible = detailShown,
        enabled = detailShown && !nestedDetailShown && detailParent == null,
        state = detailNavigationState,
        maxTranslationPercent = predictiveBackMaxTranslation.value,
        onDismiss = {
            detailShown = false
            detailParent = null
            nestedSettingsDetail = null
            onboardingFromNested = false
            referencesFromNested = false
            themeSubFromNested = null
            batchChannelTarget = null
            batchToastPackages = null
        },
        additionalCommitAnimation = { _, _ ->
            bottomBarProgress.animateTo(
                0f,
                tween(LAYER_EXIT_DURATION, easing = FastOutSlowInEasing),
            )
        },
    )

    PredictiveNavigationBackHandler(
        visible = nestedDetailShown,
        enabled = nestedDetailShown && !extensionSubDetailShown,
        state = nestedNavigationState,
        maxTranslationPercent = predictiveBackMaxTranslation.value,
        onDismiss = {
            mediaShown = false
            toastFromChannelShown = false
            materialShown = false
            sceneBrightnessShown = false
            themeSubpageShown = false
            petModelsShown = false
            nestedSettingsDetail = null
            onboardingFromNested = false
            referencesFromNested = false
            themeSubFromNested = null
            visibleChannelEditor = null
            visibleToastApp = null
            batchToastPackages = null
            if (visibleChannelApp != null) batchChannelTarget = null
            extensionDetail = null
            extensionSubDetail = null
        },
    )

    PredictiveNavigationBackHandler(
        visible = extensionSubDetailShown,
        enabled = extensionSubDetailShown,
        state = extensionNavigationState,
        maxTranslationPercent = predictiveBackMaxTranslation.value,
        onDismiss = {
            extensionSubDetail = null
            if (nestedSettingsDetail != null) petModelsShown = false
            onboardingFromNested = false
            referencesFromNested = false
            themeSubFromNested = null
            visibleToastApp = null
            batchToastPackages = null
        },
    )

    BarBlurHost(
        captureForEffects = navigationBarGlassEnabled ||
            rootNavigationState.requiresBackdropCapture(bottomBarHidden),
        captureForGlass = false,
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { AppSnackbarHost(rootSnackbarState) },
            bottomBar = {
                // Reserve space without composing a transparent, clickable second navigation bar.
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { bottomBarHeightPx.toDp() }),
                )
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize()) {
                BarBackdropContent(
                    modifier = Modifier.fillMaxSize(),
                    shareWallpaperWithChildPages = true,
                ) {
                    // Keep the wallpaper and its backdrop capture full-screen as the pager recedes.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .predictiveNavigationBackground(rootNavigationState),
                    ) {
                        CompositionLocalProvider(
                            LocalRootBottomBarPadding provides padding.calculateBottomPadding(),
                        ) {
                            key(pagerState) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize(),
                                beyondViewportPageCount = 1,
                            ) { page ->
                            CompositionLocalProvider(
                                LocalPageActive provides
                                    (pagerState.settledPage == page && !detailShown && !petModelsShown),
                            ) {
                            when (destinations.getOrNull(page)) {
                                RootDestination.Home -> HomePage(
                                    prefs = prefs,
                                    state = homeOverviewState,
                                    isActive = pagerState.settledPage == page,
                                    onOpenApps = {
                                        pagerScope.launch { pagerState.animateScrollToPage(destinations.indexOf(RootDestination.Apps)) }
                                    },
                                    onOpenAppearance = { openSettingsDetail(SettingsDetail.Appearance) },
                                    onImportOriginal = { openSettingsDetail(SettingsDetail.BackupRestore) },
                                )
                                RootDestination.Apps -> AppsPage(
                                    prefs = prefs,
                                    isActive = pagerState.targetPage == page && !detailShown,
                                    onOpenChannels = { app ->
                                        batchChannelTarget = null
                                        batchToastPackages = null
                                        visibleDetail = null
                                        visibleToastApp = null
                                        toastFromChannelShown = false
                                        mediaShown = false
                                        visibleChannelApp = app
                                        detailShown = true
                                    },
                                    onOpenBatchChannelSettings = { packages ->
                                        batchToastPackages = null
                                        visibleDetail = null
                                        visibleChannelApp = null
                                        visibleToastApp = null
                                        batchChannelTarget = BatchChannelTarget.Apps(packages)
                                        detailShown = true
                                    },
                                )
                                RootDestination.Settings -> SettingsPage(
                                    prefs = prefs,
                                    onOpenDetail = ::openSettingsDetail,
                                )
                                RootDestination.Den -> CatDenPage(
                                    prefs = prefs,
                                    onBack = null,
                                    previewPaused = pagerState.settledPage != page || detailShown || petModelsShown,
                                    onRemoveBottomBarEntry = {
                                        openSettingsDetail(SettingsDetail.CatDen)
                                        denOpensOnSettings = true
                                    },
                                    onManageModels = ::openPetModels,
                                )
                                null -> Unit
                            }
                            }
                            }
                            }
                        }
                    }
                }

                PredictiveNavigationBackdrop(
                    state = detailNavigationState,
                    modifier = Modifier.fillMaxSize(),
                )

                BarBlurHost(
                    captureForEffects = nestedNavigationState.requiresBackdropCapture(nestedDetailShown),
                    preserveWallpaperAtEdges = true,
                ) {
                BarBackdropContent(modifier = Modifier.fillMaxSize(), showWallpaper = false) {
                    PredictiveNavigationLayer(
                        visible = detailShown,
                        state = detailNavigationState,
                        backgroundState = nestedNavigationState,
                        maxTranslationPercent = predictiveBackMaxTranslation.value,
                    ) {
                        val channelApp = visibleChannelApp
                        if (channelApp != null) {
                            NotificationChannelsPage(
                                app = channelApp,
                                prefs = prefs,
                                onBack = ::closeDetail,
                                onOpenToastSettings = {
                                    mediaShown = false
                                    materialShown = false
                                    visibleChannelEditor = null
                                    toastFromChannelShown = true
                                },
                                onOpenMediaSettings = {
                                    toastFromChannelShown = false
                                    materialShown = false
                                    visibleChannelEditor = null
                                    mediaShown = true
                                },
                                onOpenChannelSettings = { channel ->
                                    mediaShown = false
                                    toastFromChannelShown = false
                                    materialShown = false
                                    visibleChannelEditor = channel
                                },
                                onOpenBatchChannelSettings = { channelIds ->
                                    mediaShown = false
                                    toastFromChannelShown = false
                                    materialShown = false
                                    visibleChannelEditor = null
                                    batchChannelTarget = BatchChannelTarget.Channels(
                                        channelApp.packageName,
                                        channelIds,
                                    )
                                },
                            )
                        } else if (visibleDetail == null && visibleToastApp != null) {
                            ToastSettingsPage(
                                app = visibleToastApp!!,
                                prefs = prefs,
                                onBack = ::closeDetail,
                            )
                        } else if (batchChannelTarget != null) {
                            BatchChannelSettingsPage(
                                target = batchChannelTarget!!,
                                prefs = prefs,
                                onBack = ::closeDetail,
                            )
                        } else if (visibleDetail == null && batchToastPackages != null) {
                            BatchToastSettingsPage(
                                packageNames = batchToastPackages!!,
                                prefs = prefs,
                                onBack = ::closeDetail,
                            )
                        } else {
                            when (visibleDetail) {
                                SettingsDetail.Appearance -> AppearancePage(
                                    prefs = prefs,
                                    materialVisible = materialShown || sceneBrightnessShown,
                                    onOpenMaterial = {
                                        mediaShown = false
                                        sceneBrightnessShown = false
                                        materialShown = true
                                    },
                                    onOpenSceneBrightness = {
                                        mediaShown = false
                                        materialShown = false
                                        sceneBrightnessShown = true
                                    },
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.Theme -> ThemeSettingsPage(
                                    prefs = prefs,
                                    onBack = ::closeDetail,
                                    onOpenBlurSettings = {
                                        themeSubpage = ThemeSubpage.BlurEffects
                                        themeSubpageShown = true
                                    },
                                    onOpenWallpaper = {
                                        themeSubpage = ThemeSubpage.Wallpaper
                                        themeSubpageShown = true
                                    },
                                )
                                SettingsDetail.HideBehavior -> HideBehaviorPage(prefs, ::closeDetail)
                                SettingsDetail.DefaultConfig -> DefaultConfigPage(prefs, ::closeDetail)
                                SettingsDetail.Preset -> PresetConfigPage(
                                    prefs = prefs,
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.AiConfig -> AiConfigPage(prefs, ::closeDetail)
                                SettingsDetail.MessageReply -> MessageReplyPage(prefs, ::closeDetail)
                                SettingsDetail.HomeAssistant -> HomeAssistantPage(prefs, ::closeDetail)
                                SettingsDetail.General -> GeneralSettingsPage(
                                    prefs = prefs,
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.CatDen -> CatDenPage(
                                    prefs = prefs,
                                    onBack = ::closeDetail,
                                    previewPaused = petModelsShown,
                                    startOnSettings = denOpensOnSettings,
                                    onManageModels = ::openPetModels,
                                )
                                SettingsDetail.Other -> IslandOtherPage(
                                    prefs = prefs,
                                    onOpenFilterRules = { openNestedSettingsDetail(SettingsDetail.FilterRules) },
                                    onOpenHideBehavior = { openNestedSettingsDetail(SettingsDetail.HideBehavior) },
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.Help -> HelpSettingsPage(
                                    onOpenDetail = ::openNestedSettingsDetail,
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.References -> ReferencesPage(prefs, ::closeDetail)
                                SettingsDetail.StatusReport -> StatusReportPage(prefs, ::closeDetail)
                                SettingsDetail.BackupRestore -> BackupRestorePage(::closeDetail)
                                SettingsDetail.DebugTools -> DebugToolsPage(
                                    prefs = prefs,
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.FilterRules -> FilterRulesPage(prefs, ::closeDetail)
                                SettingsDetail.KeepIsland -> KeepIslandPage(prefs, ::closeDetail)
                                SettingsDetail.MoreIslands -> MoreIslandsPage(
                                    prefs = prefs,
                                    onOpenDetail = ::openExtensionSettings,
                                    onOpenSettingsDetail = ::openNestedSettingsDetail,
                                    onBack = ::closeDetail,
                                    listState = moreIslandsListState,
                                )
                                SettingsDetail.Advanced -> AdvancedSettingsPage(
                                    onOpenDetail = ::openNestedSettingsDetail,
                                    onBack = ::closeDetail,
                                    listState = advancedListState,
                                )
                                SettingsDetail.ToastApps -> ToastAppsPage(
                                    prefs = prefs,
                                    isActive = detailShown && !nestedDetailShown,
                                    onOpenToastSettings = { app ->
                                        batchToastPackages = null
                                        visibleToastApp = app
                                    },
                                    onOpenBatchToastSettings = { packages ->
                                        visibleToastApp = null
                                        batchToastPackages = packages
                                    },
                                    onBack = ::closeDetail,
                                    listState = toastAppsListState,
                                )
                                SettingsDetail.HookExtension -> HookExtensionPage(
                                    prefs = prefs,
                                    onOpenDetail = {
                                        extensionSubDetail = null
                                        extensionDetail = it
                                    },
                                    onBack = ::closeDetail,
                                )
                                SettingsDetail.Onboarding -> OnboardingPage(
                                    prefs = prefs,
                                    showCloseButton = true,
                                    fromSettings = true,
                                    startInRecommended = true,
                                    onOpenStatusReport = { openSettingsDetail(SettingsDetail.StatusReport) },
                                    onFinished = ::closeDetail,
                                )
                                SettingsDetail.About -> AboutInfoPage(
                                    isCheckingUpdate = isCheckingUpdate,
                                    onCheckUpdate = { requestUpdateCheck(showUpToDate = true) },
                                    onOpenReferences = { openNestedSettingsDetail(SettingsDetail.References) },
                                    onBack = ::closeDetail,
                                )
                                null -> Unit
                            }
                        }
                    }
                }

                PredictiveNavigationBackdrop(
                    state = nestedNavigationState,
                    modifier = Modifier.fillMaxSize(),
                )

                BarBlurHost(
                    captureForEffects = extensionNavigationState.requiresBackdropCapture(
                        extensionSubDetailShown,
                    ),
                    preserveWallpaperAtEdges = true,
                ) {
                    BarBackdropContent(modifier = Modifier.fillMaxSize(), showWallpaper = false) {
                        PredictiveNavigationLayer(
                            visible = nestedDetailShown,
                            state = nestedNavigationState,
                            backgroundState = extensionNavigationState,
                            maxTranslationPercent = predictiveBackMaxTranslation.value,
                        ) {
                            when (extensionDetail) {
                                HookExtensionDetail.SystemUi -> SystemUiHookPage(
                                    prefs = prefs,
                                    onOpenDetail = ::openExtensionSettings,
                                    onBack = {
                                        extensionSubDetail = null
                                        extensionDetail = null
                                    },
                                )
                                HookExtensionDetail.SystemSettings -> SystemSettingsHookPage(
                                    prefs = prefs,
                                    onBack = { extensionDetail = null },
                                )
                                HookExtensionDetail.SecurityCenter -> SecurityCenterHookPage(
                                    prefs = prefs,
                                    onBack = { extensionDetail = null },
                                )
                                HookExtensionDetail.Xmsf -> XmsfHookPage(
                                    prefs = prefs,
                                    onBack = { extensionDetail = null },
                                )
                                HookExtensionDetail.ScreenRecorder -> ScreenRecorderHookPage(
                                    prefs = prefs,
                                    onBack = { extensionDetail = null },
                                )
                                HookExtensionDetail.Screenshot -> ScreenshotHookPage(
                                    prefs = prefs,
                                    onBack = { extensionDetail = null },
                                )
                                HookExtensionDetail.DownloadManager -> DownloadManagerHookPage(
                                    prefs = prefs,
                                    onBack = { extensionDetail = null },
                                )
                                null -> if (batchChannelTarget != null && visibleChannelApp != null) {
                                    BatchChannelSettingsPage(
                                        target = batchChannelTarget!!,
                                        prefs = prefs,
                                        onBack = { batchChannelTarget = null },
                                    )
                                } else if (visibleChannelEditor != null && visibleChannelApp != null) {
                                    ChannelEditorPage(
                                        appPackage = visibleChannelApp!!.packageName,
                                        channel = visibleChannelEditor!!,
                                        prefs = prefs,
                                        onBack = { visibleChannelEditor = null },
                                    )
                                } else if (visibleDetail == SettingsDetail.ToastApps && visibleToastApp != null) {
                                    ToastSettingsPage(
                                        app = visibleToastApp!!,
                                        prefs = prefs,
                                        onBack = { visibleToastApp = null },
                                    )
                                } else if (visibleDetail == SettingsDetail.ToastApps && batchToastPackages != null) {
                                    BatchToastSettingsPage(
                                        packageNames = batchToastPackages!!,
                                        prefs = prefs,
                                        onBack = { batchToastPackages = null },
                                    )
                                } else if (renderedNestedSettingsDetail != null && (nestedSettingsDetail != null || !nestedDetailShown)) {
                                    NestedSettingsDetailPage(
                                        detail = renderedNestedSettingsDetail,
                                        prefs = prefs,
                                        isActive = nestedDetailShown && !extensionSubDetailShown,
                                        petPreviewPaused = nestedPetModelsShown,
                                        isCheckingUpdate = isCheckingUpdate,
                                        toastAppsListState = toastAppsListState,
                                        onManagePetModels = ::openPetModels,
                                        onOpenOnboarding = { onboardingFromNested = true },
                                        onOpenStatusReport = { openSettingsDetail(SettingsDetail.StatusReport) },
                                        onOpenReferences = { referencesFromNested = true },
                                        onCheckUpdate = { requestUpdateCheck(showUpToDate = true) },
                                        onOpenThemeBlur = { themeSubFromNested = ThemeSubpage.BlurEffects },
                                        onOpenThemeWallpaper = { themeSubFromNested = ThemeSubpage.Wallpaper },
                                        onOpenToastApp = { app ->
                                            batchToastPackages = null
                                            visibleToastApp = app
                                        },
                                        onOpenBatchToast = { packages ->
                                            visibleToastApp = null
                                            batchToastPackages = packages
                                        },
                                        onBack = { nestedSettingsDetail = null },
                                    )
                                } else if (renderedPetModels && (petModelsShown || !nestedDetailShown) && nestedSettingsDetail == null) {
                                    PetModelsPage(prefs, onBack = { petModelsShown = false })
                                } else if (visibleDetail == SettingsDetail.MoreIslands) {
                                    ExtensionSubDetailPage(
                                        detail = renderedExtensionSubDetail,
                                        prefs = prefs,
                                        onBack = { extensionSubDetail = null },
                                    )
                                } else if (visibleDetail == SettingsDetail.Theme) {
                                    when (themeSubpage) {
                                        ThemeSubpage.BlurEffects -> BlurEffectSettingsPage(
                                            prefs = prefs,
                                            onBack = { themeSubpageShown = false },
                                        )
                                        ThemeSubpage.Wallpaper -> WallpaperSettingsPage(
                                            prefs = prefs,
                                            onBack = { themeSubpageShown = false },
                                        )
                                    }
                                } else if (sceneBrightnessShown) {
                                    SoftGlassSceneBrightnessPage(
                                        prefs = prefs,
                                        onBack = { sceneBrightnessShown = false },
                                    )
                                } else if (materialShown) {
                                    IslandMaterialPage(
                                        prefs = prefs,
                                        onBack = { materialShown = false },
                                    )
                                } else if (toastFromChannelShown && visibleChannelApp != null) {
                                    ToastSettingsPage(
                                        app = visibleChannelApp!!,
                                        prefs = prefs,
                                        onBack = { toastFromChannelShown = false },
                                    )
                                } else {
                                    visibleChannelApp?.let { app ->
                                        MediaNotificationPage(
                                            app = app,
                                            prefs = prefs,
                                            onBack = { mediaShown = false },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PredictiveNavigationBackdrop(
                        state = extensionNavigationState,
                        modifier = Modifier.fillMaxSize(),
                    )

                    PredictiveNavigationLayer(
                        visible = extensionSubDetailShown,
                        state = extensionNavigationState,
                        maxTranslationPercent = predictiveBackMaxTranslation.value,
                    ) {
                        if (onboardingFromNested) {
                            OnboardingPage(
                                prefs = prefs,
                                showCloseButton = true,
                                fromSettings = true,
                                startInRecommended = true,
                                onOpenStatusReport = { openSettingsDetail(SettingsDetail.StatusReport) },
                                onFinished = { onboardingFromNested = false },
                            )
                        } else if (referencesFromNested) {
                            ReferencesPage(
                                prefs = prefs,
                                onBack = { referencesFromNested = false },
                            )
                        } else if (themeSubFromNested != null) {
                            when (themeSubFromNested) {
                                ThemeSubpage.BlurEffects -> BlurEffectSettingsPage(
                                    prefs = prefs,
                                    onBack = { themeSubFromNested = null },
                                )
                                ThemeSubpage.Wallpaper -> WallpaperSettingsPage(
                                    prefs = prefs,
                                    onBack = { themeSubFromNested = null },
                                )
                                null -> Unit
                            }
                        } else if (toastSubInLayer3 && visibleToastApp != null) {
                            ToastSettingsPage(
                                app = visibleToastApp!!,
                                prefs = prefs,
                                onBack = { visibleToastApp = null },
                            )
                        } else if (toastSubInLayer3 && batchToastPackages != null) {
                            BatchToastSettingsPage(
                                packageNames = batchToastPackages!!,
                                prefs = prefs,
                                onBack = { batchToastPackages = null },
                            )
                        } else if (renderedPetModels && (nestedPetModelsShown || !extensionSubDetailShown) && nestedSettingsDetail != null) {
                            PetModelsPage(prefs, onBack = { petModelsShown = false })
                        } else {
                            ExtensionSubDetailPage(
                                detail = renderedExtensionSubDetail,
                                prefs = prefs,
                                onBack = { extensionSubDetail = null },
                            )
                        }
                    }
                }
                }

                if (bottomBarComposed) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { bottomBarHeightPx = it.height }
                            .graphicsLayer {
                            translationY = size.height * bottomBarProgress.value
                            alpha = 1f - bottomBarProgress.value
                        },
                    ) {
                        LimitedFontScale(BOTTOM_BAR_MAX_FONT_SCALE) { RootBottomBar(enabled = !bottomBarHidden) }
                    }
                }
            }
        }
    }

    UpdateDialogHost(
        state = updateDialogState,
        onDismiss = { updateDialogState = null },
        onViewUpdate = { releaseUrl ->
            updateDialogState = null
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)))
            }.onFailure {
                updateDialogState = UpdateDialogState.Failure
            }
        },
    )
}

@Composable
private fun NestedSettingsDetailPage(
    detail: SettingsDetail?,
    prefs: FlutterPrefsRepository,
    isActive: Boolean,
    petPreviewPaused: Boolean,
    isCheckingUpdate: Boolean,
    toastAppsListState: androidx.compose.foundation.lazy.LazyListState,
    onManagePetModels: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenStatusReport: () -> Unit,
    onOpenReferences: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenThemeBlur: () -> Unit,
    onOpenThemeWallpaper: () -> Unit,
    onOpenToastApp: (InstalledApp) -> Unit,
    onOpenBatchToast: (Set<String>) -> Unit,
    onBack: () -> Unit,
) {
    when (detail) {
        SettingsDetail.FilterRules -> FilterRulesPage(prefs, onBack)
        SettingsDetail.HideBehavior -> HideBehaviorPage(prefs, onBack)
        SettingsDetail.KeepIsland -> KeepIslandPage(prefs, onBack)
        SettingsDetail.CatDen -> CatDenPage(
            prefs = prefs,
            onBack = onBack,
            previewPaused = petPreviewPaused,
            onManageModels = onManagePetModels,
        )
        SettingsDetail.HomeAssistant -> HomeAssistantPage(prefs, onBack)
        SettingsDetail.Theme -> ThemeSettingsPage(
            prefs = prefs,
            onBack = onBack,
            onOpenBlurSettings = onOpenThemeBlur,
            onOpenWallpaper = onOpenThemeWallpaper,
        )
        SettingsDetail.BackupRestore -> BackupRestorePage(onBack)
        SettingsDetail.Onboarding -> OnboardingPage(
            prefs = prefs,
            showCloseButton = true,
            fromSettings = true,
            startInRecommended = true,
            onOpenStatusReport = onOpenStatusReport,
            onFinished = onBack,
        )
        SettingsDetail.StatusReport -> StatusReportPage(prefs, onBack)
        SettingsDetail.About -> AboutInfoPage(
            isCheckingUpdate = isCheckingUpdate,
            onCheckUpdate = onCheckUpdate,
            onOpenReferences = onOpenReferences,
            onBack = onBack,
        )
        SettingsDetail.DefaultConfig -> DefaultConfigPage(prefs, onBack)
        SettingsDetail.AiConfig -> AiConfigPage(prefs, onBack)
        SettingsDetail.ToastApps -> ToastAppsPage(
            prefs = prefs,
            isActive = isActive,
            onOpenToastSettings = onOpenToastApp,
            onOpenBatchToastSettings = onOpenBatchToast,
            onBack = onBack,
            listState = toastAppsListState,
        )
        SettingsDetail.Preset -> PresetConfigPage(prefs, onBack)
        SettingsDetail.General -> GeneralSettingsPage(
            prefs = prefs,
            onBack = onBack,
        )
        SettingsDetail.DebugTools -> DebugToolsPage(prefs, onBack)
        SettingsDetail.References -> ReferencesPage(prefs, onBack)
        else -> Unit
    }
}

@Composable
private fun ExtensionSubDetailPage(
    detail: ExtensionSettingsDetail?,
    prefs: FlutterPrefsRepository,
    onBack: () -> Unit,
) {
    when (detail) {
        ExtensionSettingsDetail.Bluetooth -> BluetoothIslandPage(prefs, onBack)
        ExtensionSettingsDetail.HeartRate -> HeartRateIslandPage(prefs, onBack)
        ExtensionSettingsDetail.Charge -> ChargeIslandPage(prefs, onBack)
        ExtensionSettingsDetail.Hotspot -> HotspotIslandPage(prefs, onBack)
        ExtensionSettingsDetail.FaceUnlock -> FaceUnlockIslandPage(prefs, onBack)
        ExtensionSettingsDetail.LockscreenNegativePage -> LockscreenNegativePage(prefs, onBack)
        ExtensionSettingsDetail.MusicIslandSpectrum -> MusicIslandSpectrumPage(prefs, onBack)
        ExtensionSettingsDetail.PrivacyIsland -> PrivacyIslandPage(prefs, onBack)
        ExtensionSettingsDetail.ScreenRecorder -> ScreenRecorderHookPage(prefs, onBack)
        null -> Unit
    }
}

private const val PREF_CHECK_UPDATE_ON_LAUNCH = "pref_check_update_on_launch"
private const val BOTTOM_BAR_ENTER_DURATION = 300
private const val BOTTOM_BAR_MAX_FONT_SCALE = 1.15f
