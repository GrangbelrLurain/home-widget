package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class EventDetailLogicTest {

    private fun itinerary(id: String?, title: String = "호텔 체크인") = UnifiedScheduleItem(
        source = ScheduleSource.ITINERARY,
        title = title,
        date = LocalDate.of(2026, 12, 24),
        startTime = LocalTime.of(15, 0),
        itineraryId = id,
    )

    private fun device(eventId: Long, start: Instant, title: String = "회의") = UnifiedScheduleItem(
        source = ScheduleSource.DEVICE,
        title = title,
        date = LocalDate.of(2026, 12, 24),
        startInstant = start,
        endInstant = start.plusSeconds(3600),
        deviceEventId = eventId,
    )

    @Test
    fun itineraryKeyUsesItemId() {
        assertEquals("itinerary:it-42", ScheduleLogic.stableKey(itinerary("it-42")))
        assertEquals(
            1,
            ScheduleLogic.indexOfStableKey(
                listOf(itinerary("a"), itinerary("b")),
                ScheduleLogic.stableKey(itinerary("b")),
            ),
        )
    }

    @Test
    fun itineraryKeyWithoutIdStillDistinguishesItems() {
        val first = itinerary(null, "첫 일정")
        val second = itinerary(null, "둘째 일정")
        assertNotEquals(ScheduleLogic.stableKey(first), ScheduleLogic.stableKey(second))
        assertEquals(1, ScheduleLogic.indexOfStableKey(listOf(first, second), ScheduleLogic.stableKey(second)))
    }

    @Test
    fun deviceKeyDistinguishesRecurringInstances() {
        val start1 = Instant.parse("2026-12-24T00:00:00Z")
        val start2 = Instant.parse("2026-12-31T00:00:00Z")
        val first = device(99, start1)
        val second = device(99, start2)
        assertEquals("device:99@${start1.toEpochMilli()}", ScheduleLogic.stableKey(first))
        assertNotEquals(ScheduleLogic.stableKey(first), ScheduleLogic.stableKey(second))
        val items = listOf(first, second)
        assertEquals(1, ScheduleLogic.indexOfStableKey(items, ScheduleLogic.stableKey(second)))
        assertEquals(-1, ScheduleLogic.indexOfStableKey(items, "device:99@123"))
        assertEquals(-1, ScheduleLogic.indexOfStableKey(items, null))
        assertEquals(-1, ScheduleLogic.indexOfStableKey(items, " "))
    }

    @Test
    fun navigationClampsAtBothEnds() {
        assertEquals(1, ScheduleLogic.nextIndex(0, 3))
        assertEquals(2, ScheduleLogic.nextIndex(1, 3))
        assertEquals(2, ScheduleLogic.nextIndex(2, 3)) // stays at the last item
        assertEquals(1, ScheduleLogic.previousIndex(2, 3))
        assertEquals(0, ScheduleLogic.previousIndex(1, 3))
        assertEquals(0, ScheduleLogic.previousIndex(0, 3)) // stays at the first item
        assertEquals(0, ScheduleLogic.nextIndex(0, 1))
        assertEquals(0, ScheduleLogic.previousIndex(0, 1))
        assertEquals(-1, ScheduleLogic.nextIndex(0, 0))
        assertEquals(-1, ScheduleLogic.previousIndex(0, 0))
        assertTrue(ScheduleLogic.nextIndex(5, 3) == 2)
    }
}
