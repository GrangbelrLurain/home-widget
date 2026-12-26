package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RefreshProgressTest {

    private val started = Instant.parse("2026-12-23T01:00:00Z")

    @Test
    fun nullStartIsNeverActive() {
        assertFalse(RefreshProgress.isActive(null, started))
    }

    @Test
    fun activeWithinThirtySeconds() {
        assertTrue(RefreshProgress.isActive(started, started))
        assertTrue(RefreshProgress.isActive(started, started.plusSeconds(1)))
        assertTrue(RefreshProgress.isActive(started, started.plusSeconds(29)))
        assertTrue(RefreshProgress.isActive(started, started.plusMillis(29_999)))
    }

    @Test
    fun expiredAtThirtySecondsSoStuckSpinnerClears() {
        assertFalse(RefreshProgress.isActive(started, started.plusSeconds(30)))
        assertFalse(RefreshProgress.isActive(started, started.plusSeconds(31)))
        assertFalse(RefreshProgress.isActive(started, started.plusSeconds(3600)))
    }

    @Test
    fun futureStartIsNotActive() {
        assertFalse(RefreshProgress.isActive(started, started.minusSeconds(1)))
    }
}
