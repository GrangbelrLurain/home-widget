package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColumnRollingTest {

    @Test
    fun noAppsAndDroppedListBuildNothing() {
        assertEquals(0, AppColumnRolling.repeatCount(0, 10))
        assertEquals(0, AppColumnRolling.totalCells(0, 10))
        assertEquals(0, AppColumnRolling.startPosition(0, 10))
        assertEquals(0, AppColumnRolling.repeatCount(30, 10, targetCells = 0))
    }

    @Test
    fun appsFittingOneScreenAreNotRepeated() {
        // One app, exactly one screenful, and fewer than a screenful.
        assertEquals(1, AppColumnRolling.repeatCount(1, 10))
        assertEquals(1, AppColumnRolling.repeatCount(5, 5))
        assertEquals(1, AppColumnRolling.repeatCount(5, 10))
        assertEquals(5, AppColumnRolling.totalCells(5, 10))
        assertEquals(0, AppColumnRolling.startPosition(5, 10))
        assertEquals(0, AppColumnRolling.startPosition(1, 2))
    }

    @Test
    fun rollingReachesAboutTargetInWholeLaps() {
        // 30 apps: 10 laps = exactly 300 cells.
        assertEquals(10, AppColumnRolling.repeatCount(30, 10))
        assertEquals(300, AppColumnRolling.totalCells(30, 10))
        // 7 apps overflowing a 3-cell screen: ceil(300/7)=43 laps, 301 cells.
        assertEquals(43, AppColumnRolling.repeatCount(7, 3))
        assertEquals(301, AppColumnRolling.totalCells(7, 3))
        // 3 apps in a 2-cell screen: 100 laps.
        assertEquals(100, AppColumnRolling.repeatCount(3, 2))
        // Whole laps only: total is always a multiple of the app count.
        for (count in listOf(2, 7, 30, 100)) {
            assertEquals(
                0,
                AppColumnRolling.totalCells(count, 2) % count,
            )
        }
    }

    @Test
    fun manyAppsKeepAtLeastThreeLaps() {
        // 100 apps: ceil(300/100) = 3 laps already.
        assertEquals(3, AppColumnRolling.repeatCount(100, 10))
        assertEquals(300, AppColumnRolling.totalCells(100, 10))
        // Beyond the target, the 3-lap minimum is what remains.
        assertEquals(3, AppColumnRolling.repeatCount(101, 10))
        assertEquals(303, AppColumnRolling.totalCells(101, 10))
        assertEquals(3, AppColumnRolling.repeatCount(200, 10))
        assertEquals(600, AppColumnRolling.totalCells(200, 10))
    }

    @Test
    fun startPositionIsFirstAppOfMiddleLap() {
        // 30 apps x 10 laps: middle lap (index 5) starts at cell 150.
        assertEquals(150, AppColumnRolling.startPosition(30, 10))
        // 100 apps x 3 laps: middle lap (index 1) starts at cell 100.
        assertEquals(100, AppColumnRolling.startPosition(100, 10))
        // 7 apps x 43 laps: lap 21 starts at 147.
        assertEquals(147, AppColumnRolling.startPosition(7, 3))
        // Start always lands on the first app of its lap.
        assertEquals(
            0,
            AppColumnRolling.startPosition(30, 10) % 30,
        )
        // Room above and below is at least one full lap each way.
        val start = AppColumnRolling.startPosition(30, 10)
        assertTrue(start >= 30)
        assertTrue(AppColumnRolling.totalCells(30, 10) - start >= 30)
    }

    @Test
    fun customTargetCellsAreHonored() {
        assertEquals(4, AppColumnRolling.repeatCount(30, 10, targetCells = 110))
        assertEquals(120, AppColumnRolling.totalCells(30, 10, targetCells = 110))
        assertEquals(60, AppColumnRolling.startPosition(30, 10, targetCells = 110))
    }

    @Test
    fun budgetStepsStartRichAndEndDropped() {
        val steps = AppColumnRolling.BUDGET_STEPS
        assertEquals(40, steps.first().iconSizeDp)
        assertEquals(AppColumnRolling.TARGET_CELLS, steps.first().targetCells)
        assertFalse(steps.first().dropList)
        // Icon sizes never grow along the ladder; targets never grow either.
        assertTrue(steps.zipWithNext().all { (a, b) -> b.iconSizeDp <= a.iconSizeDp })
        assertTrue(steps.zipWithNext().all { (a, b) -> b.targetCells <= a.targetCells })
        assertTrue(steps.last().dropList)
    }

    @Test
    fun signatureIsStableAndSensitiveToListOrderAndSize() {
        val apps = listOf("com.example.a/.Main", "com.example.b/.Main")
        val sig = AppColumnRolling.signature(7, 360.0, 500.0, apps)
        assertEquals(sig, AppColumnRolling.signature(7, 360.0, 500.0, apps))
        // Order change is a different column.
        assertFalse(sig == AppColumnRolling.signature(7, 360.0, 500.0, apps.reversed()))
        // Added app, different entry size, different widget: all differ.
        assertFalse(sig == AppColumnRolling.signature(7, 360.0, 500.0, apps + "com.example.c/.Main"))
        assertFalse(sig == AppColumnRolling.signature(7, 360.0, 700.0, apps))
        assertFalse(sig == AppColumnRolling.signature(8, 360.0, 500.0, apps))
        // Empty column signature is well-defined and differs from non-empty.
        assertFalse(sig == AppColumnRolling.signature(7, 360.0, 500.0, emptyList()))
    }

    @Test
    fun shouldResetScrollOnlyWhenSignatureChanges() {
        val apps = listOf("com.example.a/.Main")
        val sig = AppColumnRolling.signature(7, 360.0, 500.0, apps)
        // First draw ever: reset to the middle lap.
        assertTrue(AppColumnRolling.shouldResetScroll(null, sig))
        // Ordinary re-render with the same column: keep scroll position.
        assertFalse(AppColumnRolling.shouldResetScroll(sig, sig))
        // Changed list/order/size: reset again.
        val changed = AppColumnRolling.signature(7, 360.0, 500.0, apps.reversed() + "x")
        assertTrue(AppColumnRolling.shouldResetScroll(sig, changed))
    }
}
