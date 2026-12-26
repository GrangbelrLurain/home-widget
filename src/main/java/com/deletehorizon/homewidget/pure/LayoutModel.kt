package com.deletehorizon.homewidget.pure

enum class LayoutKind { COMPACT, COVER, TALL, UNFOLDED }

data class LayoutSpec(
    val kind: LayoutKind,
    /** Show the second weather line (today's high/low + PM grades). */
    val showWeatherDetail: Boolean = true,
    val widthDp: Double = 0.0,
    val heightDp: Double = 0.0,
)

/** One responsive-size key: a MINIMUM size. The launcher picks the largest entry that fits. */
data class SizeEntry(val widthDp: Double, val heightDp: Double)

/** Pure size -> layout mapping, shared by the responsive RemoteViews map and tests. */
object LayoutModel {

    /**
     * Schedule row slots present in every widget layout. Enough to fill a
     * ~900dp-high widget at normal text size; taller widgets simply stop at
     * this cap (the rest of the items stay behind the overflow line).
     */
    const val MAX_SCHEDULE_SLOTS = 48

    /** RemoteViews size-map limit. */
    const val MAX_RESPONSIVE_ENTRIES = 16

    // Conservative text metrics for the height fitting: Roboto line height is
    // ~1.2x the font size; 1.5 leaves headroom for font padding/shadow frames.
    private const val LINE_HEIGHT_FACTOR = 1.5
    private const val SHADOW_OFFSET_DP = 2.0
    private const val HEADER_SP = 15f
    private const val OVERFLOW_SP = 13.5f
    private const val SECTION_MARGIN_DP = 10.0
    private const val DETAIL_TOP_MARGIN_DP = 2.0

    /** Gap above every day header except the first displayed row. */
    const val HEADER_GAP_DP = 8.0

    /** The right-side app column shows only at or above this widget width. */
    const val APP_COLUMN_MIN_WIDTH_DP = 300.0

    /** Width of the vertical app column at the widget's right edge. */
    const val APP_COLUMN_WIDTH_DP = 56.0

    /** Gap between the main content and the app column (column marginStart). */
    const val APP_COLUMN_GAP_DP = 8.0

    /** Height of one app-column cell (48dp touch target, icon 40dp inside). */
    const val APP_CELL_HEIGHT_DP = 48.0

    /** Icon size inside one app-column cell. */
    const val APP_ICON_SIZE_DP = 40.0

    /** App cells (in addition to the always-visible all-apps cell) that must fit. */
    const val APP_COLUMN_MIN_CELLS = 2

    fun kindForSize(widthDp: Double, heightDp: Double): LayoutKind = when {
        widthDp >= 600.0 -> LayoutKind.UNFOLDED
        heightDp >= 650.0 -> LayoutKind.TALL
        widthDp >= 300.0 -> LayoutKind.COVER
        else -> LayoutKind.COMPACT
    }

    /**
     * Minimum-size keys: widths 110/300/600 with several height steps each, so any
     * realistic widget (e.g. 360dp cover, 750x700 unfolded) still finds an entry that fits.
     */
    val entries: List<SizeEntry> = listOf(
        SizeEntry(110.0, 55.0),
        SizeEntry(110.0, 110.0),
        SizeEntry(110.0, 200.0),
        SizeEntry(300.0, 200.0),
        SizeEntry(300.0, 300.0),
        SizeEntry(300.0, 450.0),
        SizeEntry(300.0, 650.0),
        SizeEntry(300.0, 800.0),
        SizeEntry(600.0, 250.0),
        SizeEntry(600.0, 400.0),
        SizeEntry(600.0, 550.0),
        SizeEntry(600.0, 700.0),
        SizeEntry(600.0, 800.0),
    )

    /**
     * Fallback entry sets from richest to leanest. The renderer drops to a
     * leaner set only when the full set cannot carry the app column list
     * within budget (launcher-reported sizes never use these subsets).
     * Every set keeps a compact entry and unfolded entries so small and
     * large widgets still resolve to a fitting layout.
     */
    val fallbackEntrySubsets: List<List<SizeEntry>> = listOf(
        entries,
        listOf(
            SizeEntry(110.0, 55.0),
            SizeEntry(300.0, 200.0),
            SizeEntry(300.0, 450.0),
            SizeEntry(300.0, 800.0),
            SizeEntry(600.0, 400.0),
            SizeEntry(600.0, 800.0),
        ),
        listOf(
            SizeEntry(110.0, 55.0),
            SizeEntry(300.0, 200.0),
            SizeEntry(300.0, 800.0),
            // 600x550 (not 600x800) so a 750x700 unfolded widget still
            // resolves to an unfolded entry in the leanest fallback set.
            SizeEntry(600.0, 550.0),
        ),
    )

    /** Largest entry that fits inside (widthDp x heightDp); the smallest entry if none fits. */
    fun entryForSize(widthDp: Double, heightDp: Double): SizeEntry {
        val fitting = entries.filter { it.widthDp <= widthDp && it.heightDp <= heightDp }
        return fitting.maxWithOrNull(
            compareBy<SizeEntry> { it.widthDp * it.heightDp }.thenBy { it.heightDp }
        ) ?: entries.first()
    }

