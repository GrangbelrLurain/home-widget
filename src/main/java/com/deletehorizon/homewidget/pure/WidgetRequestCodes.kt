package com.deletehorizon.homewidget.pure

/**
 * PendingIntent request-code allocation.
 *
 * Fixed broadcast codes (event alarm, refresh expiry) live in the low
 * reserved range. Every widget-owned code lives in that widget's own block
 * `BASE + widgetId * SPACING + offset`, where every offset used below is
 * smaller than [SPACING], so blocks for different widget ids never overlap
 * each other or the fixed codes (for the id range guarded by [MAX_WIDGET_ID],
 * far above any id the system assigns in practice).
 */
object WidgetRequestCodes {

    const val EVENT_ALARM = 1
    const val REFRESH_EXPIRY = 2

    const val BASE = 10_000
    const val SPACING = 128

    /** Largest widget id whose block cannot overflow an Int at this spacing. */
    const val MAX_WIDGET_ID = 16_000_000

    // Per-widget offsets (all < SPACING).
    const val OFFSET_CLOCK = 1
    const val OFFSET_WEATHER = 2
    const val OFFSET_REFRESH = 4
    const val OFFSET_BANNER = 8
    const val OFFSET_ATTRIBUTION = 9
    const val OFFSET_FIRST_SLOT = 10 // slots use OFFSET_FIRST_SLOT + slot (1..48)
    const val MAX_SLOT = 48
    const val OFFSET_SCHEDULE_EMPTY = 60
    const val OFFSET_ALL_APPS = 77

    /** Mutable template PendingIntent for the app column collection. */
    const val OFFSET_APP_COLUMN_TEMPLATE = 78

    /** Largest offset ever handed out inside a widget block. */
    const val MAX_OFFSET = OFFSET_APP_COLUMN_TEMPLATE

    fun base(widgetId: Int): Int {
        val id = widgetId.coerceIn(0, MAX_WIDGET_ID)
        return BASE + id * SPACING
    }

    fun slot(widgetId: Int, slot: Int): Int = base(widgetId) + OFFSET_FIRST_SLOT + slot

    fun appColumnTemplate(widgetId: Int): Int = base(widgetId) + OFFSET_APP_COLUMN_TEMPLATE

    fun allApps(widgetId: Int): Int = base(widgetId) + OFFSET_ALL_APPS
}
