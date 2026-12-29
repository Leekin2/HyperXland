package io.github.leekin2.xhyperisland.compose.page.onboarding

import io.github.leekin2.xhyperisland.compose.service.OnboardingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingFlowTest {

    private fun healthyStatus() = OnboardingStatus(
        lsposedActive = true,
        moduleStarted = true,
        rootGranted = true,
        appListGranted = true,
        protocolVersion = ONBOARDING_REQUIRED_PROTOCOL,
        androidSdkVersion = ONBOARDING_MIN_ANDROID_SDK,
    )

    @Test
    fun healthyEnvironmentUsesThreeStepsWithoutRequirements() {
        val status = healthyStatus()
        assertTrue(missingOnboardingRequirements(status).isEmpty())
        assertEquals(
            listOf(OnboardingStepKind.Welcome, OnboardingStepKind.Apps, OnboardingStepKind.Ready),
            onboardingSteps(status),
        )
        assertEquals(OnboardingStepKind.Apps, nextOnboardingStep(OnboardingStepKind.Welcome, status))
        assertEquals(OnboardingStepKind.Ready, nextOnboardingStep(OnboardingStepKind.Apps, status))
        assertNull(nextOnboardingStep(OnboardingStepKind.Ready, status))
        assertEquals(OnboardingStepKind.Welcome, previousOnboardingStep(OnboardingStepKind.Apps, status))
    }

    @Test
    fun unknownStatusDefaultsToThreeSteps() {
        assertEquals(
            listOf(OnboardingStepKind.Welcome, OnboardingStepKind.Apps, OnboardingStepKind.Ready),
            onboardingSteps(null),
        )
    }

    @Test
    fun missingAppListPermissionInsertsRequirementsStepWithAction() {
        val status = healthyStatus().copy(appListGranted = false)
        val missing = missingOnboardingRequirements(status)
        assertEquals(
            listOf(
                OnboardingRequirement(
                    kind = OnboardingRequirementKind.AppListPermissionMissing,
                    action = OnboardingRequirementAction.RequestAppListPermission,
                ),
            ),
            missing,
        )
        assertEquals(
            listOf(
                OnboardingStepKind.Welcome,
                OnboardingStepKind.Requirements,
                OnboardingStepKind.Apps,
                OnboardingStepKind.Ready,
            ),
            onboardingSteps(status),
        )
        assertEquals(OnboardingStepKind.Requirements, nextOnboardingStep(OnboardingStepKind.Welcome, status))
        assertEquals(OnboardingStepKind.Apps, nextOnboardingStep(OnboardingStepKind.Requirements, status))
        assertEquals(OnboardingStepKind.Requirements, previousOnboardingStep(OnboardingStepKind.Apps, status))
    }

    @Test
    fun eachMissingRequirementMapsToExpectedKindAndAction() {
        val broken = OnboardingStatus(
            lsposedActive = false,
            moduleStarted = false,
            rootGranted = false,
            appListGranted = false,
            protocolVersion = 2,
            androidSdkVersion = 34,
        )
        assertEquals(
            listOf(
                OnboardingRequirement(
                    OnboardingRequirementKind.LsposedInactive,
                    OnboardingRequirementAction.RestartSystemUi,
                ),
                OnboardingRequirement(
                    OnboardingRequirementKind.RootMissing,
                    OnboardingRequirementAction.RequestRoot,
                ),
                OnboardingRequirement(
                    OnboardingRequirementKind.AppListPermissionMissing,
                    OnboardingRequirementAction.RequestAppListPermission,
                ),
                OnboardingRequirement(OnboardingRequirementKind.UnsupportedSystem, null),
                OnboardingRequirement(OnboardingRequirementKind.UnsupportedAndroid, null),
            ),
            missingOnboardingRequirements(broken),
        )
    }

    @Test
    fun aModuleSwitchedOnButNotStartedAsksForARestart() {
        val status = healthyStatus().copy(moduleStarted = false)
        assertEquals(
            listOf(
                OnboardingRequirement(
                    OnboardingRequirementKind.ModuleNotStarted,
                    OnboardingRequirementAction.RestartSystemUi,
                ),
            ),
            missingOnboardingRequirements(status),
        )
        assertEquals(OnboardingStepKind.Requirements, nextOnboardingStep(OnboardingStepKind.Welcome, status))
    }

    @Test
    fun leavingRequirementsStillNavigatesCleanlyAfterIssuesAreFixed() {
        val fixed = healthyStatus()
        assertEquals(OnboardingStepKind.Apps, nextOnboardingStep(OnboardingStepKind.Requirements, fixed))
        assertEquals(OnboardingStepKind.Welcome, previousOnboardingStep(OnboardingStepKind.Requirements, fixed))
    }
}
