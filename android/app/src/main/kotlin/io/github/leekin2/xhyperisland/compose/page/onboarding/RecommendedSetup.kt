package io.github.leekin2.xhyperisland.compose.page.onboarding

import android.content.Context
import android.provider.Telephony
import io.github.leekin2.xhyperisland.compose.data.FlutterPrefsRepository
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.IslandLook
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.chooseLook
import io.github.leekin2.xhyperisland.compose.page.settings.appearance.look
import io.github.leekin2.xhyperisland.core.data.CorePrefKeys

internal const val RECOMMENDED_TIMEOUT_SECONDS = 10L
internal const val KEY_DEFAULT_TIMEOUT = "pref_default_timeout"
internal const val KEY_DEFAULT_KEEP_UNTIL_READ = "pref_default_keep_until_read"
internal const val KEY_EXPANDED_COLLAPSE_ACTION = "pref_expanded_collapse_action"
internal const val KEY_BIG_COLLAPSE_ACTION = "pref_big_island_collapse_action"
internal const val ACTION_HIDE_ISLAND = "hide_island"
internal const val KEY_ONBOARDING_COMPLETED = "pref_onboarding_completed"
internal const val KEY_ONBOARDING_IN_PROGRESS = "pref_onboarding_in_progress"

internal data class RecommendedSetupPlan(
    val selectedChatPackages: Set<String>,
    val availableChatPackages: Set<String>,
    val selectedSmsPackages: Set<String>,
    val availableSmsPackages: Set<String>,
    val keepUntilRead: Boolean,
    val useSoftGlass: Boolean,
)

