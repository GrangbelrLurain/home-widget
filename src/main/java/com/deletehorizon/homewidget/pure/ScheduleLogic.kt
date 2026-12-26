package com.deletehorizon.homewidget.pure

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

val KST: ZoneId = ZoneId.of("Asia/Seoul")

fun todayInKst(now: Instant): LocalDate = now.atZone(KST).toLocalDate()

object ScheduleLogic {

    private val itineraryUidRegex = Regex("itinerary-[^\\s@]+@home-lab", RegexOption.IGNORE_CASE)

    fun normalizeTitle(title: String): String =
        title.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    /** Google Calendar may hold this server's iCal feed: UIDs are `itinerary-<id>@home-lab`. */
    fun isServerFeedSyncId(syncId: String?): Boolean {
        if (syncId.isNullOrBlank()) return false
        return itineraryUidRegex.containsMatchIn(syncId)
    }

    // Mirror the framework constants (CalendarContract.Events.STATUS_CANCELED and
    // Attendees.ATTENDEE_STATUS_DECLINE are both the integer 2) so this logic
    // stays free of Android classes and JVM-testable. The reader passes the
    // framework constants through unchanged.
    const val STATUS_CANCELED = 2
    const val ATTENDEE_STATUS_DECLINED = 2

    fun isDeclinedOrCancelled(e: DeviceEventRaw): Boolean {
        if (e.selfAttendeeStatus == ATTENDEE_STATUS_DECLINED) return true
        return e.status == STATUS_CANCELED
    }

    /** All-day events are stored at UTC midnight; their calendar date is the UTC date. */
    fun deviceStartDate(e: DeviceEventRaw): LocalDate =
        if (e.allDay) e.start.atZone(ZoneOffset.UTC).toLocalDate()
        else e.start.atZone(KST).toLocalDate()

    /** Inclusive date range covered by an all-day event (end is exclusive in UTC). */
    fun allDayInclusiveRange(start: Instant, end: Instant): Pair<LocalDate, LocalDate> {
        val s = start.atZone(ZoneOffset.UTC).toLocalDate()
        val e = end.atZone(ZoneOffset.UTC).toLocalDate()
        val last = if (e.isAfter(s)) e.minusDays(1) else s
        return s to last
    }

    fun itineraryStartInstant(item: ItineraryItem): Instant? {
        val t = item.startTime ?: return null
        return item.date.atTime(t).atZone(KST).toInstant()
    }

    /** A timed itinerary item lasts 60 minutes, matching the server's iCal feed. */
    fun toUnified(item: ItineraryItem): UnifiedScheduleItem {
        val start = itineraryStartInstant(item)
        val validLat = item.lat?.takeIf { it in -90.0..90.0 }
        val validLng = item.lng?.takeIf { it in -180.0..180.0 }
        val pairLat = if (validLat != null && validLng != null) validLat else null
        val pairLng = if (validLat != null && validLng != null) validLng else null
        return UnifiedScheduleItem(
            source = ScheduleSource.ITINERARY,
            title = item.title,
            place = item.placeName,
            date = item.date,
            startTime = item.startTime,
            startInstant = start,
            // Untimed items are finished after their date ends (next KST midnight).
            endInstant = start?.plusSeconds(60 * 60)
                ?: item.date.plusDays(1).atStartOfDay(KST).toInstant(),
            allDay = item.startTime == null,
            url = item.url,
            deviceEventId = null,
            tripTitle = item.tripTitle,
            endDateInclusive = if (item.startTime == null) item.date else null,
            itineraryId = item.id.takeIf { it.isNotBlank() },
            address = item.address,
            // Coordinates travel only as a valid pair.
            lat = pairLat,
            lng = pairLng,
            mapUrl = item.mapUrl,
            mapSearches = item.mapSearches,
        )
    }

    fun toUnified(e: DeviceEventRaw): UnifiedScheduleItem = UnifiedScheduleItem(
        source = ScheduleSource.DEVICE,
        title = e.title,
        place = e.location,
        date = deviceStartDate(e),
        startTime = if (e.allDay) null else e.start.atZone(KST).toLocalTime(),
        startInstant = e.start,
        endInstant = e.end,
        allDay = e.allDay,
        url = null,
        deviceEventId = e.eventId,
        tripTitle = null,
        endDateInclusive = if (e.allDay) allDayInclusiveRange(e.start, e.end).second else null,
    )

