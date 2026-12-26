package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class CalendarInsertTest {

    // 2026-12-23T01:23:00Z == 10:23 KST on 2026-12-23.
    private val now = Instant.parse("2026-12-23T01:23:00Z")
    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun todayUsesNextHourForOneHour() {
        val range = CalendarInsert.rangeFor(today, now)
        assertEquals(Instant.parse("2026-12-23T02:00:00Z"), range.start) // 11:00 KST
        assertEquals(Instant.parse("2026-12-23T03:00:00Z"), range.end) // 12:00 KST
    }

    @Test
    fun todayAtExactHourUsesFollowingHour() {
        val onHour = Instant.parse("2026-12-23T01:00:00Z") // 10:00 KST exactly
        assertEquals(
            Instant.parse("2026-12-23T02:00:00Z"),
            CalendarInsert.startFor(today, onHour),
        )
    }

    @Test
    fun todayLateNightCapsAt23SameDay() {
        val late = Instant.parse("2026-12-23T14:30:00Z") // 23:30 KST
        val range = CalendarInsert.rangeFor(today, late)
        assertEquals(Instant.parse("2026-12-23T14:00:00Z"), range.start) // 23:00 KST today
        assertEquals(Instant.parse("2026-12-23T15:00:00Z"), range.end) // 00:00 KST tomorrow
    }

    @Test
    fun todayJustBefore23Uses23() {
        val before = Instant.parse("2026-12-23T13:59:00Z") // 22:59 KST
        assertEquals(
            Instant.parse("2026-12-23T14:00:00Z"),
            CalendarInsert.startFor(today, before),
        )
    }

    @Test
    fun otherDaysUseNineAm() {
        val tomorrow = CalendarInsert.rangeFor(today.plusDays(1), now)
        assertEquals(Instant.parse("2026-12-24T00:00:00Z"), tomorrow.start) // 09:00 KST 12-24
        assertEquals(Instant.parse("2026-12-24T01:00:00Z"), tomorrow.end)
        val yesterday = CalendarInsert.startFor(today.minusDays(1), now)
        assertEquals(Instant.parse("2026-12-22T00:00:00Z"), yesterday) // 09:00 KST 12-22
    }
}
