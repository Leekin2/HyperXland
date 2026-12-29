package io.github.leekin2.xhyperisland.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PetIslandIdentityTest {
    @Test
    fun fixedWidthRuleMatchesOnlyTheSeparatePetNotification() {
        assertTrue(isSeparatePetIslandKey("0|com.android.systemui|$PET_ISLAND_NOTIFICATION_ID|null|1000"))
        assertFalse(isSeparatePetIslandKey("0|com.android.systemui|${0x4B494B49}|null|1000"))
        assertFalse(isSeparatePetIslandKey("0|io.github.leekin2.xhyperisland|$PET_ISLAND_NOTIFICATION_ID|null|1000"))
        assertFalse(isSeparatePetIslandKey(PET_ISLAND_NOTIFICATION_ID.toString()))
    }

    @Test
    fun catalogIdValidationNormalizesValidIdsAndRejectsMalformedInput() {
        assertEquals("alice--orange-cat", petCatalogId("  Alice--Orange-Cat  "))
        assertEquals("author1--pet2", petCatalogId("author1--pet2"))
        assertNull(petCatalogId(""))
        assertNull(petCatalogId("missing-separator"))
        assertNull(petCatalogId("author--../escape"))
        assertNull(petCatalogId("author--pet/extra"))
        assertNull(petCatalogId("${"a".repeat(80)}--${"b".repeat(80)}"))
    }
}
