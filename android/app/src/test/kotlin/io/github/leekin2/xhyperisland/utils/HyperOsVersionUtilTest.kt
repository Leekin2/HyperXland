package io.github.leekin2.xhyperisland.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsVersionUtilTest {
    @Test
    fun fixedWidthRequiresOs300PlusOrHyperOs4() {
        assertTrue(HyperOsVersionUtil.isFixedWidthSupportedForVersion(4, "OS4.0.5.0"))
        assertTrue(HyperOsVersionUtil.isFixedWidthSupportedForVersion(0, ""))
        assertTrue(HyperOsVersionUtil.isFixedWidthSupportedForVersion(3, "OS3.0.303.0.WOTTRXM"))
        assertTrue(HyperOsVersionUtil.isFixedWidthSupportedForVersion(3, "OS3.0.305.0.WNAMIXM"))
        assertTrue(HyperOsVersionUtil.isFixedWidthSupportedForVersion(3, "OS3.1.0.0"))
        assertFalse(HyperOsVersionUtil.isFixedWidthSupportedForVersion(3, "OS3.0.3.0.WOTTRXM"))
        assertFalse(HyperOsVersionUtil.isFixedWidthSupportedForVersion(3, "OS3.0.5.0.WNCEUXM"))
        assertFalse(HyperOsVersionUtil.isFixedWidthSupportedForVersion(3, ""))
    }

    @Test
    fun onlyHyperOs3OnAndroid15HasTheOlderSystemUi() {
        assertFalse(HyperOsVersionUtil.hasAndroid16SystemUi(3, 35))
        assertTrue(HyperOsVersionUtil.hasAndroid16SystemUi(3, 36))
        assertTrue(HyperOsVersionUtil.hasAndroid16SystemUi(4, 37))
        assertTrue(HyperOsVersionUtil.hasAndroid16SystemUi(0, 35))
    }

    @Test
    fun onlyTheFirstHyperOs3ForAndroid16HasNoBlur() {
        assertTrue(HyperOsVersionUtil.isBlurSupported(os300OrLater = false, sdk = 35))
        assertFalse(HyperOsVersionUtil.isBlurSupported(os300OrLater = false, sdk = 36))
        assertTrue(HyperOsVersionUtil.isBlurSupported(os300OrLater = true, sdk = 36))
        assertTrue(HyperOsVersionUtil.isBlurSupported(os300OrLater = true, sdk = 37))
    }
}
