package io.github.leekin2.xhyperisland.xposed.message

import android.app.KeyguardManager
import android.app.Notification
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.provider.Settings

/**
 * Evaluates Android's lockscreen private-notification policy so multi-line cards never expose
 * older or sensitive messages while the device is locked and private content is hidden.
 */
object LockscreenPrivacyPolicy {

    /**
     * Pure decision helper for unit tests and runtime callers.
     *
     * Returns true when multi-line card rendering must be suppressed/collapsed to single-line
     * because the screen is locked and private/sensitive content is not permitted.
     */
    fun shouldHideMultiLineContent(
        isKeyguardLocked: Boolean,
        lockScreenAllowPrivate: Boolean,
        lockScreenShowNotifications: Boolean,
        dpmBlocksUnredacted: Boolean,
        notificationVisibility: Int,
        restoreLockscreenOn: Boolean = false,
    ): Boolean {
        if (!isKeyguardLocked) return false
        if (restoreLockscreenOn) return true
        if (!lockScreenShowNotifications) return true
        if (notificationVisibility == Notification.VISIBILITY_SECRET) return true
        if (notificationVisibility == Notification.VISIBILITY_PUBLIC) return false
        // VISIBILITY_PRIVATE (default) or unknown: honor user setting and device admin policy.
        return !lockScreenAllowPrivate || dpmBlocksUnredacted
    }

    fun shouldHideMultiLineContent(
        context: Context,
        notificationVisibility: Int,
        restoreLockscreenOn: Boolean = false,
        assumeLocked: Boolean = false,
    ): Boolean {
        val locked = assumeLocked || runCatching {
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        }.getOrDefault(false)
        if (!locked) return false
        if (restoreLockscreenOn) return true
        val cr = context.contentResolver
        val showNotifications = if (cr != null) {
            runCatching {
                Settings.Secure.getInt(cr, "lock_screen_show_notifications", 1) != 0
            }.getOrDefault(true)
        } else {
            true
        }
        val allowPrivate = if (cr != null) {
            runCatching {
                Settings.Secure.getInt(cr, "lock_screen_allow_private_notifications", 1) != 0
            }.getOrDefault(true)
        } else {
            true
        }
        val dpmBlocks = runCatching {
            val dpm = context.getSystemService(DevicePolicyManager::class.java)
            val disabled = dpm?.getKeyguardDisabledFeatures(null) ?: 0
            (disabled and DevicePolicyManager.KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS) != 0 ||
                (disabled and DevicePolicyManager.KEYGUARD_DISABLE_SECURE_NOTIFICATIONS) != 0
        }.getOrDefault(false)
        return shouldHideMultiLineContent(
            isKeyguardLocked = true,
            lockScreenAllowPrivate = allowPrivate,
            lockScreenShowNotifications = showNotifications,
            dpmBlocksUnredacted = dpmBlocks,
            notificationVisibility = notificationVisibility,
            restoreLockscreenOn = false,
        )
    }
}