    fun specFor(kind: LayoutKind): LayoutSpec = when (kind) {
        LayoutKind.COMPACT -> specForSize(180.0, 110.0)
        LayoutKind.COVER -> specForSize(380.0, 420.0)
        LayoutKind.TALL -> specForSize(400.0, 820.0)
        LayoutKind.UNFOLDED -> specForSize(740.0, 800.0)
    }

    /**
     * Which fixed lines are shown at this size. There is no fixed schedule cap:
     * the schedule rows are fitted at render time by height, from the height
     * actually left after the fixed lines ([scheduleAvailableHeightDp]).
     */
    fun specForSize(widthDp: Double, heightDp: Double, fontScale: Float = 1f): LayoutSpec {
        val kind = kindForSize(widthDp, heightDp)
        val spec = when (kind) {
            LayoutKind.COMPACT -> when {
                heightDp < 150.0 -> LayoutSpec(
                    kind, showWeatherDetail = false,
                )
                else -> LayoutSpec(
                    kind, showWeatherDetail = heightDp >= 350.0,
                )
            }
            LayoutKind.COVER -> when {
                heightDp < 300.0 -> LayoutSpec(
                    kind, showWeatherDetail = false,
                )
                // Short-entry rule: the detail line only joins from 350dp up.
                else -> LayoutSpec(
                    kind, showWeatherDetail = heightDp >= 350.0,
                )
            }
            LayoutKind.TALL -> LayoutSpec(
                kind, showWeatherDetail = true,
            )
            LayoutKind.UNFOLDED -> LayoutSpec(
                kind, showWeatherDetail = heightDp >= 350.0,
            )
        }
        return adjustForFontScale(spec.copy(widthDp = widthDp, heightDp = heightDp), fontScale)
    }

    /**
     * At large font scales, short entries lose the weather detail line. The
     * schedule height fitting itself uses the scaled text sizes (see
     * [scheduleRowHeights]), so fewer rows fit on their own at large scales.
     */
    fun adjustForFontScale(spec: LayoutSpec, fontScale: Float): LayoutSpec =
        if (fontScale > 1.15f) {
            spec.copy(
                // Keep the detail line only where the extra line still fits.
                showWeatherDetail = spec.showWeatherDetail &&
                    spec.heightDp !in 1.0..<450.0,
            )
        } else {
            spec
        }

    /** Effective outer margin (dp) for an entry height and the user's margin setting. */
    fun effectiveMarginDp(heightDp: Double, marginDp: Int): Int {
        val cap = when {
            heightDp <= 0.0 -> marginDp
            heightDp <= 150.0 -> 4
            heightDp <= 200.0 -> 8
            heightDp <= 300.0 -> 12
            heightDp <= 450.0 -> 16
            else -> marginDp
        }
        return minOf(marginDp, cap)
    }

    /**
     * Sizes to build responsive RemoteViews for: the launcher-reported actual
     * sizes (OPTION_APPWIDGET_SIZES) when present, otherwise the fallback
     * minimum-size [entries]. Duplicates are collapsed, non-positive sizes are
     * dropped, and the result is capped at the RemoteViews map limit of 16 by
     * evenly sampling the sorted sizes (extremes always kept).
     */
    fun sizesForResponsive(requested: List<SizeEntry>?): List<SizeEntry> {
        val clean = requested.orEmpty()
            .filter { it.widthDp > 0.0 && it.heightDp > 0.0 }
            .distinct()
            .sortedWith(compareBy<SizeEntry> { it.widthDp }.thenBy { it.heightDp })
        if (clean.isEmpty()) return entries
        if (clean.size <= MAX_RESPONSIVE_ENTRIES) return clean
        val indices = (0 until MAX_RESPONSIVE_ENTRIES).map { i ->
            kotlin.math.round(i.toDouble() * (clean.size - 1) / (MAX_RESPONSIVE_ENTRIES - 1)).toInt()
        }.distinct()
        return indices.map { clean[it] }
    }

    /** Everything the schedule height fitting needs to know about the rest of the widget. */
    data class ScheduleSpaceInput(
        val kind: LayoutKind,
        val widthDp: Double = 0.0,
        val heightDp: Double,
        val fontScale: Float = 1f,
        val textSize: TextSizeSetting = TextSizeSetting.NORMAL,
        val marginDp: Int = 20,
        val showSchedule: Boolean = true,
        /** The whole date/weather section is on. */
        val showDateWeather: Boolean = true,
        val bannerVisible: Boolean = false,
        val weatherRowVisible: Boolean = false,
        val weatherDetailVisible: Boolean = false,
    )

