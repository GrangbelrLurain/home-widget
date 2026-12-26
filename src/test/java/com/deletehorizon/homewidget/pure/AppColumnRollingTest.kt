package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColumnRollingTest {

    private fun budget(minRepeats: Int, targetCells: Int, iconSizeDp: Int) =
        AppColumnRolling.Budget(minRepeats, targetCells, iconSizeDp)

    @Test
    fun noAppsAndProbeBudgetBuildNothing() {
        val rich = AppColumnRolling.BUDGET_STEPS.first()
        assertEquals(0, AppColumnRolling.repeatCount(0, 12, rich))
        assertEquals(0, AppColumnRolling.totalCells(0, 12, rich))
        assertEquals(0, AppColumnRolling.repeatCount(30, 12, budget(0, 0, 40)))
    }

    @Test
    fun fitsOnScreenIsOneLapOtherwiseRichestStepRollsToTarget() {
        val rich = AppColumnRolling.BUDGET_STEPS.first()
        // Per entry: apps that fit the visible cells stay at one lap.
        assertEquals(1, AppColumnRolling.repeatCount(7, 12, rich))
        assertEquals(1, AppColumnRolling.repeatCount(12, 12, rich))
        assertEquals(1, AppColumnRolling.repeatCount(6, 15, rich))
        // Overflowing entries roll: 7 in 3 cells -> ceil(120/7)=18 laps;
        // 15 in 12 -> 8 laps; 30 -> 4; 100 -> min 3.
        assertEquals(18, AppColumnRolling.repeatCount(7, 3, rich))
        assertEquals(8, AppColumnRolling.repeatCount(15, 12, rich))
        assertEquals(4, AppColumnRolling.repeatCount(30, 12, rich))
        assertEquals(3, AppColumnRolling.repeatCount(100, 12, rich))
        assertEquals(126, AppColumnRolling.totalCells(7, 3, rich))
        assertEquals(300, AppColumnRolling.totalCells(100, 12, rich))
        assertEquals(120, AppColumnRolling.repeatCount(1, 0, rich))
    }

    @Test
    fun ladderCutsCellsBeforeIconSizeAndNeverBelow24dp() {
        val steps = AppColumnRolling.BUDGET_STEPS
        assertEquals(40, steps.first().iconSizeDp)
        assertEquals(AppColumnRolling.TARGET_CELLS, steps.first().targetCells)
        // Icon sizes never grow and never drop below 24dp; no drop-list step.
        assertTrue(steps.zipWithNext().all { (a, b) -> b.iconSizeDp <= a.iconSizeDp })
        assertTrue(steps.all { it.iconSizeDp >= AppColumnRolling.ICON_SIZE_MIN_DP })
        // Cell counts are non-increasing along the ladder for a mid-size list.
        val cells = steps.map { AppColumnRolling.totalCells(30, 12, it) }
        assertEquals(listOf(120, 90, 90, 30, 30, 30), cells)
        // Icons only shrink after the single-lap step is reached.
        val firstReducedIcon = steps.indexOfFirst { it.iconSizeDp < 40 }
        assertTrue(steps.take(firstReducedIcon).all { it.iconSizeDp == 40 })
        assertTrue(steps.drop(firstReducedIcon).all { it.minRepeats == 1 })
        assertEquals(24, steps.last().iconSizeDp)
        assertEquals(1, steps.last().minRepeats)
    }

    @Test
    fun startPositionIsFirstLapBoundaryPast24CellsWithLapBehind() {
        // 7 apps x 18 laps: boundaries 0,7,14,21,28 -> start 28.
        assertEquals(28, AppColumnRolling.startPosition(7, 126))
        // 30 apps x 4 laps: first boundary >= 24 is 30.
        assertEquals(30, AppColumnRolling.startPosition(30, 120))
        // 100 apps x 3 laps: first boundary >= 24 is 100, one lap remains after.
        assertEquals(100, AppColumnRolling.startPosition(100, 300))
        // 1 app: start at cell 24.
        assertEquals(24, AppColumnRolling.startPosition(1, 120))
        // Single lap: no offset.
        assertEquals(0, AppColumnRolling.startPosition(30, 30))
        assertEquals(0, AppColumnRolling.startPosition(0, 0))
        // Two laps of 7: boundary 0,7,14; first >=24 would exceed the list,
        // clamped to the last boundary that still leaves one lap (7).
        assertEquals(7, AppColumnRolling.startPosition(7, 14))
        // Start is always a lap boundary with at least one lap behind it.
        for ((apps, total) in listOf(7 to 126, 15 to 120, 30 to 120, 100 to 300, 1 to 120)) {
            val start = AppColumnRolling.startPosition(apps, total)
            assertEquals(0, start % apps)
            assertTrue("apps=$apps start=$start total=$total", total - start >= apps)
            assertTrue("apps=$apps start=$start", start >= 24 || total <= apps * 2)
        }
    }

    @Test
    fun scrollTargetAlignsStartAtTop() {
        // smoothScrollToPosition bottom-aligns the target: start + visible - 1.
        assertEquals(39, AppColumnRolling.scrollTarget(28, 12, 126))
        assertEquals(44, AppColumnRolling.scrollTarget(30, 15, 120))
        // Clamped to the last cell.
        assertEquals(119, AppColumnRolling.scrollTarget(110, 15, 120))
        assertEquals(0, AppColumnRolling.scrollTarget(0, 1, 0))
    }

    private fun sig(
        apps: List<String>,
        marginDp: Int = 20,
        shown: Boolean = true,
        repeats: Int = 4,
        widgetId: Int = 7,
        w: Double = 360.0,
        h: Double = 700.0,
    ) = AppColumnRolling.signature(widgetId, w, h, marginDp, shown, repeats, apps)

    @Test
    fun signatureIsStableAndSensitiveToEveryInput() {
        val apps = listOf("com.example.a/.Main", "com.example.b/.Main")
        val base = sig(apps)
        assertEquals(base, sig(apps))
        assertFalse(base == sig(apps.reversed()))
        assertFalse(base == sig(apps + "com.example.c/.Main"))
        assertFalse(base == sig(apps, marginDp = 12))
        assertFalse(base == sig(apps, shown = false))
        assertFalse(base == sig(apps, repeats = 3))
        assertFalse(base == sig(apps, widgetId = 8))
        assertFalse(base == sig(apps, h = 840.0))
        assertFalse(base == sig(emptyList()))
    }

    // ---- chooseColumn: pure step selection ----

    private fun entryCandidates(sizes: List<Pair<Double, Double>>): List<AppColumnRolling.EntryCandidate> =
        sizes.map { (w, h) ->
            val plan = LayoutModel.appColumnPlan(
                LayoutModel.AppColumnInput(w, h, marginDp = 20, enabled = true),
            )
            AppColumnRolling.EntryCandidate(w, h, plan.visibleCells, plan.visible)
        }

    private val twoSizes = entryCandidates(listOf(360.0 to 700.0, 750.0 to 700.0))

    private fun assertSelectionCriteria(
        choice: AppColumnRolling.ColumnChoice,
        appCount: Int,
        entries: List<AppColumnRolling.EntryCandidate>,
    ) {
        assertEquals(entries.size, choice.lapsPerEntry.size)
        entries.forEachIndexed { i, entry ->
            if (!entry.columnVisible) {
                assertEquals(0, choice.lapsPerEntry[i])
            } else if (appCount <= entry.visibleCells) {
                assertEquals("entry=$entry apps=$appCount", 1, choice.lapsPerEntry[i])
            } else if (appCount < 100) {
                assertTrue(
                    "apps=$appCount entry=$entry laps=${choice.lapsPerEntry[i]}",
                    choice.lapsPerEntry[i] >= 3,
                )
                assertTrue(
                    "apps=$appCount entry=$entry icon=${choice.budget.iconSizeDp}",
                    choice.budget.iconSizeDp >= 32,
                )
            } else {
                assertTrue(
                    "apps=$appCount entry=$entry laps=${choice.lapsPerEntry[i]}",
                    choice.lapsPerEntry[i] >= 1,
                )
                assertTrue(
                    "apps=$appCount entry=$entry icon=${choice.budget.iconSizeDp}",
                    choice.budget.iconSizeDp >= 24,
                )
            }
        }
        assertTrue(
            "parcel est=${choice.estimatedParcelBytes}",
            choice.estimatedParcelBytes <= AppColumnRolling.MAX_RESPONSIVE_PARCEL_BYTES,
        )
        assertTrue(
            "bitmap est=${choice.estimatedBitmapBytes}",
            choice.estimatedBitmapBytes <= AppColumnRolling.MAX_BITMAP_MEMORY_BYTES,
        )
    }

    @Test
    fun chooseColumnOnDeviceSharedParcelMeetsCriteriaAtHighDensities() {
        // Device-like probes: bitmaps parcel as shared references (~200B
        // per app at 40dp), marginal item overhead 800B, empty 2-entry
        // widget 62,478B. Bitmap memory uses real density values.
        for (density in listOf(2.625f, 3.0f)) {
            for (count in listOf(7, 15, 30, 100)) {
                val choice = AppColumnRolling.chooseColumn(
                    entrySets = listOf(twoSizes),
                    appCount = count,
                    emptyBytes = 62_478,
                    emptyEntryCount = 2,
                    itemOverheadBytes = 800,
                    bitmapParcelPerApp40 = 200,
                    density = density,
                )
                assertSelectionCriteria(choice, count, twoSizes)
            }
        }
    }

    @Test
    fun chooseColumnInlineBitmapsStepDownSafelyWithoutDroppingApps() {
        // Inline parcel encoding at density 3.0: 40dp bitmap is 57,600B.
        // Selection must step down (to 24dp / 1 lap) yet keep every app.
        val choice30 = AppColumnRolling.chooseColumn(
            entrySets = listOf(twoSizes),
            appCount = 30,
            emptyBytes = 62_478,
            emptyEntryCount = 2,
            itemOverheadBytes = 800,
            bitmapParcelPerApp40 = 57_600,
            density = 3.0f,
        )
        assertEquals(listOf(1, 1), choice30.lapsPerEntry)
        assertEquals(24, choice30.budget.iconSizeDp)
        // chosen within the parcel budget at the leanest step
        assertTrue(choice30.estimatedParcelBytes <= AppColumnRolling.MAX_RESPONSIVE_PARCEL_BYTES)
        val choice100 = AppColumnRolling.chooseColumn(
            entrySets = listOf(twoSizes),
            appCount = 100,
            emptyBytes = 62_478,
            emptyEntryCount = 2,
            itemOverheadBytes = 800,
            bitmapParcelPerApp40 = 57_600,
            density = 3.0f,
        )
        // Even when no candidate fits, the leanest is returned with all
        // apps present (1 lap), never an empty list.
        assertEquals(listOf(1, 1), choice100.lapsPerEntry)
        assertEquals(24, choice100.budget.iconSizeDp)
    }

    @Test
    fun chooseColumnFallbackReducesEntrySetBeforeDroppingAnything() {
        val sets = LayoutModel.fallbackEntrySubsets.map { entries ->
            entryCandidates(entries.map { it.widthDp to it.heightDp })
        }
        val choice = AppColumnRolling.chooseColumn(
            entrySets = sets,
            appCount = 100,
            emptyBytes = 244_204,
            emptyEntryCount = 13,
            itemOverheadBytes = 800,
            bitmapParcelPerApp40 = 200,
            density = 3.0f,
        )
        assertTrue(
            "entrySetIndex=${choice.entrySetIndex}",
            choice.entrySetIndex >= 1,
        )
        val chosenEntries = sets[choice.entrySetIndex]
        assertSelectionCriteria(choice, 100, chosenEntries)
    }

    @Test
    fun chooseColumnWithNoAppsBuildsNothing() {
        val choice = AppColumnRolling.chooseColumn(
            entrySets = listOf(twoSizes),
            appCount = 0,
            emptyBytes = 62_478,
            emptyEntryCount = 2,
            itemOverheadBytes = 800,
            bitmapParcelPerApp40 = 200,
            density = 3.0f,
        )
        assertEquals(listOf(0, 0), choice.lapsPerEntry)
        assertEquals(0, choice.entrySetIndex)
        assertEquals(0, choice.budgetIndex)
    }

    @Test
    fun shouldResetScrollOnlyWhenSignatureChanges() {
        val s = sig(listOf("com.example.a/.Main"))
        assertTrue(AppColumnRolling.shouldResetScroll(null, s))
        assertFalse(AppColumnRolling.shouldResetScroll(s, s))
        assertTrue(AppColumnRolling.shouldResetScroll(s, sig(listOf("com.example.b/.Main"))))
    }
}
