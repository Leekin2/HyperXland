package io.github.leekin2.xhyperisland.compose.page.onboarding

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.leekin2.xhyperisland.R
import io.github.leekin2.xhyperisland.compose.component.AppActionButton
import io.github.leekin2.xhyperisland.compose.component.AppActionTextButton
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.AppDialog
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.WallpaperCardHost
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.data.InstalledAppsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.IslandLook
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.IslandLookPreview
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.look
import io.github.leekin2.xhyperisland.compose.service.OnboardingService
import io.github.leekin2.xhyperisland.compose.service.OnboardingStatus
import io.github.leekin2.xhyperisland.compose.service.TestNotificationService
import io.github.leekin2.xhyperisland.compose.theme.isDarkTheme
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys
import io.github.leekin2.xhyperisland.core.data.PopularApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class TryIslandState { Idle, Sending, Sent, Failed }

@Composable
internal fun OnboardingPage(
    prefs: FlutterPrefsRepository,
    showCloseButton: Boolean,
    fromSettings: Boolean = false,
    startInRecommended: Boolean = false,
    onOpenStatusReport: (() -> Unit)? = null,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val service = remember(context, prefs) { OnboardingService(context, prefs) }
    val appsRepository = remember(context) { InstalledAppsRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var currentStepName by rememberSaveable(startInRecommended) {
        mutableStateOf(
            if (startInRecommended) OnboardingStepKind.Recommended.name
            else OnboardingStepKind.Welcome.name,
        )
    }
    var selectedModeName by rememberSaveable(startInRecommended) {
        mutableStateOf(
            if (startInRecommended) OnboardingMode.Recommended.name
            else OnboardingMode.Recommended.name,
        )
    }
    var pendingModeName by rememberSaveable { mutableStateOf<String?>(null) }

    val currentStep = remember(currentStepName) {
        OnboardingStepKind.entries.firstOrNull { it.name == currentStepName } ?: OnboardingStepKind.Welcome
    }
    val selectedMode = remember(selectedModeName) {
        OnboardingMode.entries.firstOrNull { it.name == selectedModeName } ?: OnboardingMode.Recommended
    }

    var status by remember { mutableStateOf<OnboardingStatus?>(null) }
    var checking by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }
    var showOverwriteConfirm by remember { mutableStateOf(false) }

    var popularApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var chatApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var smsApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var loadingApps by remember { mutableStateOf(false) }

    // Draft choices for Recommended setup; nothing is written until the user confirms Apply.
    var chatSelectionInitialized by rememberSaveable { mutableStateOf(false) }
    var selectedChatCsv by rememberSaveable { mutableStateOf("") }
    var selectedSmsCsv by rememberSaveable { mutableStateOf("") }
    var keepUntilReadDraft by rememberSaveable { mutableStateOf(false) }
    var useSoftGlassDraft by rememberSaveable {
        mutableStateOf(if (fromSettings) prefs.look(context) == IslandLook.SOFT_GLASS else false)
    }
    var tryState by rememberSaveable { mutableStateOf(TryIslandState.Idle.name) }
    val currentTryState = remember(tryState) {
        TryIslandState.entries.firstOrNull { it.name == tryState } ?: TryIslandState.Idle
    }

    var prefsRevision by remember { mutableIntStateOf(0) }
    val islandReply = rememberBooleanPreference(prefs, CorePrefKeys.PREF_ISLAND_REPLY, false)
    val copyCode = rememberBooleanPreference(prefs, CorePrefKeys.PREF_COPY_CODE, false)

    val selectedChatPackages = remember(selectedChatCsv) { decodePackageSet(selectedChatCsv) }
    val selectedSmsPackages = remember(selectedSmsCsv) { decodePackageSet(selectedSmsCsv) }

    DisposableEffect(prefs) {
        val removeListener = prefs.addChangeListener { key ->
            if (key == KEY_WHITELIST) prefsRevision++
        }
        onDispose(removeListener)
    }
    val enabledPackages = remember(prefsRevision) { prefs.enabledPackages() }

    fun loadInstalledLists() {
        if (loadingApps) return
        loadingApps = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val all = appsRepository.load(forceRefresh = true)
                    val byPackage = all.associateBy { it.packageName }
                    val defaultSms = RecommendedSetup.defaultSmsPackage(context)
                    Triple(
                        PopularApps.installed(byPackage.keys).mapNotNull { byPackage[it] },
                        RecommendedSetup.installedChatPackages(byPackage.keys).mapNotNull { byPackage[it] },
                        RecommendedSetup.installedSmsPackages(byPackage.keys, defaultSms)
                            .mapNotNull { byPackage[it] },
                    )
                }.getOrDefault(Triple(emptyList(), emptyList(), emptyList()))
            }
            popularApps = loaded.first
            chatApps = loaded.second
            smsApps = loaded.third
            if (!chatSelectionInitialized) {
                selectedChatCsv = encodePackageSet(loaded.second.map { it.packageName })
                if (fromSettings) {
                    val alreadyEnabled = prefs.enabledPackages()
                    selectedSmsCsv = encodePackageSet(
                        loaded.third.map { it.packageName }.filter { it in alreadyEnabled },
                    )
                }
                chatSelectionInitialized = true
            }
            loadingApps = false
        }
    }

    fun checkEnvironment(onResult: ((OnboardingStatus) -> Unit)? = null) {
        if (checking) return
        checking = true
        scope.launch {
            val result = service.checkStatus()
            status = result
            checking = false
            if (result.appListGranted && (popularApps == null || chatApps == null)) {
                loadInstalledLists()
            }
            val pendingMode = pendingModeName?.let { name ->
                OnboardingMode.entries.firstOrNull { it.name == name }
            }
            if (pendingMode != null && currentStep == OnboardingStepKind.Welcome) {
                pendingModeName = null
                selectedModeName = pendingMode.name
                nextOnboardingStep(OnboardingStepKind.Welcome, result, pendingMode)?.let {
                    currentStepName = it.name
                }
            }
            onResult?.invoke(result)
        }
    }

    fun buildRecommendedPlan(): RecommendedSetupPlan = RecommendedSetupPlan(
        selectedChatPackages = selectedChatPackages,
        availableChatPackages = chatApps.orEmpty().mapTo(LinkedHashSet()) { it.packageName },
        selectedSmsPackages = selectedSmsPackages,
        availableSmsPackages = smsApps.orEmpty().mapTo(LinkedHashSet()) { it.packageName },
        keepUntilRead = keepUntilReadDraft,
        useSoftGlass = useSoftGlassDraft,
    )

    fun commitRecommendedAndAdvance() {
        RecommendedSetup.apply(context, prefs, buildRecommendedPlan())
        prefsRevision++
        tryState = TryIslandState.Idle.name
        currentStepName = OnboardingStepKind.Ready.name
    }

    fun finish() {
        if (!fromSettings) {
            prefs.putBoolean(KEY_ONBOARDING_COMPLETED, true)
            prefs.remove(KEY_ONBOARDING_IN_PROGRESS)
        }
        onFinished()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        checkEnvironment { result ->
            if (result.appListGranted) loadInstalledLists()
        }
    }

    LaunchedEffect(Unit) {
        if (!fromSettings) {
            prefs.putBoolean(KEY_ONBOARDING_IN_PROGRESS, true)
        }
        checkEnvironment()
    }

    LifecycleResumeEffect(service) {
        val known = status
        if (known != null && !checking && !(known.lsposedActive && known.moduleStarted)) {
            scope.launch { status = service.recheckModule(known) }
        }
        onPauseOrDispose {}
    }

    LaunchedEffect(currentStep) {
        if ((currentStep == OnboardingStepKind.Apps || currentStep == OnboardingStepKind.Recommended) &&
            status?.appListGranted != false &&
            (popularApps == null || chatApps == null)
        ) {
            loadInstalledLists()
        }
    }

    val steps = remember(status, currentStep, selectedMode, startInRecommended) {
        if (startInRecommended) {
            listOf(OnboardingStepKind.Recommended, OnboardingStepKind.Ready)
        } else {
            val base = onboardingSteps(status, selectedMode)
            if (currentStep in base) base else listOf(
                OnboardingStepKind.Welcome,
                OnboardingStepKind.Requirements,
                if (selectedMode == OnboardingMode.Recommended) OnboardingStepKind.Recommended else OnboardingStepKind.Apps,
                OnboardingStepKind.Ready,
            )
        }
    }
    val missingRequirements = remember(status) {
        status?.let(::missingOnboardingRequirements).orEmpty()
    }
    val previousStep = remember(currentStep, status, selectedMode, startInRecommended) {
        if (startInRecommended && currentStep == OnboardingStepKind.Recommended) {
            null
        } else {
            previousOnboardingStep(currentStep, status, selectedMode)
        }
    }

    BackHandler(enabled = previousStep != null) {
        previousStep?.let { currentStepName = it.name }
    }

    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
    ) { scaffoldPadding ->
        WallpaperCardHost(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(bottom = scaffoldPadding.calculateBottomPadding()),
            ) {
                OnboardingHeader(
                    steps = steps,
                    currentStep = currentStep,
                    showCloseButton = showCloseButton,
                    onClose = ::finish,
                )
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    val contentMaxWidth = if (maxWidth >= 600.dp) {
                        minOf(maxWidth * 0.68f, 520.dp)
                    } else {
                        maxWidth
                    }
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedContent(
                            targetState = currentStep,
                            transitionSpec = {
                                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                            },
                            label = "onboarding_step",
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) { step ->
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .width(contentMaxWidth),
                                ) {
                                    when (step) {
                                        OnboardingStepKind.Welcome -> WelcomeStep()
                                        OnboardingStepKind.Requirements -> RequirementsStep(
                                            status = status,
                                            missing = missingRequirements,
                                            checking = checking,
                                            onAction = { action ->
                                                when (action) {
                                                    OnboardingRequirementAction.RequestRoot -> checkEnvironment()
                                                    OnboardingRequirementAction.RequestAppListPermission -> {
                                                        permissionLauncher.launch(OnboardingService.APP_LIST_PERMISSION)
                                                    }
                                                    OnboardingRequirementAction.RestartSystemUi -> {
                                                        showRestartDialog = true
                                                    }
                                                }
                                            },
                                        )
                                        OnboardingStepKind.Recommended -> RecommendedSetupStep(
                                            appsRepository = appsRepository,
                                            loading = loadingApps || (chatApps == null && status?.appListGranted != false),
                                            chatApps = chatApps.orEmpty(),
                                            smsApps = smsApps.orEmpty(),
                                            appListGranted = status?.appListGranted != false,
                                            selectedChatPackages = selectedChatPackages,
                                            selectedSmsPackages = selectedSmsPackages,
                                            keepUntilRead = keepUntilReadDraft,
                                            useSoftGlass = useSoftGlassDraft,
                                            onGrantPermission = {
                                                permissionLauncher.launch(OnboardingService.APP_LIST_PERMISSION)
                                            },
                                            onToggleChatApp = { pkg, checked ->
                                                val next = selectedChatPackages.toMutableSet()
                                                if (checked) next += pkg else next -= pkg
                                                selectedChatCsv = encodePackageSet(next)
                                            },
                                            onToggleSmsApp = { pkg, checked ->
                                                val next = selectedSmsPackages.toMutableSet()
                                                if (checked) next += pkg else next -= pkg
                                                selectedSmsCsv = encodePackageSet(next)
                                            },
                                            onToggleKeepUntilRead = { keepUntilReadDraft = it },
                                            onChooseSoftGlass = { useSoftGlassDraft = it },
                                        )
                                        OnboardingStepKind.Apps -> AppsStep(
                                            appsRepository = appsRepository,
                                            loading = loadingApps || (popularApps == null && status?.appListGranted != false),
                                            apps = popularApps.orEmpty(),
                                            appListGranted = status?.appListGranted != false,
                                            enabledPackages = enabledPackages,
                                            onGrantPermission = {
                                                permissionLauncher.launch(OnboardingService.APP_LIST_PERMISSION)
                                            },
                                            onToggleApp = { packageName, enabled ->
                                                prefs.setAppEnabled(packageName, enabled)
                                                prefsRevision++
                                            },
                                        )
                                        OnboardingStepKind.Ready -> ReadyStep(
                                            isRecommendedMode = selectedMode == OnboardingMode.Recommended,
                                            islandReplyEnabled = islandReply.value,
                                            onToggleIslandReply = { enabled ->
                                                islandReply.value = enabled
                                                prefs.putBoolean(CorePrefKeys.PREF_ISLAND_REPLY, enabled)
                                            },
                                            copyCodeEnabled = copyCode.value,
                                            onToggleCopyCode = { enabled ->
                                                copyCode.value = enabled
                                                prefs.putBoolean(CorePrefKeys.PREF_COPY_CODE, enabled)
                                            },
                                            tryState = currentTryState,
                                            onTryIsland = {
                                                tryState = TryIslandState.Sending.name
                                                TestNotificationService.sendDefault(context) { ok ->
                                                    scope.launch(Dispatchers.Main) {
                                                        tryState = if (ok) TryIslandState.Sent.name else TryIslandState.Failed.name
                                                    }
                                                }
                                            },
                                            onOpenStatusReport = onOpenStatusReport,
                                        )
                                    }
                                }
                            }
                        }
                        OnboardingControls(
                            step = currentStep,
                            contentMaxWidth = contentMaxWidth,
                            checking = checking,
                            pendingStart = pendingModeName != null,
                            hasMissingRequirements = missingRequirements.isNotEmpty(),
                            hasPrevious = previousStep != null,
                            onChooseMode = { mode ->
                                selectedModeName = mode.name
                                val currentStatus = status
                                if (currentStatus != null) {
                                    nextOnboardingStep(OnboardingStepKind.Welcome, currentStatus, mode)?.let {
                                        currentStepName = it.name
                                    }
                                } else {
                                    pendingModeName = mode.name
                                    checkEnvironment()
                                }
                            },
                            onPrevious = { previousStep?.let { currentStepName = it.name } },
                            onRetry = { checkEnvironment() },
                            onNext = {
                                when (currentStep) {
                                    OnboardingStepKind.Recommended -> {
                                        if (fromSettings && RecommendedSetup.wouldChangeSettings(
                                                context,
                                                prefs,
                                                buildRecommendedPlan(),
                                            )
                                        ) {
                                            showOverwriteConfirm = true
                                        } else {
                                            commitRecommendedAndAdvance()
                                        }
                                    }
                                    OnboardingStepKind.Ready -> finish()
                                    else -> {
                                        nextOnboardingStep(currentStep, status, selectedMode)?.let {
                                            currentStepName = it.name
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    RestartScopeDialog(
        show = showRestartDialog,
        onDismiss = {
            showRestartDialog = false
            checkEnvironment()
        },
        allowedPackages = setOf(SYSTEM_UI_PACKAGE),
        preselectedPackages = setOf(SYSTEM_UI_PACKAGE),
    )

    AppDialog(
        show = showOverwriteConfirm,
        title = stringResource(R.string.onboarding_recommended_title),
        onDismissRequest = { showOverwriteConfirm = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = stringResource(R.string.onboarding_overwrite_confirm),
                style = MiuixTheme.textStyles.body2,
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
                    onClick = { showOverwriteConfirm = false },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                AppActionButton(
                    onClick = {
                        showOverwriteConfirm = false
                        commitRecommendedAndAdvance()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(stringResource(R.string.onboarding_apply_action))
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeader(
    steps: List<OnboardingStepKind>,
    currentStep: OnboardingStepKind,
    showCloseButton: Boolean,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (currentStep != OnboardingStepKind.Welcome) {
            OnboardingStepIndicator(
                steps = steps,
                currentStep = currentStep,
            )
        }
        Spacer(Modifier.weight(1f))
        if (showCloseButton) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Close1.imageVector,
                    contentDescription = stringResource(R.string.onboarding_close),
                )
            }
        }
    }
}

@Composable
private fun OnboardingStepIndicator(
    steps: List<OnboardingStepKind>,
    currentStep: OnboardingStepKind,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEach { step ->
            val selected = step == currentStep
            Box(
                modifier = Modifier
                    .width(if (selected) 20.dp else 6.dp)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.25f)
                        },
                    ),
            )
        }
    }
}

@Composable
private fun WelcomeStep() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher),
            contentDescription = null,
            modifier = Modifier
                .size(104.dp)
                .clip(RoundedCornerShape(26.dp)),
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.app_name),
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_tagline),
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
    }
}

