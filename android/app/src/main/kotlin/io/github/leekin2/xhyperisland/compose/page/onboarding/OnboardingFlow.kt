package io.github.leekin2.xhyperisland.compose.page.onboarding

import io.github.leekin2.xhyperisland.compose.service.OnboardingStatus

internal enum class OnboardingStepKind {
    Welcome,
    Requirements,
    Apps,
    Ready,
}

internal enum class OnboardingRequirementKind {
    LsposedInactive,
    ModuleNotStarted,
    RootMissing,
    AppListPermissionMissing,
    UnsupportedSystem,
    UnsupportedAndroid,
}

internal enum class OnboardingRequirementAction {
    RequestRoot,
    RequestAppListPermission,
    RestartSystemUi,
}

internal data class OnboardingRequirement(
    val kind: OnboardingRequirementKind,
    val action: OnboardingRequirementAction? = null,
)

internal const val ONBOARDING_REQUIRED_PROTOCOL = 3
internal const val ONBOARDING_MIN_ANDROID_SDK = 35

internal fun missingOnboardingRequirements(status: OnboardingStatus): List<OnboardingRequirement> = buildList {
    if (!status.lsposedActive) {
        add(
            OnboardingRequirement(
                kind = OnboardingRequirementKind.LsposedInactive,
                action = OnboardingRequirementAction.RestartSystemUi,
            ),
        )
    } else if (!status.moduleStarted) {
        add(
            OnboardingRequirement(
                kind = OnboardingRequirementKind.ModuleNotStarted,
                action = OnboardingRequirementAction.RestartSystemUi,
            ),
        )
    }
    if (!status.rootGranted) {
        add(
            OnboardingRequirement(
                kind = OnboardingRequirementKind.RootMissing,
                action = OnboardingRequirementAction.RequestRoot,
            ),
        )
    }
    if (!status.appListGranted) {
        add(
            OnboardingRequirement(
                kind = OnboardingRequirementKind.AppListPermissionMissing,
                action = OnboardingRequirementAction.RequestAppListPermission,
            ),
        )
    }
    if (status.protocolVersion < ONBOARDING_REQUIRED_PROTOCOL) {
        add(OnboardingRequirement(kind = OnboardingRequirementKind.UnsupportedSystem))
    }
    if (status.androidSdkVersion < ONBOARDING_MIN_ANDROID_SDK) {
        add(OnboardingRequirement(kind = OnboardingRequirementKind.UnsupportedAndroid))
    }
}

internal fun onboardingSteps(status: OnboardingStatus?): List<OnboardingStepKind> {
    val hasMissing = status != null && missingOnboardingRequirements(status).isNotEmpty()
    return if (hasMissing) {
        listOf(
            OnboardingStepKind.Welcome,
            OnboardingStepKind.Requirements,
            OnboardingStepKind.Apps,
            OnboardingStepKind.Ready,
        )
    } else {
        listOf(
            OnboardingStepKind.Welcome,
            OnboardingStepKind.Apps,
            OnboardingStepKind.Ready,
        )
    }
}

internal fun nextOnboardingStep(
    current: OnboardingStepKind,
    status: OnboardingStatus?,
): OnboardingStepKind? = when (current) {
    OnboardingStepKind.Welcome -> {
        val hasMissing = status != null && missingOnboardingRequirements(status).isNotEmpty()
        if (hasMissing) OnboardingStepKind.Requirements else OnboardingStepKind.Apps
    }
    OnboardingStepKind.Requirements -> OnboardingStepKind.Apps
    OnboardingStepKind.Apps -> OnboardingStepKind.Ready
    OnboardingStepKind.Ready -> null
}

internal fun previousOnboardingStep(
    current: OnboardingStepKind,
    status: OnboardingStatus?,
): OnboardingStepKind? = when (current) {
    OnboardingStepKind.Welcome -> null
    OnboardingStepKind.Requirements -> OnboardingStepKind.Welcome
    OnboardingStepKind.Apps -> {
        val hasMissing = status != null && missingOnboardingRequirements(status).isNotEmpty()
        if (hasMissing) OnboardingStepKind.Requirements else OnboardingStepKind.Welcome
    }
    OnboardingStepKind.Ready -> OnboardingStepKind.Apps
}
