package io.github.leekin2.xhyperisland.xposed.templates

import io.github.leekin2.xhyperisland.core.ai.AiSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AiRenewalSummaryCacheTest {

    @Before
    fun setUp() {
        AINotificationIslandNotification.clearCachedSummaries()
    }

    @Test
    fun reusesCachedSummaryForUnchangedRenewalAndClearsOnRemoval() {
        val key = "0|com.whatsapp|1|null|10200"
        val summary = AiSummary(left = "Ali", right = "Toplantı 15:00")
        AINotificationIslandNotification.rememberSummary(key, "Ali", "Saat 15:00 toplantısı var", summary)

        assertEquals(
            summary,
            AINotificationIslandNotification.lookupCachedSummary(key, "Ali", "Saat 15:00 toplantısı var"),
        )
        // Changed body does not reuse stale summary.
        assertNull(
            AINotificationIslandNotification.lookupCachedSummary(key, "Ali", "Yeni mesaj"),
        )

        AINotificationIslandNotification.forgetSummary(key)
        assertNull(
            AINotificationIslandNotification.lookupCachedSummary(key, "Ali", "Saat 15:00 toplantısı var"),
        )
    }
}
