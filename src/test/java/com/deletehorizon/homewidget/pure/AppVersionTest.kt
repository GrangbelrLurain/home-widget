package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {

    @Test
    fun comparesNumericallyNotLexicographically() {
        assertTrue(AppVersion.isNewer("1.10.0", "1.9.0"))
        assertFalse(AppVersion.isNewer("1.9.0", "1.10.0"))
        assertTrue(AppVersion.compare("2.0.0", "1.99.99")!! > 0)
        assertTrue(AppVersion.compare("1.0.10", "1.0.9")!! > 0)
        assertEquals(0, AppVersion.compare("1.1.0", "1.1.0"))
        assertTrue(AppVersion.compare("1.0.9", "1.1.0")!! < 0)
    }

    @Test
    fun sameOrOlderIsNeverNewer() {
        assertFalse(AppVersion.isNewer("1.1.0", "1.1.0"))
        assertFalse(AppVersion.isNewer("1.0.3", "1.1.0"))
        assertFalse(AppVersion.isNewer("0.9.9", "1.1.0"))
    }

    @Test
    fun parsesStrictFormsOnly() {
        assertEquals(AppVersion(1, 1, 0), AppVersion.parse("1.1.0"))
        assertEquals(AppVersion(1, 10, 0), AppVersion.parseTag("v1.10.0"))
        assertEquals(AppVersion(1, 2, 3), AppVersion.parseTag("v01.02.003"))
        assertNull(AppVersion.parse("1.1"))
        assertNull(AppVersion.parse("1.1.0.1"))
        assertNull(AppVersion.parse("v1.1.0"))
        assertNull(AppVersion.parseTag("1.1.0"))
        assertNull(AppVersion.parseTag("v1.1"))
        assertNull(AppVersion.parseTag("v1.1.0-beta"))
        assertNull(AppVersion.parseTag("release-1.1.0"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse(null))
        assertNull(AppVersion.parse("a.b.c"))
        assertNull(AppVersion.parse("1.-1.0"))
        assertNull(AppVersion.parse("1. 1.0"))
    }

    @Test
    fun overflowAndGarbageMeanNoUpdate() {
        assertNull(AppVersion.parse("99999999999999999999999999.0.0"))
        assertFalse(AppVersion.isNewer("99999999999999999999999999.0.0", "1.0.0"))
        assertFalse(AppVersion.isNewer("garbage", "1.0.0"))
        assertFalse(AppVersion.isNewer("1.2.3", "garbage"))
        assertFalse(AppVersion.isNewer(null, "1.0.0"))
        assertFalse(AppVersion.isNewer("1.2.3", null))
        assertNull(AppVersion.compare("1.2.3", null))
    }

    @Test
    fun canonicalStringDropsLeadingZeros() {
        assertEquals("1.2.3", AppVersion.parseTag("v01.02.003").toString())
        assertEquals("1.10.0", AppVersion(1, 10, 0).toString())
    }
}
