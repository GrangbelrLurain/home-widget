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

    /** Bottom app row shows only at or above this widget width. */
    const val APP_ROW_MIN_WIDTH_DP = 300.0

    /** Height of one bottom-row cell (48dp touch target). */
    const val APP_ROW_HEIGHT_DP = 48.0

    /** Gap above the bottom app row. */
    const val APP_ROW_TOP_GAP_DP = 8.0

    /** Total height charged for the bottom app row (cells + top gap). */
    const val APP_ROW_TOTAL_DP = APP_ROW_HEIGHT_DP + APP_ROW_TOP_GAP_DP

    /** Every bottom-row cell (icons plus the all-apps cell) is at least this wide. */
    const val APP_ROW_MIN_CELL_WIDTH_DP = 44.0

    /** Left-column weight share of the unfolded layout (44 : 12 : 44). */
    private const val UNFOLDED_LEFT_SHARE = 0.44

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
        /**
         * The bottom app row is shown. On single-column layouts its height is
         * subtracted from the schedule space; on the unfolded layout the row
         * lives in the left column, so the schedule column is untouched.
         */
        val appRowVisible: Boolean = false,
    )

    /**
     * Height (dp) available to the schedule display rows: the widget height
     * minus the outer margins, the schedule section margin, the date/weather
     * section (single-column layouts only) and, when shown there, the bottom
     * app row. Conservative by construction (the line-height factor leaves
     * headroom), so rows fitted into this height are never clipped.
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
        if (input.appRowVisible && input.kind != LayoutKind.UNFOLDED) {
            fixed += APP_ROW_TOTAL_DP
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

    /** Inputs for the bottom app row plan. */
    data class AppRowInput(
        val kind: LayoutKind,
        val widthDp: Double,
        val heightDp: Double,
        val fontScale: Float = 1f,
        val textSize: TextSizeSetting = TextSizeSetting.NORMAL,
        val marginDp: Int = 20,
        /** The user-facing "앱 바로가기" display toggle. */
        val enabled: Boolean = true,
        val showSchedule: Boolean = true,
        val showDateWeather: Boolean = true,
        val bannerVisible: Boolean = false,
        val weatherRowVisible: Boolean = false,
        val weatherDetailVisible: Boolean = false,
        /** Number of selected shortcut apps (before render-time skipping). */
        val selectedCount: Int = 0,
    )

    data class AppRowPlan(val visible: Boolean, val iconCount: Int)

    /**
     * Whether the bottom app row shows and how many icon cells are filled
     * (the "전체 앱" cell is always last and always remains). The row shows
     * only for widgets at least [APP_ROW_MIN_WIDTH_DP] wide and only when the
     * height holds the fixed lines, the row itself ([APP_ROW_TOTAL_DP]) and,
     * when the schedule is on, three schedule rows (a day header, a normal
     * item and the enlarged next item). The icon count is reduced so every
     * cell stays at least [APP_ROW_MIN_CELL_WIDTH_DP] wide, measured on the
     * real row width: the widget width minus the effective margins, or the
     * left column width on the unfolded layout (the row lives there).
     */
    fun appShortcutsPlan(input: AppRowInput): AppRowPlan {
        if (!input.enabled || input.widthDp < APP_ROW_MIN_WIDTH_DP || input.heightDp <= 0.0) {
            return AppRowPlan(visible = false, iconCount = 0)
        }
        val scale = input.fontScale.coerceAtLeast(0.1f) * textScale(input.textSize)
        val margin = effectiveMarginDp(input.heightDp, input.marginDp).toDouble()
        var fixed = 2.0 * margin
        if (input.kind == LayoutKind.UNFOLDED) {
            if (input.showDateWeather) {
                fixed += dateSectionHeightDp(
                    kind = input.kind,
                    scale = scale,
                    bannerVisible = input.bannerVisible,
                    weatherRowVisible = input.weatherRowVisible,
                    weatherDetailVisible = input.weatherDetailVisible,
                )
            }
        } else {
            fixed += SECTION_MARGIN_DP
            if (input.showDateWeather) {
                fixed += dateSectionHeightDp(
                    kind = input.kind,
                    scale = scale,
                    bannerVisible = input.bannerVisible,
                    weatherRowVisible = input.weatherRowVisible,
                    weatherDetailVisible = input.weatherDetailVisible,
                )
            }
        }
        var required = fixed + APP_ROW_TOTAL_DP
        if (input.showSchedule) {
            val heights = rowHeights(input.kind, scale)
            required += heights.headerDp + heights.itemDp + heights.nextItemDp
        }
        if (input.heightDp < required) return AppRowPlan(visible = false, iconCount = 0)
        val rowWidthDp = if (input.kind == LayoutKind.UNFOLDED) {
            (input.widthDp - 2.0 * margin) * UNFOLDED_LEFT_SHARE
        } else {
            input.widthDp - 2.0 * margin
        }
        if (rowWidthDp < APP_ROW_MIN_CELL_WIDTH_DP) {
            return AppRowPlan(visible = false, iconCount = 0)
        }
        val maxCells = kotlin.math.floor(rowWidthDp / APP_ROW_MIN_CELL_WIDTH_DP).toInt()
        val count = minOf(
            maxCells - 1,
            input.selectedCount,
            AppShortcutLogic.MAX_APP_SHORTCUTS,
        ).coerceAtLeast(0)
        return AppRowPlan(visible = true, iconCount = count)
    }

    fun textScale(setting: TextSizeSetting): Float = when (setting) {
        TextSizeSetting.SMALL -> 0.85f
        TextSizeSetting.NORMAL -> 1.0f
        TextSizeSetting.LARGE -> 1.15f
    }
}