    /**
     * Stable identity used by the detail sheet (never carries address/URL
     * data): itinerary items by id, device events by eventId + start
     * instant so recurring instances stay distinct.
     */
    fun stableKey(item: UnifiedScheduleItem): String = when (item.source) {
        ScheduleSource.ITINERARY -> {
            val id = item.itineraryId
            if (!id.isNullOrBlank()) {
                "itinerary:$id"
            } else {
                "itinerary:${item.date}T${item.startTime ?: ""}#${item.title}"
            }
        }
        ScheduleSource.DEVICE -> {
            val start = item.startInstant?.toEpochMilli()?.toString() ?: item.date.toString()
            "device:${item.deviceEventId}@$start"
        }
    }

    fun indexOfStableKey(items: List<UnifiedScheduleItem>, key: String?): Int {
        if (key.isNullOrBlank()) return -1
        return items.indexOfFirst { stableKey(it) == key }
    }

    /** Next index clamped to the list: at the last item it stays put. */
    fun nextIndex(current: Int, size: Int): Int =
        if (size <= 0) -1 else (current + 1).coerceIn(0, size - 1)

    /** Previous index clamped to the list: at the first item it stays put. */
    fun previousIndex(current: Int, size: Int): Int =
        if (size <= 0) -1 else (current - 1).coerceIn(0, size - 1)

    private fun sameStart(device: DeviceEventRaw, itin: ItineraryItem): Boolean {
        val itinStart = itineraryStartInstant(itin)
        if (itinStart != null) return itinStart == device.start
        // No time on the itinerary item: same calendar date counts as the same start.
        return itin.date == deviceStartDate(device)
    }

    fun isDuplicateOfItinerary(device: DeviceEventRaw, itinerary: List<ItineraryItem>): Boolean {
        if (isDeclinedOrCancelled(device)) return false
        if (isServerFeedSyncId(device.syncId) || isServerFeedSyncId(device.uid2445)) return true
        val norm = normalizeTitle(device.title)
        return itinerary.any { normalizeTitle(it.title) == norm && sameStart(device, it) }
    }

    fun merge(
        itinerary: List<ItineraryItem>,
        devices: List<DeviceEventRaw>,
        today: LocalDate? = null,
    ): List<UnifiedScheduleItem> {
        val keptDevices = devices.filter { !isDeclinedOrCancelled(it) && !isDuplicateOfItinerary(it, itinerary) }
        val all = itinerary.map { toUnified(it) } + keptDevices.map { toUnified(it) }
        // Drop only what ENDED before today: a stale cache must never resurrect
        // old items, but events still running across midnight stay visible.
        val inWindow = if (today == null) all else all.filter { !endedBeforeToday(it, today) }
        return inWindow.sortedWith(
            // Still-running events that started before today sort first.
            compareBy<UnifiedScheduleItem> {
                if (today != null && it.date.isBefore(today) && !endedBeforeToday(it, today)) 0 else 1
            }
            .thenBy { it.date }
                .thenBy { if (it.startTime == null) LocalTime.MIN else it.startTime }
                .thenBy { if (it.source == ScheduleSource.ITINERARY) 0 else 1 }
                .thenBy { normalizeTitle(it.title) }
        )
    }

    /**
     * True when the item ended before [today] starts (KST). An end at exactly
     * today's 00:00 KST counts as ended. All-day items use their inclusive end
     * date; timed items use their end instant.
     */
    fun endedBeforeToday(item: UnifiedScheduleItem, today: LocalDate): Boolean {
        val last = item.endDateInclusive
        if (last != null) return last.isBefore(today)
        val end = item.endInstant ?: return false
        return !end.isAfter(today.atStartOfDay(KST).toInstant())
    }

    fun isOngoing(item: UnifiedScheduleItem, now: Instant): Boolean {
        val today = todayInKst(now)
        val last = item.endDateInclusive
        if (item.allDay && last != null) {
            return !today.isBefore(item.date) && !today.isAfter(last)
        }
        if (item.allDay && item.startInstant == null) {
            // Untimed itinerary item without an explicit end date.
            return item.date == today
        }
        val start = item.startInstant ?: return item.date == today
        val end = item.endInstant ?: return false
        if (item.allDay) {
            val (first, rangeLast) = allDayInclusiveRange(start, end)
            return !today.isBefore(first) && !today.isAfter(rangeLast)
        }
        return !now.isBefore(start) && now.isBefore(end)
    }

