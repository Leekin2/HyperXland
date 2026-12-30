package io.github.leekin2.xhyperisland.compose.page.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendedSetupTest {

    @Test
    fun chatPackagesNeverIncludeSmsBanksOrWallets() {
        val smsSet = RecommendedSetup.SMS_PACKAGES.toSet()
        RecommendedSetup.CHAT_PACKAGES.forEach { pkg ->
            assertFalse("SMS package $pkg must not be auto-selected", pkg in smsSet)
            assertFalse("Dialer/bank/wallet must not be auto-selected: $pkg", pkg.contains("bank") || pkg.contains("wallet"))
        }
    }

    @Test
    fun installedSmsPackagesPrioritizesDefaultSmsApp() {
        val installed = listOf(
            "com.whatsapp",
            "com.android.mms",
            "com.google.android.apps.messaging",
            "com.example.customsms",
        )
        assertEquals(
            listOf("com.example.customsms", "com.google.android.apps.messaging", "com.android.mms"),
            RecommendedSetup.installedSmsPackages(installed, defaultSmsPackage = "com.example.customsms"),
        )
    }

    @Test
    fun existingUserSetupDetectsUpgradeAndCleanInstall() {
        assertFalse(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = emptySet(),
                onboardingCompleted = false,
                whitelist = "",
            ),
        )
        assertFalse(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = setOf("pref_theme_mode", "pref_app_language"),
                onboardingCompleted = false,
                whitelist = "",
            ),
        )
        assertTrue(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = setOf("pref_generic_whitelist"),
                onboardingCompleted = false,
                whitelist = "com.whatsapp",
            ),
        )
        assertTrue(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = setOf("pref_config_schema_version"),
                onboardingCompleted = false,
                whitelist = "",
            ),
        )
        assertTrue(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = setOf("pref_app_config_com.whatsapp"),
                onboardingCompleted = false,
                whitelist = "",
            ),
        )
        assertTrue(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = emptySet(),
                onboardingCompleted = true,
                whitelist = "",
            ),
        )
        // Interrupted manual onboarding (in_progress=true) resumes even after toggling an app.
        assertFalse(
            RecommendedSetup.hasExistingUserSetup(
                storedKeys = setOf("pref_generic_whitelist", KEY_ONBOARDING_IN_PROGRESS),
                onboardingCompleted = false,
                whitelist = "com.whatsapp",
                onboardingInProgress = true,
            ),
        )
    }

    @Test
    fun targetWhitelistRespectsRemovalsAndPreservesNonRecommendedApps() {
        val plan = RecommendedSetupPlan(
            selectedChatPackages = setOf("com.whatsapp"),
            availableChatPackages = setOf("com.whatsapp", "org.telegram.messenger"),
            selectedSmsPackages = setOf("com.google.android.apps.messaging"),
            availableSmsPackages = setOf("com.google.android.apps.messaging"),
            keepUntilRead = false,
            useSoftGlass = false,
        )
        val result = RecommendedSetup.targetWhitelist(
            currentEnabled = setOf("org.telegram.messenger", "com.spotify.music"),
            plan = plan,
        )
        assertEquals(
            setOf("com.spotify.music", "com.whatsapp", "com.google.android.apps.messaging"),
            result,
        )
    }
}
