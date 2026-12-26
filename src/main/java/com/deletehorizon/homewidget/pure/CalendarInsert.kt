package com.deletehorizon.homewidget.pure

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Start/end instants for the "add event on the tapped date" insert intent. */
data class CalendarInsertRange(val start: Instant, val end: Instant)

/**
 * Start time prefilled when the date line is tapped:
 * - the tapped date is today (KST): the next hour on the clock, capped at
 *   23:00 on that same date so it never rolls into the next day;
 * - any other date: 09:00 on the tapped date.
 * The inserted event lasts one hour.
 */
object CalendarInsert {

    const val DURATION_HOURS = 1L

    fun rangeFor(date: LocalDate, now: Instant): CalendarInsertRange {
        val start = startFor(date, now)
        return CalendarInsertRange(start = start, end = start.plus(1, ChronoUnit.HOURS))
    }

    fun startFor(date: LocalDate, now: Instant): Instant {
        if (date != todayInKst(now)) {
            return date.atTime(9, 0).atZone(KST).toInstant()
        }
        val nowKst = now.atZone(KST)
        val nextHour = nowKst.truncatedTo(ChronoUnit.HOURS).plusHours(1)
        val cap = date.atTime(LocalTime.of(23, 0)).atZone(KST)
        val chosen = if (nextHour.isAfter(cap)) cap else nextHour
        return chosen.toInstant()
    }
}
