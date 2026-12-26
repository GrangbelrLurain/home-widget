package com.deletehorizon.homewidget.pure

import java.security.MessageDigest

/**
 * Finite rolling for the right-side app column.
 *
 * RemoteViews has no real circular collection, so the same app order is
 * repeated as one finite [android.widget.RemoteViews.RemoteCollectionItems]
 * list (whole laps only). [Budget] steps first cut the repeated cell
 * count (target ~120 cells, then ~60, then exactly the minimum laps,
 * then a single lap) and only then the icon resolution (40dp down to
 * 24dp, never below). The renderer picks a step arithmetically from one
 * probe item and one empty-widget measurement, builds it once, and only
 * steps down further when the built RemoteViews exceeds its budgets.
 * There is deliberately no "drop the list" step: while at least one app
 * is registered the list always carries at least one lap; when even the
 * last step is too big the fallback entry count is reduced instead.
 */
object AppColumnRolling {

    /** Approximate total-cell target of the richest step. */
    const val TARGET_CELLS = 120

    /** Second-step total-cell target. */
    const val TARGET_CELLS_REDUCED = 60

    /** Minimum laps whenever rolling at the richer steps. */
    const val MIN_REPEATS = 3

    /** Smallest lap boundary used as the initial scroll start (cells). */
    const val MIN_START_CELLS = 24

    const val ICON_SIZE_MAX_DP = 40
    const val ICON_SIZE_MIN_DP = 24

    /**
     * Parcel budget for the whole responsive RemoteViews, checked with
     * Parcel.dataSize() (never the marshall call). Kept below the ~1MB Binder
     * transaction limit with headroom for the host process.
     */
    const val MAX_RESPONSIVE_PARCEL_BYTES = 900_000

    /**
     * Bitmap-memory budget: the summed byteCount of the unique bitmaps
     * actually inserted (shared across laps and size entries), checked
     * separately from the parcel size.
     */
    const val MAX_BITMAP_MEMORY_BYTES = 3_000_000

    /**
     * One degradation step. [minRepeats] is the lap floor (3 while
     * rolling, 1 for the single-lap steps); [targetCells] 0 means "floor
     * only". Cells are always cut before icon size.
     */
    data class Budget(
        val minRepeats: Int,
        val targetCells: Int,
        val iconSizeDp: Int,
    )

    val BUDGET_STEPS: List<Budget> = listOf(
        Budget(minRepeats = MIN_REPEATS, targetCells = TARGET_CELLS, iconSizeDp = 40),
        Budget(minRepeats = MIN_REPEATS, targetCells = TARGET_CELLS_REDUCED, iconSizeDp = 40),
        Budget(minRepeats = MIN_REPEATS, targetCells = 0, iconSizeDp = 40),
        Budget(minRepeats = 1, targetCells = 0, iconSizeDp = 40),
        Budget(minRepeats = 1, targetCells = 0, iconSizeDp = 32),
        Budget(minRepeats = 1, targetCells = 0, iconSizeDp = 24),
    )

    /**
     * Whole laps to build for one entry: a single lap when every app
     * fits that entry's visible cells, otherwise [budget]'s rolled laps.
     * Zero apps (and the 0/0 probe budget) build no items.
     */
    fun repeatCount(appCount: Int, visibleCells: Int, budget: Budget): Int {
        if (appCount <= 0) return 0
        // Probe-only budget (0,0): measure an empty column.
        if (budget.minRepeats <= 0 && budget.targetCells <= 0) return 0
        if (visibleCells > 0 && appCount <= visibleCells) return 1
        val byTarget = if (budget.targetCells > 0) {
            (budget.targetCells + appCount - 1) / appCount
        } else {
            1
        }
        return maxOf(budget.minRepeats, byTarget)
    }

    fun totalCells(appCount: Int, visibleCells: Int, budget: Budget): Int =
        appCount * repeatCount(appCount, visibleCells, budget)

    /**
     * Initial scroll start: the first lap boundary at or past
     * [MIN_START_CELLS] cells, kept at least one full lap before the end
     * so usable scrolling remains in both directions. A single lap
     * starts at 0.
     */
    fun startPosition(appCount: Int, totalCells: Int): Int {
        if (appCount <= 0 || totalCells <= appCount) return 0
        val firstPastMin = ((MIN_START_CELLS + appCount - 1) / appCount) * appCount
        val lastWithLapBehind = totalCells - appCount
        return minOf(firstPastMin, lastWithLapBehind).coerceAtLeast(0)
    }

    /**
     * Target handed to setScrollPosition. That call smooth-scrolls the
     * target item to the bottom edge, so to land [start] at the top the
     * target is the last visible cell of the first screenful.
     */
    fun scrollTarget(startPosition: Int, visibleCells: Int, totalCells: Int): Int {
        if (totalCells <= 0) return 0
        val wanted = startPosition + visibleCells.coerceAtLeast(1) - 1
        return minOf(wanted, totalCells - 1).coerceAtLeast(startPosition)
    }

