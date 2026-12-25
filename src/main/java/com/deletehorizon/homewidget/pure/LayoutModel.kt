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

    // Conservative text metrics for the row budget: Roboto line height is
    // ~1.2x the font size; 1.5 leaves headroom for font padding/shadow frames.
    private const val LINE_HEIGHT_FACTOR = 1.5
    private const val SHADOW_OFFSET_DP = 2.0
    private const val HEADER_SP = 15f
    private const val SECTION_MARGIN_DP = 10.0
    private const val DETAIL_TOP_MARGIN_DP = 2.0

    /** App shortcut column shows only at or above this widget width. */
    const val APP_COLUMN_MIN_WIDTH_DP = 300.0

    /** Height charged per app icon slot (48dp touch target). */
    const val APP_ICON_SLOT_DP = 48.0

    /** Height charged for the trailing "전체 앱" button. */
    const val ALL_APPS_BUTTON_DP = 48.0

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
     * the number of schedule rows is derived at render time by
     * [scheduleRowBudget] from the height actually left after the fixed lines.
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
     * schedule row budget itself is computed from the scaled text sizes by
     * [scheduleRowBudget], so it shrinks on its own at large font scales.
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

    /** Everything the schedule row budget needs to know about the rest of the widget. */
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
     * How many schedule display rows (items, day headers and the overflow line
     * all count) fit between the fixed lines of a widget of this height.
     * Conservative by construction: line heights use a generous factor, the
     * tallest row (a day header) is the unit every row is charged at, and the
     * result is floored, so an ambiguous height yields one row less rather
     * than a clipped one. Capped at [MAX_SCHEDULE_SLOTS] layout slots.
     *
     * On the unfolded layout the schedule lives in its own column, so only the
     * outer margins and the schedule section margin compete with it; on the
     * single-column layouts the date/weather section is charged. (The app
     * shortcut column sits beside the schedule, so it does not reduce the
     * row budget; it only narrows the schedule width, where titles ellipsize.)
     */
    fun scheduleRowBudget(input: ScheduleSpaceInput): Int {
        if (!input.showSchedule || input.heightDp <= 0.0) return 0
        val scale = input.fontScale.coerceAtLeast(0.1f) * textScale(input.textSize)
        fun frameHeightDp(sp: Float): Double = sp * scale * LINE_HEIGHT_FACTOR + SHADOW_OFFSET_DP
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
        val rowUnitDp = frameHeightDp(HEADER_SP)
        val available = input.heightDp - fixed
        if (available < rowUnitDp) return 0
        return kotlin.math.floor(available / rowUnitDp).toInt()
            .coerceIn(0, MAX_SCHEDULE_SLOTS)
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
        var height = frameHeightDp(if (compact) 14f else 28f)
        if (bannerVisible) height += frameHeightDp(13.5f)
        if (weatherRowVisible) {
            val iconDp = if (compact) 14.0 else 22.0
            height += maxOf(iconDp, frameHeightDp(bodySp))
        }
        if (weatherDetailVisible) height += DETAIL_TOP_MARGIN_DP + frameHeightDp(bodySp)
        return height
    }

    /** Inputs for the right-hand app shortcut column plan. */
    data class AppColumnInput(
        val kind: LayoutKind,
        val widthDp: Double,
        val heightDp: Double,
        val fontScale: Float = 1f,
        val textSize: TextSizeSetting = TextSizeSetting.NORMAL,
        val marginDp: Int = 20,
        /** The user-facing "앱 바로가기" display toggle. */
        val enabled: Boolean = true,
        val showDateWeather: Boolean = true,
        val bannerVisible: Boolean = false,
        val weatherRowVisible: Boolean = false,
        val weatherDetailVisible: Boolean = false,
        /** Number of selected shortcut apps (before render-time skipping). */
        val selectedCount: Int = 0,
    )

    data class AppColumnPlan(val visible: Boolean, val iconCount: Int)

    /**
     * Whether the app column shows and how many of its icon slots are filled.
     * The column is only for widgets at least [APP_COLUMN_MIN_WIDTH_DP] wide;
     * when the height is short the icon count shrinks first and the
     * "전체 앱" button (charged [ALL_APPS_BUTTON_DP]) always remains last.
     * With nothing selected the button alone shows.
     */
    fun appShortcutsPlan(input: AppColumnInput): AppColumnPlan {
        if (!input.enabled || input.widthDp < APP_COLUMN_MIN_WIDTH_DP || input.heightDp <= 0.0) {
            return AppColumnPlan(visible = false, iconCount = 0)
        }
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
        val available = input.heightDp - fixed
        if (available < ALL_APPS_BUTTON_DP) return AppColumnPlan(visible = false, iconCount = 0)
        val byHeight = kotlin.math.floor((available - ALL_APPS_BUTTON_DP) / APP_ICON_SLOT_DP).toInt()
        val count = minOf(byHeight, input.selectedCount, AppShortcutLogic.MAX_APP_SHORTCUTS)
            .coerceAtLeast(0)
        return AppColumnPlan(visible = true, iconCount = count)
    }

    fun textScale(setting: TextSizeSetting): Float = when (setting) {
        TextSizeSetting.SMALL -> 0.85f
        TextSizeSetting.NORMAL -> 1.0f
        TextSizeSetting.LARGE -> 1.15f
    }
}
