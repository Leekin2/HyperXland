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
import io.github.leekin2.xhyperisland.compose.component.AppCard
import io.github.leekin2.xhyperisland.compose.component.PreferenceSwitch
import io.github.leekin2.xhyperisland.compose.component.RestartScopeDialog
import io.github.leekin2.xhyperisland.compose.component.WallpaperCardHost
import io.github.leekin2.xhyperisland.compose.component.imageVector
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.data.InstalledApp
import io.github.leekin2.xhyperisland.compose.data.InstalledAppsRepository
import io.github.leekin2.xhyperisland.compose.data.rememberBooleanPreference
import io.github.leekin2.xhyperisland.compose.service.OnboardingService
import io.github.leekin2.xhyperisland.compose.service.OnboardingStatus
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

@Composable
internal fun OnboardingPage(
    prefs: FlutterPrefsRepository,
    showCloseButton: Boolean,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val service = remember(context, prefs) { OnboardingService(context, prefs) }
    val appsRepository = remember(context) { InstalledAppsRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var currentStep by remember { mutableStateOf(OnboardingStepKind.Welcome) }
    var status by remember { mutableStateOf<OnboardingStatus?>(null) }
    var checking by remember { mutableStateOf(false) }
    var pendingStart by remember { mutableStateOf(false) }
    var showRestartDialog by remember { mutableStateOf(false) }
    var popularApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var loadingApps by remember { mutableStateOf(false) }
    var prefsRevision by remember { mutableIntStateOf(0) }
    val islandReply = rememberBooleanPreference(prefs, CorePrefKeys.PREF_ISLAND_REPLY, false)
    val copyCode = rememberBooleanPreference(prefs, CorePrefKeys.PREF_COPY_CODE, false)

    DisposableEffect(prefs) {
        val removeListener = prefs.addChangeListener { key ->
            if (key == KEY_WHITELIST) prefsRevision++
        }
        onDispose(removeListener)
    }
    val enabledPackages = remember(prefsRevision) { prefs.enabledPackages() }

    fun loadPopularApps() {
        if (loadingApps) return
        loadingApps = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val byPackage = appsRepository.load(forceRefresh = true).associateBy { it.packageName }
                    PopularApps.installed(byPackage.keys).mapNotNull { byPackage[it] }
                }.getOrDefault(emptyList())
            }
            popularApps = loaded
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
            if (result.appListGranted && popularApps == null) {
                loadPopularApps()
            }
            if (pendingStart && currentStep == OnboardingStepKind.Welcome) {
                pendingStart = false
                nextOnboardingStep(OnboardingStepKind.Welcome, result)?.let { currentStep = it }
            }
            onResult?.invoke(result)
        }
    }

    fun finish() {
        prefs.putBoolean(KEY_ONBOARDING_COMPLETED, true)
        onFinished()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        checkEnvironment { result ->
            if (result.appListGranted) loadPopularApps()
        }
    }

    LaunchedEffect(Unit) {
        checkEnvironment()
    }

    // Back from the lock screen after a restart, or from LSPosed.
    LifecycleResumeEffect(service) {
        val known = status
        if (known != null && !checking && !(known.lsposedActive && known.moduleStarted)) {
            scope.launch { status = service.recheckModule(known) }
        }
        onPauseOrDispose {}
    }

    LaunchedEffect(currentStep) {
        if (currentStep == OnboardingStepKind.Apps && status?.appListGranted != false && popularApps == null) {
            loadPopularApps()
        }
    }

    val steps = remember(status, currentStep) {
        val base = onboardingSteps(status)
        if (currentStep in base) base else listOf(
            OnboardingStepKind.Welcome,
            OnboardingStepKind.Requirements,
            OnboardingStepKind.Apps,
            OnboardingStepKind.Ready,
        )
    }
    val missingRequirements = remember(status) {
        status?.let(::missingOnboardingRequirements).orEmpty()
    }
    val previousStep = previousOnboardingStep(currentStep, status)

    BackHandler(enabled = previousStep != null) {
        previousStep?.let { currentStep = it }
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
                                        )
                                    }
                                }
                            }
                        }
                        OnboardingControls(
                            step = currentStep,
                            contentMaxWidth = contentMaxWidth,
                            checking = checking,
                            pendingStart = pendingStart,
                            hasMissingRequirements = missingRequirements.isNotEmpty(),
                            onPrevious = { previousStep?.let { currentStep = it } },
                            onRetry = { checkEnvironment() },
                            onNext = {
                                when (currentStep) {
                                    OnboardingStepKind.Welcome -> {
                                        val currentStatus = status
                                        if (currentStatus != null) {
                                            nextOnboardingStep(OnboardingStepKind.Welcome, currentStatus)?.let {
                                                currentStep = it
                                            }
                                        } else {
                                            pendingStart = true
                                            checkEnvironment()
                                        }
                                    }
                                    OnboardingStepKind.Ready -> finish()
                                    else -> {
                                        nextOnboardingStep(currentStep, status)?.let { currentStep = it }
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
        val iconShape = RoundedCornerShape(26.dp)
        val isDark = isDarkTheme()
        Image(
            painter = painterResource(R.drawable.ic_launcher),
            contentDescription = null,
            modifier = Modifier
                .size(104.dp)
                .clip(iconShape)
                .then(
                    if (isDark) Modifier.border(0.75.dp, Color.White.copy(alpha = 0.14f), iconShape)
                    else Modifier,
                ),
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
                                    checked = enabled,
                                    onCheckedChange = { onToggleApp(app.packageName, it) },
                                )
                            },
                            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            onClick = { onToggleApp(app.packageName, !enabled) },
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
    islandReplyEnabled: Boolean,
    onToggleIslandReply: (Boolean) -> Unit,
    copyCodeEnabled: Boolean,
    onToggleCopyCode: (Boolean) -> Unit,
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
    onPrevious: () -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            modifier = Modifier
                .width(contentMaxWidth)
                .padding(horizontal = 24.dp, vertical = 18.dp)
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (step) {
                OnboardingStepKind.Welcome -> {
                    AppActionButton(
                        onClick = onNext,
                        enabled = !pendingStart,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = stringResource(R.string.onboarding_done),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                OnboardingStepKind.Requirements -> {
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
                OnboardingStepKind.Apps, OnboardingStepKind.Ready -> {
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
                    AppActionButton(
                        onClick = onNext,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(
                            text = stringResource(
                                if (step == OnboardingStepKind.Ready) R.string.onboarding_finish_action
                                else R.string.onboarding_next,
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private const val KEY_ONBOARDING_COMPLETED = "pref_onboarding_completed"
private const val KEY_WHITELIST = "pref_generic_whitelist"
private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