    fun isFinished(item: UnifiedScheduleItem, now: Instant): Boolean {
        val itemLast = item.endDateInclusive
        if (item.allDay && itemLast != null) {
            return itemLast.isBefore(todayInKst(now))
        }
        val end = item.endInstant ?: return false
        if (item.allDay && item.startInstant != null) {
            val (_, rangeLast) = allDayInclusiveRange(item.startInstant, end)
            return rangeLast.isBefore(todayInKst(now))
        }
        return !end.isAfter(now)
    }

    fun isFutureCandidate(item: UnifiedScheduleItem, now: Instant): Boolean {
        if (isOngoing(item, now) || isFinished(item, now)) return false
        val start = item.startInstant
        if (start != null) return start.isAfter(now)
        return item.date.isAfter(todayInKst(now))
    }

    data class Annotated(
        val item: UnifiedScheduleItem,
        val ongoing: Boolean = false,
        val next: Boolean = false,
        val finished: Boolean = false,
    )

    /** One row of the grouped schedule display. */
    sealed class DisplayRow {
        data class DayHeader(val label: String, val date: LocalDate) : DisplayRow()
        data class Item(val annotated: Annotated) : DisplayRow()
        data class Overflow(val count: Int) : DisplayRow()
    }

    /** An ongoing event that started before today is grouped under 오늘. */
    fun effectiveDay(a: Annotated, today: LocalDate): LocalDate =
        if (a.ongoing && a.item.date.isBefore(today)) today else a.item.date

    /**
     * Grouped display rows for at most [maxItems] items: a day header whenever
     * the effective day changes, then the items, then one overflow row with the
     * exact number of items not shown (including finished items dropped to fit).
     */
    fun displayRows(
        annotated: List<Annotated>,
        today: LocalDate,
        maxItems: Int,
    ): List<DisplayRow> {
        if (maxItems <= 0) return emptyList()
        return buildDisplayRows(selectForDisplay(annotated, maxItems), annotated, today)
    }

    /** Conservative per-row heights (dp) used by [displayRowsWithinHeight]. */
    data class RowHeights(
        val headerDp: Double,
        val headerGapDp: Double,
        val itemDp: Double,
        val nextItemDp: Double,
        val overflowDp: Double,
    )

    /**
     * Summed height of [rows]: every day header after the first row is charged
     * its top gap, a `next` item is charged the enlarged next-item height, and
     * the overflow line its own height.
     */
    fun displayRowsHeight(rows: List<DisplayRow>, heights: RowHeights): Double =
        rows.withIndex().sumOf { (index, row) ->
            when (row) {
                is DisplayRow.DayHeader ->
                    heights.headerDp + if (index > 0) heights.headerGapDp else 0.0
                is DisplayRow.Item ->
                    if (row.annotated.next) heights.nextItemDp else heights.itemDp
                is DisplayRow.Overflow -> heights.overflowDp
            }
        }

    /**
     * Grouped display rows whose summed heights fit [availableDp] (and at most
     * [maxRows] layout rows). As many items as fit are shown (ongoing and next
     * keep their priority via [selectForDisplay]); a day header is never left
     * without an item under it, and the overflow row (present only when
     * unfinished items are hidden) always carries their exact count. When
     * everything fits there is no overflow row.
     */
    fun displayRowsWithinHeight(
        annotated: List<Annotated>,
        today: LocalDate,
        availableDp: Double,
        heights: RowHeights,
        maxRows: Int = LayoutModel.MAX_SCHEDULE_SLOTS,
    ): List<DisplayRow> {
        if (availableDp <= 0.0 || maxRows <= 0) return emptyList()
        for (itemLimit in annotated.size downTo 0) {
            val rows = buildDisplayRows(selectForDisplay(annotated, itemLimit), annotated, today)
            if (rows.size <= maxRows && displayRowsHeight(rows, heights) <= availableDp) return rows
        }
        return emptyList()
    }

    /**
     * Coarse remaining time in whole hours until [start], rounded to nearest.
     * An exact half-hour tie belongs to the NEW (lower) label: at the boundary
     * instant `start - (k + 0.5)h` the label is already the lower one, so an
     * alarm firing exactly there recomputes a later boundary instead of
     * looping on the same instant.
     */
    fun coarseRemainingHours(start: Instant, now: Instant): Int {
        val millis = java.time.Duration.between(now, start).toMillis()
        if (millis <= 0) return 0
        return kotlin.math.ceil(millis / 3600000.0 - 0.5).toInt().coerceAtLeast(0)
    }

