package com.deletehorizon.homewidget.pure

enum class LayoutKind { COMPACT, COVER, TALL, UNFOLDED }

data class LayoutSpec(
    val kind: LayoutKind,
    /** Max schedule items shown (day headers and the overflow line are extra slots). */
    val scheduleRows: Int,
    /** Show the one-line bots summary. */
    val showBotsLine: Boolean = true,
    /** Show the usage + 갱신 line (with the refresh button). */
    val showUsageLine: Boolean = true,
    /** Show the second weather line (today's high/low + PM grades). */
    val showWeatherDetail: Boolean = true,
    val widthDp: Double = 0.0,
    val heightDp: Double = 0.0,
)

/** One responsive-size key: a MINIMUM size. The launcher picks the largest entry that fits. */
data class SizeEntry(val widthDp: Double, val heightDp: Double)

/** Pure size -> layout mapping, shared by the responsive RemoteViews map and tests. */
object LayoutModel {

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

    /** Row counts are derived from the key height so every entry fits at its own size. */
    fun specForSize(widthDp: Double, heightDp: Double, fontScale: Float = 1f): LayoutSpec {
        val kind = kindForSize(widthDp, heightDp)
        var spec = when (kind) {
            LayoutKind.COMPACT -> when {
                heightDp < 80.0 -> LayoutSpec(
                    kind, scheduleRows = 0, showBotsLine = false, showUsageLine = false,
                    showWeatherDetail = false,
                )
                heightDp < 150.0 -> LayoutSpec(
                    kind, scheduleRows = 1, showBotsLine = false, showUsageLine = false,
                    showWeatherDetail = false,
                )
                else -> LayoutSpec(
                    kind, scheduleRows = 2, showBotsLine = true, showUsageLine = false,
                    showWeatherDetail = heightDp >= 350.0,
                )
            }
            // Cover screen: at most 3 schedule items in total, then "외 N개".
            LayoutKind.COVER -> when {
                heightDp < 300.0 -> LayoutSpec(
                    kind, scheduleRows = 1, showBotsLine = true, showUsageLine = false,
                    showWeatherDetail = false,
                )
                // The 300dp-high entry cannot also hold the detail line at its
                // key size (it clips the usage line), so the detail line only
                // joins from 350dp up; schedule rows stay at 3 from 300dp.
                else -> LayoutSpec(
                    kind, scheduleRows = 3, showBotsLine = true, showUsageLine = true,
                    showWeatherDetail = heightDp >= 350.0,
                )
            }
            LayoutKind.TALL -> LayoutSpec(
                kind, scheduleRows = 3, showBotsLine = true, showUsageLine = true,
                showWeatherDetail = true,
            )
            LayoutKind.UNFOLDED -> when {
                heightDp < 350.0 -> LayoutSpec(
                    kind, scheduleRows = 3, showBotsLine = true, showUsageLine = true,
                    showWeatherDetail = false,
                )
                heightDp < 550.0 -> LayoutSpec(
                    kind, scheduleRows = 5, showBotsLine = true, showUsageLine = true,
                    showWeatherDetail = true,
                )
                heightDp < 700.0 -> LayoutSpec(
                    kind, scheduleRows = 6, showBotsLine = true, showUsageLine = true,
                    showWeatherDetail = true,
                )
                else -> LayoutSpec(
                    kind, scheduleRows = 7, showBotsLine = true, showUsageLine = true,
                    showWeatherDetail = true,
                )
            }
        }
        return adjustForFontScale(spec.copy(widthDp = widthDp, heightDp = heightDp), fontScale)
    }

    /**
     * At large font scales, scale the schedule item count down so entries still
     * fit at their key size; short entries also lose the weather detail line,
     * then the usage line, then the bots line. At normal font scale nothing is
     * dropped, so schedule rows on entries 300dp high and up are unchanged.
     */
    fun adjustForFontScale(spec: LayoutSpec, fontScale: Float): LayoutSpec =
        if (fontScale > 1.15f) {
            val scaledRows = if (spec.scheduleRows <= 0) 0
            else maxOf(1, kotlin.math.floor(spec.scheduleRows / fontScale).toInt())
            val short = spec.heightDp in 1.0..300.0
            spec.copy(
                // The tiniest entries cannot fit a grouped schedule at this scale.
                scheduleRows = if (spec.heightDp in 1.0..150.0) 0 else scaledRows,
                showUsageLine = spec.showUsageLine && !short,
                showBotsLine = spec.showBotsLine && spec.heightDp !in 1.0..200.0,
                // Keep the detail line only where the extra line still fits.
                showWeatherDetail = spec.showWeatherDetail &&
                    spec.heightDp !in 1.0..<450.0,
            )
        } else {
            spec
        }

    fun textScale(setting: TextSizeSetting): Float = when (setting) {
        TextSizeSetting.SMALL -> 0.85f
        TextSizeSetting.NORMAL -> 1.0f
        TextSizeSetting.LARGE -> 1.15f
    }
}
