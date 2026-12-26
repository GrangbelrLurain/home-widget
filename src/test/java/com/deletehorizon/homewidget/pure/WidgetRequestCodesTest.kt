package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRequestCodesTest {

    private fun allCodesFor(widgetId: Int): Set<Int> {
        val codes = mutableSetOf<Int>()
        codes += WidgetRequestCodes.base(widgetId) + WidgetRequestCodes.OFFSET_CLOCK
        codes += WidgetRequestCodes.base(widgetId) + WidgetRequestCodes.OFFSET_WEATHER
        codes += WidgetRequestCodes.base(widgetId) + WidgetRequestCodes.OFFSET_REFRESH
        codes += WidgetRequestCodes.base(widgetId) + WidgetRequestCodes.OFFSET_BANNER
        codes += WidgetRequestCodes.base(widgetId) + WidgetRequestCodes.OFFSET_ATTRIBUTION
        for (slot in 1..WidgetRequestCodes.MAX_SLOT) {
            codes += WidgetRequestCodes.slot(widgetId, slot)
        }
        codes += WidgetRequestCodes.base(widgetId) + WidgetRequestCodes.OFFSET_SCHEDULE_EMPTY
        for (slot in 1..6) {
            codes += WidgetRequestCodes.shortcut(widgetId, slot)
        }
        codes += WidgetRequestCodes.allApps(widgetId)
        return codes
    }

    @Test
    fun fixedCodesAreDistinctAndOutsideWidgetBlocks() {
        assertTrue(WidgetRequestCodes.EVENT_ALARM != WidgetRequestCodes.REFRESH_EXPIRY)
        for (id in listOf(0, 1, 7, 100, 10_000, 1_000_000)) {
            val codes = allCodesFor(id)
            assertTrue("event alarm collides for id=$id", WidgetRequestCodes.EVENT_ALARM !in codes)
            assertTrue("expiry collides for id=$id", WidgetRequestCodes.REFRESH_EXPIRY !in codes)
        }
    }

    @Test
    fun widgetBlocksNeverOverlapEachOther() {
        val ids = listOf(0, 1, 2, 99, 100, 101, 10_000, 123_456, 1_000_000, 10_000_000)
        val seen = mutableSetOf<Int>()
        for (id in ids) {
            val codes = allCodesFor(id)
            val overlap = codes intersect seen
            assertTrue("widget blocks overlap at id=$id: $overlap", overlap.isEmpty())
            seen += codes
        }
        assertEquals(ids.size * allCodesFor(1).size, seen.size)
    }

    @Test
    fun maxOffsetFitsInsideSpacing() {
        assertTrue(WidgetRequestCodes.MAX_OFFSET < WidgetRequestCodes.SPACING)
        assertTrue(
            WidgetRequestCodes.base(WidgetRequestCodes.MAX_WIDGET_ID) > 0 &&
                WidgetRequestCodes.base(WidgetRequestCodes.MAX_WIDGET_ID) +
                    WidgetRequestCodes.MAX_OFFSET < Int.MAX_VALUE,
        )
    }
}
