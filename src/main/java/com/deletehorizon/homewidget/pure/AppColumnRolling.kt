package com.deletehorizon.homewidget.pure

import java.security.MessageDigest

/**
 * Infinite-feeling vertical rolling for the right-side app column.
 *
 * RemoteViews has no real circular collection, so the same app order is
 * repeated as one finite [android.widget.RemoteViews.RemoteCollectionItems]
 * list (whole laps only). When every app already fits on screen there is a
 * single lap and no rolling. Otherwise laps are added until the total cell
 * count reaches about [TARGET_CELLS] (at least [MIN_REPEATS] laps), and the
 * initial scroll position sits at the first app of the middle lap so the
 * user can scroll both up and down for a long time before hitting an end.
 *
 * [BUDGET_STEPS] is the memory defence ladder: the widget renderer tries
 * each step in order and keeps the first whose fully built responsive
 * RemoteViews (all size entries) parcels within
 * [MAX_RESPONSIVE_PARCEL_BYTES]. The last step drops the collection items
 * entirely (column and "전체 앱" button stay), so an extreme app count can
 * never break the whole widget with an oversized parcel.
 */
object AppColumnRolling {

    /** Approximate total-cell target for the repeated finite list. */
    const val TARGET_CELLS = 300

    /** Minimum lap count whenever rolling (appCount > visibleCells). */
    const val MIN_REPEATS = 3

    /**
     * Parcel budget for the whole responsive RemoteViews. Staying well under
     * the ~1MB Binder transaction limit leaves room for the host process's
     * other transactions.
     */
    const val MAX_RESPONSIVE_PARCEL_BYTES = 800_000

    /** One degradation step: icon resolution plus repeated-list size target. */
    data class Budget(val iconSizeDp: Int, val targetCells: Int) {
        /** True when no collection items are sent at all (last-resort step). */
        val dropList: Boolean get() = targetCells <= 0
    }

    val BUDGET_STEPS: List<Budget> = listOf(
        Budget(iconSizeDp = 40, targetCells = TARGET_CELLS),
        Budget(iconSizeDp = 32, targetCells = TARGET_CELLS),
        Budget(iconSizeDp = 24, targetCells = 220),
        Budget(iconSizeDp = 18, targetCells = 160),
        Budget(iconSizeDp = 14, targetCells = 110),
        Budget(iconSizeDp = 10, targetCells = 70),
        Budget(iconSizeDp = 8, targetCells = 48),
        Budget(iconSizeDp = 6, targetCells = 36),
        Budget(iconSizeDp = 6, targetCells = 0),
    )

    /**
     * Whole laps to build. Zero apps (or a dropped list) build no items;
     * apps that fit on screen build exactly one lap; otherwise enough laps
     * to reach [targetCells] cells, always at least [MIN_REPEATS].
     */
    fun repeatCount(appCount: Int, visibleCells: Int, targetCells: Int = TARGET_CELLS): Int {
        if (appCount <= 0 || targetCells <= 0) return 0
        if (visibleCells <= 0 || appCount <= visibleCells) return 1
        val byTarget = (targetCells + appCount - 1) / appCount
        return maxOf(MIN_REPEATS, byTarget)
    }

    fun totalCells(appCount: Int, visibleCells: Int, targetCells: Int = TARGET_CELLS): Int =
        appCount * repeatCount(appCount, visibleCells, targetCells)

    /**
     * First index of the middle lap. Single-lap lists start at 0; rolling
     * lists start mid-list so both scroll directions have laps of room.
     */
    fun startPosition(appCount: Int, visibleCells: Int, targetCells: Int = TARGET_CELLS): Int {
        val repeats = repeatCount(appCount, visibleCells, targetCells)
        if (repeats <= 1) return 0
        return (repeats / 2) * appCount
    }

    /**
     * Stable identity of one widget entry's app column: widget id, entry
     * size and the ordered resolved app components. The renderer compares
     * this against the last applied signature to decide whether the scroll
     * position must be reset to the middle lap (list/order/size changed)
     * or left alone (ordinary clock/weather re-render).
     */
    fun signature(
        widgetId: Int,
        widthDp: Double,
        heightDp: Double,
        components: List<String>,
    ): String {
        val raw = buildString {
            append(widgetId)
            append('@')
            append(widthDp.toInt())
            append('x')
            append(heightDp.toInt())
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
}