internal object RecommendedSetup {
    /**
     * Well-known messaging apps suggested during Recommended setup.
     * Banks, wallets, and SMS apps are intentionally excluded from automatic selection.
     */
    val CHAT_PACKAGES: List<String> = listOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "org.thoughtcrime.securesms",
        "com.facebook.orca",
        "com.instagram.android",
        "com.discord",
        "com.snapchat.android",
        "com.viber.voip",
        "com.turkcell.bip",
        "jp.naver.line.android",
        "com.kakao.talk",
        "com.tencent.mm",
        "com.tencent.mobileqq",
        "com.microsoft.teams",
        "com.Slack",
    )

    val SMS_PACKAGES: List<String> = listOf(
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.xiaomi.mms",
        "com.samsung.android.messaging",
    )

    private val EXISTING_SETUP_EXACT_KEYS: Set<String> = setOf(
        KEY_ONBOARDING_COMPLETED,
        "pref_config_schema_version",
        "pref_config_app_version",
        CorePrefKeys.PREF_ISLAND_REPLY,
        CorePrefKeys.PREF_RECENT_MESSAGES,
        CorePrefKeys.PREF_COPY_CODE,
        CorePrefKeys.PREF_CALL_ISLAND,
        KEY_DEFAULT_TIMEOUT,
        KEY_DEFAULT_KEEP_UNTIL_READ,
        "pref_default_focus_notif",
        "pref_charge_island",
        "pref_music_island_spectrum",
        "pref_bluetooth_island",
        "pref_heart_rate_island",
        "pref_face_unlock_island",
        "pref_keep_island",
    )

    private val EXISTING_SETUP_PREFIXES: List<String> = listOf(
        "pref_app_config_",
        "pref_island_",
        "pref_default_",
    )

    fun installedChatPackages(installedPackages: Collection<String>): List<String> {
        if (installedPackages.isEmpty()) return emptyList()
        val set = installedPackages as? Set<String> ?: installedPackages.toHashSet()
        return CHAT_PACKAGES.filter { it in set }
    }

    fun installedSmsPackages(
        installedPackages: Collection<String>,
        defaultSmsPackage: String? = null,
    ): List<String> {
        if (installedPackages.isEmpty()) return emptyList()
        val set = installedPackages as? Set<String> ?: installedPackages.toHashSet()
        val ordered = LinkedHashSet<String>()
        if (!defaultSmsPackage.isNullOrBlank() && defaultSmsPackage in set) {
            ordered += defaultSmsPackage
        }
        SMS_PACKAGES.filterTo(ordered) { it in set }
        return ordered.toList()
    }

    fun defaultSmsPackage(context: Context): String? =
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()

    /**
     * Detects users upgrading from 1.0 or restoring a backup so their setup is untouched and
     * first-run onboarding does not reappear.
     */
    fun hasExistingUserSetup(prefs: FlutterPrefsRepository): Boolean = hasExistingUserSetup(
        storedKeys = prefs.storedKeys(),
        onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false),
        onboardingInProgress = prefs.getBoolean(KEY_ONBOARDING_IN_PROGRESS, false),
        whitelist = prefs.getString("pref_generic_whitelist"),
    )

    internal fun hasExistingUserSetup(
        storedKeys: Set<String>,
        onboardingCompleted: Boolean,
        whitelist: String,
        onboardingInProgress: Boolean = false,
    ): Boolean {
        if (onboardingCompleted) return true
        if (onboardingInProgress) return false
        if (whitelist.isNotBlank()) return true
        return storedKeys.any { key ->
            key in EXISTING_SETUP_EXACT_KEYS || EXISTING_SETUP_PREFIXES.any(key::startsWith)
        }
    }

    fun targetWhitelist(currentEnabled: Set<String>, plan: RecommendedSetupPlan): Set<String> {
        val next = LinkedHashSet(currentEnabled)
        next.removeAll(plan.availableChatPackages - plan.selectedChatPackages)
        next.removeAll(plan.availableSmsPackages - plan.selectedSmsPackages)
        next.addAll(plan.selectedChatPackages)
        next.addAll(plan.selectedSmsPackages)
        return next
    }

    fun wouldChangeSettings(
        context: Context,
        prefs: FlutterPrefsRepository,
        plan: RecommendedSetupPlan,
    ): Boolean {
        val currentEnabled = prefs.enabledPackages()
        val nextEnabled = targetWhitelist(currentEnabled, plan)
        if (nextEnabled != currentEnabled) return true
        if (!prefs.getBoolean(CorePrefKeys.PREF_ISLAND_REPLY, false)) return true
        if (!prefs.getBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, false)) return true
        if (!prefs.getBoolean(CorePrefKeys.PREF_COPY_CODE, false)) return true
        if (prefs.getLong(KEY_DEFAULT_TIMEOUT, 5L) != RECOMMENDED_TIMEOUT_SECONDS) return true
        if (prefs.getBoolean(KEY_DEFAULT_KEEP_UNTIL_READ, false) != plan.keepUntilRead) return true
        if (prefs.getString(KEY_EXPANDED_COLLAPSE_ACTION, "none") != ACTION_HIDE_ISLAND) return true
        if (prefs.getString(KEY_BIG_COLLAPSE_ACTION, "none") != ACTION_HIDE_ISLAND) return true
        val targetLook = if (plan.useSoftGlass) IslandLook.SOFT_GLASS else IslandLook.HYPEROS
        if (prefs.look(context) != targetLook) return true
        return false
    }

    fun apply(
        context: Context,
        prefs: FlutterPrefsRepository,
        plan: RecommendedSetupPlan,
    ) {
        val nextEnabled = targetWhitelist(prefs.enabledPackages(), plan)
        if (nextEnabled.isNotEmpty() || prefs.enabledPackages().isNotEmpty()) {
            prefs.putString("pref_generic_whitelist", nextEnabled.joinToString(","))
        }
        prefs.putBoolean(CorePrefKeys.PREF_ISLAND_REPLY, true)
        prefs.putBoolean(CorePrefKeys.PREF_RECENT_MESSAGES, true)
        prefs.putBoolean(CorePrefKeys.PREF_COPY_CODE, true)
        prefs.putLong(KEY_DEFAULT_TIMEOUT, RECOMMENDED_TIMEOUT_SECONDS)
        prefs.putString(KEY_EXPANDED_COLLAPSE_ACTION, ACTION_HIDE_ISLAND)
        prefs.putString(KEY_BIG_COLLAPSE_ACTION, ACTION_HIDE_ISLAND)
        if (plan.keepUntilRead) {
            prefs.putBoolean(KEY_DEFAULT_KEEP_UNTIL_READ, true)
        } else if (prefs.getBoolean(KEY_DEFAULT_KEEP_UNTIL_READ, false)) {
            prefs.putBoolean(KEY_DEFAULT_KEEP_UNTIL_READ, false)
        }
        if (plan.useSoftGlass) {
            prefs.chooseLook(context, IslandLook.SOFT_GLASS)
        } else if (prefs.look(context) != IslandLook.HYPEROS) {
            prefs.chooseLook(context, IslandLook.HYPEROS)
        }
    }
}