    /**
     * Stable identity of one widget entry's app column: widget id, entry
     * size, outer margin, shortcut visibility, the chosen lap count and
     * the ordered resolved app components. The renderer compares this
     * against the last successfully applied signature to decide whether
     * the scroll position resets to the start boundary; the signature is
     * persisted only after updateAppWidget succeeds.
     */
    fun signature(
        widgetId: Int,
        widthDp: Double,
        heightDp: Double,
        marginDp: Int,
        shortcutsShown: Boolean,
        repeats: Int,
        components: List<String>,
    ): String {
        val raw = buildString {
            append(widgetId)
            append('@')
            append(widthDp.toInt())
            append('x')
            append(heightDp.toInt())
            append("|m=")
            append(marginDp)
            append("|s=")
            append(if (shortcutsShown) 1 else 0)
            append("|r=")
            append(repeats)
            for (component in components) {
                append('\n')
                append(component)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun shouldResetScroll(previousSignature: String?, currentSignature: String): Boolean =
        previousSignature != currentSignature

    /** One responsive entry as the column selector sees it. */
    data class EntryCandidate(
        val widthDp: Double,
        val heightDp: Double,
        val visibleCells: Int,
        val columnVisible: Boolean,
    )

    /**
     * Chosen column configuration: the entry set and budget step to build,
     * the per-entry lap counts they imply, and the parcel/bitmap estimates
     * behind the choice.
     */
    data class ColumnChoice(
        val budget: Budget,
        val budgetIndex: Int,
        val entrySetIndex: Int,
        val lapsPerEntry: List<Int>,
        val estimatedParcelBytes: Int,
        val estimatedBitmapBytes: Int,
    )

    /**
     * Pure step selection. Inputs are probe measurements (empty-widget
     * parcel size over [emptyEntryCount] entries, marginal per-item
     * overhead, per-app bitmap parcel share at 40dp) plus the entry sets
     * richest-first. Returns the first candidate (entry set, then budget
     * step) whose estimates fit both budgets, or the leanest candidate
     * when none fits - laps for visible entries are always at least 1
     * while apps are registered, so selection never drops the list.
     */
    fun chooseColumn(
        entrySets: List<List<EntryCandidate>>,
        appCount: Int,
        emptyBytes: Int,
        emptyEntryCount: Int,
        itemOverheadBytes: Int,
        bitmapParcelPerApp40: Int,
        density: Float,
    ): ColumnChoice {
        val entryCount = emptyEntryCount.coerceAtLeast(1)
        fun lapsFor(entries: List<EntryCandidate>, budget: Budget): List<Int> =
            entries.map { entry ->
                if (!entry.columnVisible) 0 else repeatCount(appCount, entry.visibleCells, budget)
            }
        fun estimates(
            entries: List<EntryCandidate>,
            budget: Budget,
        ): Triple<Int, Int, List<Int>> {
            val laps = lapsFor(entries, budget)
            val base = (emptyBytes.toLong() * entries.size / entryCount).toInt()
            val iconScale = (budget.iconSizeDp / 40.0).let { it * it }
            val bitmapParcel = (appCount * maxOf(64.0, bitmapParcelPerApp40 * iconScale)).toInt()
            val items = laps.sum() * appCount
            val parcelEst = base + bitmapParcel + items * itemOverheadBytes
            val iconPx = (budget.iconSizeDp * density).toInt().coerceAtLeast(1)
            val bitmapMemEst = appCount * iconPx * iconPx * 4
            return Triple(parcelEst, bitmapMemEst, laps)
        }
        entrySets.forEachIndexed { setIndex, entries ->
            BUDGET_STEPS.forEachIndexed { budgetIndex, budget ->
                val (parcelEst, bitmapMemEst, laps) = estimates(entries, budget)
                if (parcelEst <= MAX_RESPONSIVE_PARCEL_BYTES &&
                    bitmapMemEst <= MAX_BITMAP_MEMORY_BYTES
                ) {
                    return ColumnChoice(budget, budgetIndex, setIndex, laps, parcelEst, bitmapMemEst)
                }
            }
        }
        // Nothing fits the estimates: take the leanest candidate as-is.
        val lastSet = entrySets.lastIndex
        val lastBudget = BUDGET_STEPS.lastIndex
        val (parcelEst, bitmapMemEst, laps) = estimates(entrySets[lastSet], BUDGET_STEPS[lastBudget])
        return ColumnChoice(
            BUDGET_STEPS[lastBudget], lastBudget, lastSet, laps, parcelEst, bitmapMemEst,
        )
    }
}
