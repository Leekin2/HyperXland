package io.github.leekin2.xhyperisland.xposed.message

import android.app.Notification
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockscreenPrivacyPolicyTest {

    @Test
    fun unlockedScreenNeverHidesMultiLineContent() {
        assertFalse(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = false,
                lockScreenAllowPrivate = false,
                lockScreenShowNotifications = false,
                dpmBlocksUnredacted = true,
                notificationVisibility = Notification.VISIBILITY_SECRET,
                restoreLockscreenOn = true,
            ),
        )
    }

    @Test
    fun lockedScreenHidesMultiLineWhenPrivateOrNotificationsHiddenOrDpmBlocked() {
        // Default private visibility with allowPrivate = false -> must hide.
        assertTrue(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = false,
                lockScreenShowNotifications = true,
                dpmBlocksUnredacted = false,
                notificationVisibility = Notification.VISIBILITY_PRIVATE,
            ),
        )
        // Lockscreen notifications disabled -> must hide even if visibility is public.
        assertTrue(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = true,
                lockScreenShowNotifications = false,
                dpmBlocksUnredacted = false,
                notificationVisibility = Notification.VISIBILITY_PUBLIC,
            ),
        )
        // DPM blocks unredacted notifications -> must hide private visibility.
        assertTrue(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = true,
                lockScreenShowNotifications = true,
                dpmBlocksUnredacted = true,
                notificationVisibility = Notification.VISIBILITY_PRIVATE,
            ),
        )
        // VISIBILITY_SECRET -> always hidden while locked.
        assertTrue(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = true,
                lockScreenShowNotifications = true,
                dpmBlocksUnredacted = false,
                notificationVisibility = Notification.VISIBILITY_SECRET,
            ),
        )
        // restoreLockscreenOn -> never multi-line on lockscreen.
        assertTrue(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = true,
                lockScreenShowNotifications = true,
                dpmBlocksUnredacted = false,
                notificationVisibility = Notification.VISIBILITY_PUBLIC,
                restoreLockscreenOn = true,
            ),
        )
    }

    @Test
    fun lockedScreenAllowsMultiLineOnlyWhenPolicyPermitsAndRestoreLockscreenIsOff() {
        assertFalse(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = true,
                lockScreenShowNotifications = true,
                dpmBlocksUnredacted = false,
                notificationVisibility = Notification.VISIBILITY_PRIVATE,
                restoreLockscreenOn = false,
            ),
        )
        assertFalse(
            LockscreenPrivacyPolicy.shouldHideMultiLineContent(
                isKeyguardLocked = true,
                lockScreenAllowPrivate = false,
                lockScreenShowNotifications = true,
                dpmBlocksUnredacted = false,
                notificationVisibility = Notification.VISIBILITY_PUBLIC,
                restoreLockscreenOn = false,
            ),
        )
    }
}