    /**
     * Height (dp) available to the schedule display rows: the widget height
     * minus the outer margins, the schedule section margin and the
     * date/weather section (single-column layouts only). The app column
     * stands beside the content at the right edge, so it charges no height
     * (the old bottom row used to charge its 56dp here). Conservative by
     * construction (the line-height factor leaves headroom), so rows fitted
     * into this height are never clipped.
     * [ScheduleLogic.displayRowsWithinHeight] picks the item set whose summed
     * row heights fit inside it.
     */
    fun scheduleAvailableHeightDp(input: ScheduleSpaceInput): Double {
        if (!input.showSchedule || input.heightDp <= 0.0) return 0.0
        val scale = input.fontScale.coerceAtLeast(0.1f) * textScale(input.textSize)
        val margin = effectiveMarginDp(input.heightDp, input.marginDp).toDouble()
        var fixed = 2.0 * margin + SECTION_MARGIN_DP
        if (input.kind != LayoutKind.UNFOLDED && input.showDateWeather) {
            fixed += dateSectionHeightDp(
                kind = input.kind,
                scale = scale,
                bannerVisible = input.bannerVisible,
                weatherRowVisible = input.weatherRowVisible,
                weatherDetailVisible = input.weatherDetailVisible,
            )
        }
        return (input.heightDp - fixed).coerceAtLeast(0.0)
    }

    /** Conservative per-row heights (dp) for the schedule height fitting. */
    fun scheduleRowHeights(input: ScheduleSpaceInput): ScheduleLogic.RowHeights {
        val scale = input.fontScale.coerceAtLeast(0.1f) * textScale(input.textSize)
        return rowHeights(input.kind, scale)
    }

    private fun rowHeights(kind: LayoutKind, scale: Float): ScheduleLogic.RowHeights {
        fun frameHeightDp(sp: Float): Double = sp * scale * LINE_HEIGHT_FACTOR + SHADOW_OFFSET_DP
        val bodySp = if (kind == LayoutKind.COMPACT) 13.5f else 14f
        return ScheduleLogic.RowHeights(
            headerDp = frameHeightDp(HEADER_SP),
            headerGapDp = HEADER_GAP_DP,
            itemDp = frameHeightDp(bodySp),
            // The next item's time and title are 2sp larger.
            nextItemDp = frameHeightDp(bodySp + 2f),
            overflowDp = frameHeightDp(OVERFLOW_SP),
        )
    }

    private fun dateSectionHeightDp(
        kind: LayoutKind,
        scale: Float,
        bannerVisible: Boolean,
        weatherRowVisible: Boolean,
        weatherDetailVisible: Boolean,
    ): Double {
        fun frameHeightDp(sp: Float): Double = sp * scale * LINE_HEIGHT_FACTOR + SHADOW_OFFSET_DP
        val compact = kind == LayoutKind.COMPACT
        val bodySp = if (compact) 13.5f else 14f
        val dateSp = when {
            compact -> 14f
            kind == LayoutKind.UNFOLDED -> 22f
            else -> 28f
        }
        var height = frameHeightDp(dateSp)
        if (bannerVisible) height += frameHeightDp(13.5f)
        if (weatherRowVisible) {
            val iconDp = if (compact) 14.0 else 22.0
            height += maxOf(iconDp, frameHeightDp(bodySp))
        }
        if (weatherDetailVisible) height += DETAIL_TOP_MARGIN_DP + frameHeightDp(bodySp)
        return height
    }

    /** Inputs for the right-side app column plan. */
    data class AppColumnInput(
        val widthDp: Double,
        val heightDp: Double,
        val marginDp: Int = 20,
        /** The user-facing "앱 바로가기" display toggle. */
        val enabled: Boolean = true,
    )

    /**
     * [visibleCells] is how many app cells fit on screen (the fixed
     * "전체 앱" cell below the list is not counted). It drives the rolling
     * repeat calculation (see [AppColumnRolling]).
     */
    data class AppColumnPlan(val visible: Boolean, val visibleCells: Int)

    /**
     * Whether the vertical app column at the right edge shows, in every
     * layout kind (same position everywhere). It shows only for widgets at
     * least [APP_COLUMN_MIN_WIDTH_DP] wide, and only when the inner height
     * (widget height minus the effective outer margins) fits at least
     * [APP_COLUMN_MIN_CELLS] app cells plus the fixed all-apps cell. The
     * column stands beside the content, so fixed text lines and the
     * schedule do not consume its height.
     */
    fun appColumnPlan(input: AppColumnInput): AppColumnPlan {
        if (!input.enabled || input.widthDp < APP_COLUMN_MIN_WIDTH_DP || input.heightDp <= 0.0) {
            return AppColumnPlan(visible = false, visibleCells = 0)
        }
        val margin = effectiveMarginDp(input.heightDp, input.marginDp).toDouble()
        val innerHeightDp = input.heightDp - 2.0 * margin
        val fittingCells = kotlin.math.floor(innerHeightDp / APP_CELL_HEIGHT_DP).toInt()
        val appCells = fittingCells - 1
        if (appCells < APP_COLUMN_MIN_CELLS) {
            return AppColumnPlan(visible = false, visibleCells = 0)
        }
        return AppColumnPlan(visible = true, visibleCells = appCells)
    }

    fun textScale(setting: TextSizeSetting): Float = when (setting) {
        TextSizeSetting.SMALL -> 0.85f
        TextSizeSetting.NORMAL -> 1.0f
        TextSizeSetting.LARGE -> 1.15f
    }
}