@Composable
private fun RecommendedSetupStep(
    appsRepository: InstalledAppsRepository,
    loading: Boolean,
    chatApps: List<InstalledApp>,
    smsApps: List<InstalledApp>,
    appListGranted: Boolean,
    selectedChatPackages: Set<String>,
    selectedSmsPackages: Set<String>,
    keepUntilRead: Boolean,
    useSoftGlass: Boolean,
    onGrantPermission: () -> Unit,
    onToggleChatApp: (String, Boolean) -> Unit,
    onToggleSmsApp: (String, Boolean) -> Unit,
    onToggleKeepUntilRead: (Boolean) -> Unit,
    onChooseSoftGlass: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StepTitleBlock(
            title = stringResource(R.string.onboarding_recommended_title),
            subtitle = stringResource(R.string.onboarding_recommended_subtitle),
        )

        // Summary of what Recommended setup turns on + separate "Keep until read" toggle.
        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_recommended_includes_title),
                    fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.onboarding_recommended_includes_summary),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 0.5.dp,
                color = MiuixTheme.colorScheme.dividerLine,
            )
            PreferenceSwitch(
                title = stringResource(R.string.keep_until_read),
                summary = stringResource(R.string.keep_until_read_summary),
                icon = null,
                checked = keepUntilRead,
                onCheckedChange = onToggleKeepUntilRead,
            )
        }

        // Optional starter look choice with live preview.
        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.look_title),
                    fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
                IslandLookPreview(
                    look = if (useSoftGlass) IslandLook.SOFT_GLASS else IslandLook.HYPEROS,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LookChoiceChip(
                        title = stringResource(R.string.look_plain),
                        subtitle = stringResource(R.string.look_plain_short),
                        selected = !useSoftGlass,
                        onClick = { onChooseSoftGlass(false) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    LookChoiceChip(
                        title = stringResource(R.string.look_soft_glass),
                        subtitle = stringResource(R.string.look_soft_glass_credit),
                        selected = useSoftGlass,
                        onClick = { onChooseSoftGlass(true) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        // Installed known chat apps (pre-selected in draft, user can uncheck any).
        when {
            loading -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(size = 24.dp)
            }
            !appListGranted && chatApps.isEmpty() -> AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_app_list_failed),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    AppActionButton(
                        onClick = onGrantPermission,
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(stringResource(R.string.onboarding_action_grant_permission))
                    }
                }
            }
            chatApps.isEmpty() -> AppCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.onboarding_recommended_no_chat_apps),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
            else -> AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.onboarding_recommended_chat_apps_title),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 4.dp),
                    )
                    chatApps.forEachIndexed { index, app ->
                        val checked = app.packageName in selectedChatPackages
                        OnboardingAppToggleRow(
                            app = app,
                            appsRepository = appsRepository,
                            checked = checked,
                            onCheckedChange = { onToggleChatApp(app.packageName, it) },
                        )
                        if (index < chatApps.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = MiuixTheme.colorScheme.dividerLine,
                            )
                        }
                    }
                }
            }
        }

        // Single-line SMS note + optional SMS app toggle (unchecked by default).
        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.onboarding_sms_code_note),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
                if (smsApps.isNotEmpty()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MiuixTheme.colorScheme.dividerLine,
                    )
                    smsApps.forEachIndexed { index, app ->
                        val checked = app.packageName in selectedSmsPackages
                        OnboardingAppToggleRow(
                            app = app,
                            appsRepository = appsRepository,
                            checked = checked,
                            onCheckedChange = { onToggleSmsApp(app.packageName, it) },
                        )
                        if (index < smsApps.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = MiuixTheme.colorScheme.dividerLine,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun LookChoiceChip(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (selected) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.dividerLine
    }
    val bgColor = if (selected) {
        MiuixTheme.colorScheme.primary.copy(alpha = 0.10f)
    } else {
        Color.Transparent
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(width = if (selected) 1.5.dp else 0.75.dp, color = borderColor, shape = shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = MiuixTheme.colorScheme.onBackground,
            maxLines = 2,
            softWrap = true,
        )
        Text(
            text = subtitle,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            softWrap = true,
        )
    }
}

@Composable
private fun OnboardingAppToggleRow(
    app: InstalledApp,
    appsRepository: InstalledAppsRepository,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val icon by produceState<ImageBitmap?>(
        initialValue = appsRepository.cachedIcon(app.packageName),
        key1 = app.packageName,
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { appsRepository.loadIcon(app.packageName) }
        }
    }
    BasicComponent(
        startAction = {
            Box(
                modifier = Modifier
                    .padding(end = 14.dp)
                    .size(36.dp),
                contentAlignment = Alignment.Center,
            ) {
                icon?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        },
        endActions = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        },
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        onClick = { onCheckedChange(!checked) },
    ) {
        Text(
            text = app.appName,
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RequirementsStep(
    status: OnboardingStatus?,
    missing: List<OnboardingRequirement>,
    checking: Boolean,
    onAction: (OnboardingRequirementAction) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StepTitleBlock(
            title = stringResource(R.string.onboarding_requirements_title),
            subtitle = stringResource(R.string.onboarding_requirements_subtitle),
        )
        Spacer(Modifier.height(4.dp))
        if (missing.isEmpty()) {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Ok.imageVector,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.onboarding_requirements_ready),
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onBackground,
                    )
                }
            }
        } else {
            missing.forEach { requirement ->
                RequirementCard(
                    requirement = requirement,
                    checking = checking,
                    onAction = onAction,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun RequirementCard(
    requirement: OnboardingRequirement,
    checking: Boolean,
    onAction: (OnboardingRequirementAction) -> Unit,
) {
    val title = when (requirement.kind) {
        OnboardingRequirementKind.LsposedInactive -> stringResource(R.string.onboarding_lsposed)
        OnboardingRequirementKind.ModuleNotStarted -> stringResource(R.string.module_not_started)
        OnboardingRequirementKind.RootMissing -> stringResource(R.string.onboarding_root)
        OnboardingRequirementKind.AppListPermissionMissing -> stringResource(R.string.onboarding_app_list)
        OnboardingRequirementKind.UnsupportedSystem -> stringResource(R.string.onboarding_protocol)
        OnboardingRequirementKind.UnsupportedAndroid -> stringResource(R.string.onboarding_android)
    }
    val description = when (requirement.kind) {
        OnboardingRequirementKind.LsposedInactive -> stringResource(R.string.onboarding_lsposed_failed)
        OnboardingRequirementKind.ModuleNotStarted -> stringResource(R.string.module_not_started_summary)
        OnboardingRequirementKind.RootMissing -> stringResource(R.string.onboarding_root_failed)
        OnboardingRequirementKind.AppListPermissionMissing -> stringResource(R.string.onboarding_app_list_failed)
        OnboardingRequirementKind.UnsupportedSystem -> stringResource(R.string.system_not_supported_summary)
        OnboardingRequirementKind.UnsupportedAndroid -> stringResource(R.string.onboarding_android_failed, Build.VERSION.RELEASE)
    }
    val actionLabel = when (requirement.action) {
        OnboardingRequirementAction.RequestRoot -> stringResource(R.string.onboarding_action_request_root)
        OnboardingRequirementAction.RequestAppListPermission -> stringResource(R.string.onboarding_action_grant_permission)
        OnboardingRequirementAction.RestartSystemUi -> stringResource(R.string.home_restart_action)
        null -> null
    }
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
            )
            Text(
                text = description,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (requirement.action != null && actionLabel != null) {
                Spacer(Modifier.height(4.dp))
                AppActionButton(
                    onClick = { onAction(requirement.action) },
                    enabled = !checking,
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun AppsStep(
    appsRepository: InstalledAppsRepository,
    loading: Boolean,
    apps: List<InstalledApp>,
    appListGranted: Boolean,
    enabledPackages: Set<String>,
    onGrantPermission: () -> Unit,
    onToggleApp: (String, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StepTitleBlock(
            title = stringResource(R.string.onboarding_apps_title),
            subtitle = stringResource(R.string.onboarding_apps_subtitle),
        )
        Spacer(Modifier.height(4.dp))
        when {
            loading -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(size = 28.dp)
            }
            apps.isEmpty() && !appListGranted -> AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_app_list_failed),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    AppActionButton(
                        onClick = onGrantPermission,
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(stringResource(R.string.onboarding_action_grant_permission))
                    }
                }
            }
            apps.isEmpty() -> AppCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.onboarding_apps_empty),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                )
            }
            else -> AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    apps.forEachIndexed { index, app ->
                        val enabled = app.packageName in enabledPackages
                        OnboardingAppToggleRow(
                            app = app,
                            appsRepository = appsRepository,
                            checked = enabled,
                            onCheckedChange = { onToggleApp(app.packageName, it) },
                        )
                        if (index < apps.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 66.dp, end = 16.dp),
                                thickness = 0.5.dp,
                                color = MiuixTheme.colorScheme.dividerLine,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ReadyStep(
    isRecommendedMode: Boolean,
    islandReplyEnabled: Boolean,
    onToggleIslandReply: (Boolean) -> Unit,
    copyCodeEnabled: Boolean,
    onToggleCopyCode: (Boolean) -> Unit,
    tryState: TryIslandState,
    onTryIsland: () -> Unit,
    onOpenStatusReport: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .size(52.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.Ok.imageVector,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        }
        StepTitleBlock(
            title = stringResource(R.string.onboarding_finish_title),
            subtitle = stringResource(R.string.onboarding_finish_subtitle),
        )
        Spacer(Modifier.height(4.dp))
        if (!isRecommendedMode) {
            AppCard(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitch(
                    title = stringResource(R.string.island_reply),
                    summary = stringResource(R.string.home_reply_summary),
                    icon = null,
                    checked = islandReplyEnabled,
                    onCheckedChange = onToggleIslandReply,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = MiuixTheme.colorScheme.dividerLine,
                )
                PreferenceSwitch(
                    title = stringResource(R.string.home_copy_code_title),
                    summary = stringResource(R.string.home_copy_code_summary),
                    icon = null,
                    checked = copyCodeEnabled,
                    onCheckedChange = onToggleCopyCode,
                )
            }
        }
        AppCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.onboarding_try_title),
                    fontSize = MiuixTheme.textStyles.headline1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onBackground,
                )
                Text(
                    text = when (tryState) {
                        TryIslandState.Sent -> stringResource(R.string.onboarding_try_sent)
                        TryIslandState.Failed -> stringResource(R.string.onboarding_try_failed)
                        else -> stringResource(R.string.onboarding_try_summary)
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppActionButton(
                        onClick = onTryIsland,
                        enabled = tryState != TryIslandState.Sending,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        colors = if (tryState == TryIslandState.Failed) {
                            ButtonDefaults.buttonColors()
                        } else {
                            ButtonDefaults.buttonColorsPrimary()
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_try_action),
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (onOpenStatusReport != null &&
                        (tryState == TryIslandState.Failed || tryState == TryIslandState.Sent)
                    ) {
                        AppActionButton(
                            onClick = onOpenStatusReport,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            colors = if (tryState == TryIslandState.Failed) {
                                ButtonDefaults.buttonColorsPrimary()
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.status_report),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun StepTitleBlock(
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MiuixTheme.textStyles.title2,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onBackground,
        )
        Text(
            text = subtitle,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun OnboardingControls(
    step: OnboardingStepKind,
    contentMaxWidth: Dp,
    checking: Boolean,
    pendingStart: Boolean,
    hasMissingRequirements: Boolean,
    hasPrevious: Boolean,
    onChooseMode: (OnboardingMode) -> Unit,
    onPrevious: () -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        when (step) {
            OnboardingStepKind.Welcome -> {
                Column(
                    modifier = Modifier
                        .width(contentMaxWidth)
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppActionButton(
                        onClick = { onChooseMode(OnboardingMode.Recommended) },
                        enabled = !pendingStart,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_recommended_action),
                            textAlign = TextAlign.Center,
                        )
                    }
                    AppActionButton(
                        onClick = { onChooseMode(OnboardingMode.Manual) },
                        enabled = !pendingStart,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_manual_action),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            OnboardingStepKind.Requirements -> {
                Row(
                    modifier = Modifier
                        .width(contentMaxWidth)
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppActionButton(
                        onClick = onRetry,
                        enabled = !checking,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Text(
                            text = stringResource(R.string.retry),
                            textAlign = TextAlign.Center,
                        )
                    }
                    AppActionButton(
                        onClick = onNext,
                        enabled = !checking,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = stringResource(
                                if (hasMissingRequirements) R.string.onboarding_continue_anyway
                                else R.string.onboarding_continue,
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            OnboardingStepKind.Recommended, OnboardingStepKind.Apps, OnboardingStepKind.Ready -> {
                Row(
                    modifier = Modifier
                        .width(contentMaxWidth)
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (hasPrevious) {
                        AppActionButton(
                            onClick = onPrevious,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            Text(
                                text = stringResource(R.string.onboarding_previous),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    AppActionButton(
                        onClick = onNext,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = stringResource(
                                when (step) {
                                    OnboardingStepKind.Recommended -> R.string.onboarding_apply_action
                                    OnboardingStepKind.Ready -> R.string.onboarding_finish_action
                                    else -> R.string.onboarding_next
                                },
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private fun decodePackageSet(csv: String): Set<String> =
    csv.split(',').map(String::trim).filter(String::isNotEmpty).toCollection(LinkedHashSet())

private fun encodePackageSet(packages: Collection<String>): String =
    packages.asSequence().map(String::trim).filter(String::isNotEmpty).distinct().joinToString(",")

private const val KEY_WHITELIST = "pref_generic_whitelist"
private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