    private fun buildDisplayRows(
        selected: List<Annotated>,
        annotated: List<Annotated>,
        today: LocalDate,
    ): List<DisplayRow> {
        val rows = mutableListOf<DisplayRow>()
        var lastDay: LocalDate? = null
        for (a in selected) {
            val day = effectiveDay(a, today)
            if (day != lastDay) {
                rows += DisplayRow.DayHeader(Format.dayLabel(day, today), day)
                lastDay = day
            }
            rows += DisplayRow.Item(a)
        }
        // Only hidden ongoing/upcoming items count; finished items dropped to
        // fit are not "외 N개".
        val selectedRefs = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<Annotated, Boolean>()
        ).apply { addAll(selected) }
        val hidden = annotated.count { it !in selectedRefs && !it.finished }
        if (hidden > 0) rows += DisplayRow.Overflow(hidden)
        return rows
    }

    fun annotate(items: List<UnifiedScheduleItem>, now: Instant): List<Annotated> {
        val base = items.map { Annotated(it, ongoing = isOngoing(it, now), finished = isFinished(it, now)) }
        val nextIndex = base.indexOfFirst { !it.ongoing && !it.finished && isFutureCandidate(it.item, now) }
        return base.mapIndexed { i, a -> if (i == nextIndex) a.copy(next = true) else a }
    }

    /**
     * Fit [annotated] into [limit] rows: finished rows are dropped first, then the
     * farthest future rows; ongoing and next are always kept when they exist.
     * Output stays chronological.
     */
    fun selectForDisplay(annotated: List<Annotated>, limit: Int): List<Annotated> {
        if (limit <= 0) return emptyList()
        if (annotated.size <= limit) return annotated
        val notFinished = annotated.filter { !it.finished }
        val chosen: MutableList<Annotated> = when {
            notFinished.size <= limit -> {
                val room = limit - notFinished.size
                val finishedByRecency = annotated.filter { it.finished }.reversed().take(room)
                (notFinished + finishedByRecency).toMutableList()
            }
            else -> notFinished.take(limit).toMutableList()
        }
        // Guarantee the NEXT row survives even if many ongoing rows precede it.
        val next = annotated.firstOrNull { it.next }
        if (next != null && chosen.none { it.next }) {
            if (chosen.isNotEmpty()) chosen[chosen.lastIndex] = next else chosen += next
        }
        val order = annotated.withIndex().associate { (i, a) -> a to i }
        return chosen.sortedBy { order[it] ?: Int.MAX_VALUE }
    }

    /**
     * Earliest future boundary after [now] for the inexact re-render alarm:
     * event starts/ends, the next-item remaining-time label changes and the
     * next KST midnight (day labels roll over even when the periodic job
     * cannot run offline). All-day boundaries use
     * KST midnights of the covered dates, never the UTC-midnight storage
     * instant (09:00 KST).
     */
    fun nextBoundaryInstant(
        items: List<UnifiedScheduleItem>,
        now: Instant,
    ): Instant? {
        val candidates = mutableListOf<Instant>()
        candidates += todayInKst(now).plusDays(1).atStartOfDay(KST).toInstant()
        for (item in items) {
            if (item.allDay) {
                val startDayBoundary = item.date.atStartOfDay(KST).toInstant()
                if (startDayBoundary.isAfter(now)) candidates += startDayBoundary
                val last = item.endDateInclusive
                if (last != null) {
                    val endBoundary = last.plusDays(1).atStartOfDay(KST).toInstant()
                    if (endBoundary.isAfter(now) && isOngoing(item, now)) candidates += endBoundary
                }
                continue
            }
            val start = item.startInstant
            if (start != null && start.isAfter(now)) candidates += start
            val end = item.endInstant
            if (end != null && end.isAfter(now) && isOngoing(item, now)) candidates += end
        }
        // Remaining-time label changes for the next item only, and only when it
        // starts today: at `start - (k + 0.5)h` the coarse hour count drops.
        // [coarseRemainingHours] puts the exact boundary on the new label, so
        // the next boundary after a boundary instant is strictly later.
        val nextItem = items.firstOrNull { isFutureCandidate(it, now) }
        val nextStart = nextItem?.startInstant
        if (nextItem != null && !nextItem.allDay && nextStart != null &&
            nextStart.atZone(KST).toLocalDate() == todayInKst(now)
        ) {
            val hours = coarseRemainingHours(nextStart, now)
            if (hours >= 1) {
                val boundary = nextStart.minusMillis(hours * 3600000L - 1800000L)
                if (boundary.isAfter(now)) candidates += boundary
            }
        }
        return candidates.minOrNull()
    }
}
