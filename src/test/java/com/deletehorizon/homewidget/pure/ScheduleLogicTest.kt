package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class ScheduleLogicTest {

    private fun itin(
        title: String,
        date: LocalDate,
        time: LocalTime? = null,
        url: String = "https://home-lab.example.com/x",
    ) = ItineraryItem("id-$title", "trip", "여행", title, date, time, null, url)

    private fun device(
        id: Long,
        title: String,
        start: Instant,
        end: Instant,
        allDay: Boolean = false,
        syncId: String? = null,
        status: Int? = null,
        selfStatus: Int? = null,
        uid: String? = null,
    ) = DeviceEventRaw(id, title, start, end, allDay, 7, syncId, status, selfStatus, null, uid)

    // 2026-12-23T15:30Z == 2026-12-24 00:30 KST
    private val afterKstMidnight: Instant = Instant.parse("2026-12-23T15:30:00Z")

    @Test
    fun kstMidnightRollsDate() {
        assertEquals(LocalDate.of(2026, 12, 24), todayInKst(afterKstMidnight))
        assertEquals(LocalDate.of(2026, 12, 23), todayInKst(Instant.parse("2026-12-23T14:59:59Z")))
    }

    @Test
    fun yearRollover() {
        // 2026-12-31T16:00Z == 2027-01-01 01:00 KST
        assertEquals(LocalDate.of(2027, 1, 1), todayInKst(Instant.parse("2026-12-31T16:00:00Z")))
        assertEquals(LocalDate.of(2026, 12, 31), todayInKst(Instant.parse("2026-12-31T14:00:00Z")))
    }

    @Test
    fun allDayEventUsesUtcDateAndSpansMultipleDays() {
        val start = Instant.parse("2026-12-24T00:00:00Z")
        val end = Instant.parse("2026-12-27T00:00:00Z") // inclusive last = 12-26
        val (first, last) = ScheduleLogic.allDayInclusiveRange(start, end)
        assertEquals(LocalDate.of(2026, 12, 24), first)
        assertEquals(LocalDate.of(2026, 12, 26), last)
        val e = device(1, "휴가", start, end, allDay = true)
        assertEquals(LocalDate.of(2026, 12, 24), ScheduleLogic.deviceStartDate(e))
        val item = ScheduleLogic.toUnified(e)
        assertTrue(ScheduleLogic.isOngoing(item, Instant.parse("2026-12-25T03:00:00Z"))) // 12-25 KST noon
        assertFalse(ScheduleLogic.isOngoing(item, Instant.parse("2026-12-26T15:30:00Z"))) // 12-27 KST
        assertTrue(ScheduleLogic.isFinished(item, Instant.parse("2026-12-26T15:30:00Z")))
    }

    @Test
    fun multiDayTimedEventIsOngoingAcrossMidnight() {
        val e = device(
            2, "출장",
            Instant.parse("2026-12-23T00:00:00Z"), // 12-23 09:00 KST
            Instant.parse("2026-12-25T00:00:00Z"), // 12-25 09:00 KST
        )
        val item = ScheduleLogic.toUnified(e)
        assertTrue(ScheduleLogic.isOngoing(item, Instant.parse("2026-12-24T03:00:00Z")))
        assertFalse(ScheduleLogic.isOngoing(item, Instant.parse("2026-12-25T01:00:00Z")))
    }

    @Test
    fun dedupesServerFeedBySyncId() {
        val itin = itin("호텔 체크인", LocalDate.of(2026, 12, 24), LocalTime.of(15, 0))
        val dup = device(
            3, "다른 제목",
            Instant.parse("2026-12-24T06:00:00Z"),
            Instant.parse("2026-12-24T07:00:00Z"),
            syncId = "itinerary-abc123@home-lab",
        )
        assertTrue(ScheduleLogic.isDuplicateOfItinerary(dup, listOf(itin)))
        val merged = ScheduleLogic.merge(listOf(itin), listOf(dup))
        assertEquals(1, merged.size)
        assertEquals(ScheduleSource.ITINERARY, merged[0].source)
    }

    @Test
    fun dedupesByNormalizedTitleAndSameStart() {
        val itin = itin("호텔  체크인", LocalDate.of(2026, 12, 24), LocalTime.of(15, 0))
        val dup = device(
            4, " 호텔 체크인 ",
            Instant.parse("2026-12-24T06:00:00Z"), // 15:00 KST
            Instant.parse("2026-12-24T07:00:00Z"),
        )
        val merged = ScheduleLogic.merge(listOf(itin), listOf(dup))
        assertEquals(1, merged.size)
        assertEquals(ScheduleSource.ITINERARY, merged[0].source)
    }

    @Test
    fun keepsDeviceEventWithSameTitleButDifferentStart() {
        val itin = itin("호텔 체크인", LocalDate.of(2026, 12, 24), LocalTime.of(15, 0))
        val other = device(
            5, "호텔 체크인",
            Instant.parse("2026-12-24T09:00:00Z"),
            Instant.parse("2026-12-24T10:00:00Z"),
        )
        assertEquals(2, ScheduleLogic.merge(listOf(itin), listOf(other)).size)
    }

    @Test
    fun skipsDeclinedAndCancelled() {
        val declined = device(6, "거절", Instant.parse("2026-12-24T01:00:00Z"), Instant.parse("2026-12-24T02:00:00Z"), selfStatus = 2)
        // CalendarContract.Events.STATUS_CANCELED == 2 (integer column).
        val cancelled = device(7, "취소", Instant.parse("2026-12-24T03:00:00Z"), Instant.parse("2026-12-24T04:00:00Z"), status = 2)
        val kept = device(8, "정상", Instant.parse("2026-12-24T05:00:00Z"), Instant.parse("2026-12-24T06:00:00Z"))
        val merged = ScheduleLogic.merge(emptyList(), listOf(declined, cancelled, kept))
        assertEquals(listOf("정상"), merged.map { it.title })
    }

    @Test
    fun nextAndOngoingSelection() {
        val now = Instant.parse("2026-12-24T01:00:00Z") // 12-24 10:00 KST
        val ongoing = device(9, "진행중 회의", Instant.parse("2026-12-24T00:00:00Z"), Instant.parse("2026-12-24T03:00:00Z")) // 09-12 KST
        val next = device(10, "다음 회의", Instant.parse("2026-12-24T05:00:00Z"), Instant.parse("2026-12-24T06:00:00Z")) // 14 KST
        val later = device(11, "내일 회의", Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-25T01:00:00Z"))
        val finished = device(12, "끝난 회의", Instant.parse("2026-12-23T23:00:00Z"), Instant.parse("2026-12-24T00:00:00Z"))
        val annotated = ScheduleLogic.annotate(
            ScheduleLogic.merge(emptyList(), listOf(later, next, ongoing, finished)), now,
        )
        val byTitle = annotated.associate { it.item.title to it }
        assertTrue(byTitle["진행중 회의"]!!.ongoing)
        assertTrue(byTitle["다음 회의"]!!.next)
        assertTrue(byTitle["끝난 회의"]!!.finished)
        assertFalse(byTitle["내일 회의"]!!.next)
    }

    @Test
    fun selectForDisplayDropsFinishedFirstAndKeepsNext() {
        val now = Instant.parse("2026-12-24T01:00:00Z")
        val items = (0..5).map { i ->
            device(
                20L + i, "일정$i",
                Instant.parse("2026-12-24T00:00:00Z").plusSeconds((i * 3600).toLong()),
                Instant.parse("2026-12-24T00:00:00Z").plusSeconds(((i + 1) * 3600).toLong()),
            )
        }
        val annotated = ScheduleLogic.annotate(ScheduleLogic.merge(emptyList(), items), now)
        val selected = ScheduleLogic.selectForDisplay(annotated, 2)
        assertEquals(2, selected.size)
        assertTrue(selected.any { it.next })
        assertTrue(selected.none { it.finished })
    }

    @Test
    fun nextBoundaryIsEarliestFutureStartOrOngoingEnd() {
        val now = Instant.parse("2026-12-24T01:00:00Z")
        val ongoing = ScheduleLogic.toUnified(
            device(30, "진행", Instant.parse("2026-12-24T00:00:00Z"), Instant.parse("2026-12-24T03:00:00Z"))
        )
        val future = ScheduleLogic.toUnified(
            device(31, "미래", Instant.parse("2026-12-24T05:00:00Z"), Instant.parse("2026-12-24T06:00:00Z"))
        )
        assertEquals(
            Instant.parse("2026-12-24T03:00:00Z"),
            ScheduleLogic.nextBoundaryInstant(listOf(future, ongoing), now),
        )
    }

    @Test
    fun timedItineraryItemLastsSixtyMinutes() {
        val item = ScheduleLogic.toUnified(
            itin("호텔 체크인", LocalDate.of(2026, 12, 24), LocalTime.of(10, 0))
        )
        assertTrue(ScheduleLogic.isOngoing(item, Instant.parse("2026-12-24T01:30:00Z"))) // 10:30 KST
        assertFalse(ScheduleLogic.isOngoing(item, Instant.parse("2026-12-24T02:00:00Z"))) // 11:00 KST
        assertTrue(ScheduleLogic.isFinished(item, Instant.parse("2026-12-24T02:30:00Z"))) // 11:30 KST
    }

    @Test
    fun untimedItineraryItemFinishesAfterItsDate() {
        val yesterday = ScheduleLogic.toUnified(itin("어제 일정", LocalDate.of(2026, 12, 23)))
        val today = ScheduleLogic.toUnified(itin("오늘 일정", LocalDate.of(2026, 12, 24)))
        val now = Instant.parse("2026-12-24T01:00:00Z") // 12-24 10:00 KST
        assertTrue(ScheduleLogic.isFinished(yesterday, now))
        assertFalse(ScheduleLogic.isFinished(today, now))
        assertTrue(ScheduleLogic.isOngoing(today, now))
    }

    @Test
    fun mergeDropsEverythingBeforeToday() {
        val today = LocalDate.of(2026, 12, 24)
        val merged = ScheduleLogic.merge(
            listOf(
                itin("어제 여행", LocalDate.of(2026, 12, 23), LocalTime.of(10, 0)),
                itin("오늘 여행", LocalDate.of(2026, 12, 24), LocalTime.of(10, 0)),
            ),
            listOf(
                device(41, "어제 회의", Instant.parse("2026-12-23T01:00:00Z"), Instant.parse("2026-12-23T02:00:00Z")),
                device(42, "오늘 회의", Instant.parse("2026-12-24T01:00:00Z"), Instant.parse("2026-12-24T02:00:00Z")),
            ),
            today = today,
        )
        assertEquals(listOf("오늘 여행", "오늘 회의"), merged.map { it.title })
    }

    @Test
    fun allDayBoundaryUsesKstMidnightNotUtc() {
        val now = Instant.parse("2026-12-23T01:00:00Z") // 12-23 10:00 KST
        val allDayTomorrow = ScheduleLogic.toUnified(
            device(
                43, "내일 종일",
                Instant.parse("2026-12-24T00:00:00Z"), Instant.parse("2026-12-25T00:00:00Z"),
                allDay = true,
            )
        )
        val boundary = ScheduleLogic.nextBoundaryInstant(listOf(allDayTomorrow), now)
        // KST midnight at the start of 12-24 is 2026-12-23T15:00Z, not the UTC-midnight instant (09:00 KST).
        assertEquals(Instant.parse("2026-12-23T15:00:00Z"), boundary)
    }

    @Test
    fun multiDayAllDayEventVisibleUntilItsLastDay() {
        // 3-day all-day event 12-24..12-26 (UTC instants), started before "today" on its 2nd/3rd day.
        val event = device(
            50, "연휴",
            Instant.parse("2026-12-24T00:00:00Z"), Instant.parse("2026-12-27T00:00:00Z"),
            allDay = true,
        )
        val onSecondDay = ScheduleLogic.merge(emptyList(), listOf(event), today = LocalDate.of(2026, 12, 25))
        assertEquals(1, onSecondDay.size)
        val annotatedSecond = ScheduleLogic.annotate(onSecondDay, Instant.parse("2026-12-25T03:00:00Z"))
        assertTrue(annotatedSecond[0].ongoing)

        val onLastDay = ScheduleLogic.merge(emptyList(), listOf(event), today = LocalDate.of(2026, 12, 26))
        assertEquals(1, onLastDay.size)
        assertTrue(ScheduleLogic.annotate(onLastDay, Instant.parse("2026-12-26T03:00:00Z"))[0].ongoing)

        val dayAfter = ScheduleLogic.merge(emptyList(), listOf(event), today = LocalDate.of(2026, 12, 27))
        assertTrue(dayAfter.isEmpty())
    }

    @Test
    fun timedEventCrossingMidnightStaysVisibleWhileRunning() {
        // 23:00 KST 12-24 -> 01:00 KST 12-25.
        val event = device(
            51, "야간 작업",
            Instant.parse("2026-12-24T14:00:00Z"), Instant.parse("2026-12-24T16:00:00Z"),
        )
        val merged = ScheduleLogic.merge(emptyList(), listOf(event), today = LocalDate.of(2026, 12, 25))
        assertEquals(1, merged.size)
        val running = ScheduleLogic.annotate(merged, Instant.parse("2026-12-24T15:30:00Z")) // 00:30 KST
        assertTrue(running[0].ongoing)
        val finished = ScheduleLogic.annotate(merged, Instant.parse("2026-12-24T17:00:00Z")) // 02:00 KST
        assertTrue(finished[0].finished)
    }

    @Test
    fun staleCachedItineraryFromYesterdayIsGone() {
        val merged = ScheduleLogic.merge(
            listOf(itin("어제 여행", LocalDate.of(2026, 12, 24), LocalTime.of(10, 0))),
            emptyList(),
            today = LocalDate.of(2026, 12, 25),
        )
        assertTrue(merged.isEmpty())
    }

    @Test
    fun spanningOngoingEventSortsFirstWithoutPastDateLabel() {
        val spanning = device(
            52, "야간 작업",
            Instant.parse("2026-12-24T14:00:00Z"), Instant.parse("2026-12-24T16:00:00Z"),
        )
        val todayMorning = device(
            53, "오전 회의",
            Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-25T01:00:00Z"), // 09:00 KST
        )
        val today = LocalDate.of(2026, 12, 25)
        val merged = ScheduleLogic.merge(emptyList(), listOf(todayMorning, spanning), today = today)
        assertEquals("야간 작업", merged[0].title)
        val annotated = ScheduleLogic.annotate(merged, Instant.parse("2026-12-24T15:30:00Z"))
        val line = Format.scheduleTitleText(annotated[0])
        assertTrue(line.contains("진행 중"))
        assertFalse("line must not carry a past date label: $line", line.contains("어제"))
        assertFalse("line must not carry a past date label: $line", line.contains("12/24"))
    }

    @Test
    fun displayRowsGroupsByDayWithExactOverflowCount() {
        val today = LocalDate.of(2026, 12, 24)
        val now = Instant.parse("2026-12-24T01:00:00Z") // 10:00 KST
        val devices = listOf(
            device(60, "치과", Instant.parse("2026-12-24T05:00:00Z"), Instant.parse("2026-12-24T06:00:00Z")),
            device(61, "저녁 약속", Instant.parse("2026-12-24T10:00:00Z"), Instant.parse("2026-12-24T11:00:00Z")),
            device(62, "김포공항 출발", Instant.parse("2026-12-25T00:30:00Z"), Instant.parse("2026-12-25T01:30:00Z")),
            device(63, "사흘 뒤 일정", Instant.parse("2026-12-27T01:00:00Z"), Instant.parse("2026-12-27T02:00:00Z")),
        )
        val annotated = ScheduleLogic.annotate(ScheduleLogic.merge(emptyList(), devices, today = today), now)
        val rows = ScheduleLogic.displayRows(annotated, today, maxItems = 3)
        assertEquals(6, rows.size)
        assertEquals(ScheduleLogic.DisplayRow.DayHeader("오늘"), rows[0])
        assertEquals("치과", (rows[1] as ScheduleLogic.DisplayRow.Item).annotated.item.title)
        assertEquals("저녁 약속", (rows[2] as ScheduleLogic.DisplayRow.Item).annotated.item.title)
        assertEquals(ScheduleLogic.DisplayRow.DayHeader("내일"), rows[3])
        assertEquals("김포공항 출발", (rows[4] as ScheduleLogic.DisplayRow.Item).annotated.item.title)
        assertEquals(ScheduleLogic.DisplayRow.Overflow(1), rows[5])
    }

    @Test
    fun displayRowsSpanningOngoingGroupsUnderTodayFirst() {
        val today = LocalDate.of(2026, 12, 25)
        val spanning = device(
            64, "야간 작업",
            Instant.parse("2026-12-24T14:00:00Z"), Instant.parse("2026-12-24T16:00:00Z"),
        )
        val morning = device(
            65, "오전 회의",
            Instant.parse("2026-12-25T00:00:00Z"), Instant.parse("2026-12-25T01:00:00Z"),
        )
        val annotated = ScheduleLogic.annotate(
            ScheduleLogic.merge(emptyList(), listOf(morning, spanning), today = today),
            Instant.parse("2026-12-24T15:30:00Z"),
        )
        val rows = ScheduleLogic.displayRows(annotated, today, maxItems = 3)
        assertEquals(ScheduleLogic.DisplayRow.DayHeader("오늘"), rows[0])
        assertEquals("야간 작업", (rows[1] as ScheduleLogic.DisplayRow.Item).annotated.item.title)
        assertEquals("오전 회의", (rows[2] as ScheduleLogic.DisplayRow.Item).annotated.item.title)
        assertEquals(3, rows.size)
    }

    @Test
    fun displayRowsCountsFinishedDroppedAsHidden() {
        val today = LocalDate.of(2026, 12, 24)
        val now = Instant.parse("2026-12-24T01:00:00Z") // 10:00 KST
        val finished = device(66, "아침 운동", Instant.parse("2026-12-23T22:00:00Z"), Instant.parse("2026-12-23T23:00:00Z")) // 07-08 KST
        val upcoming = (0..3).map { i ->
            device(
                67L + i, "예정$i",
                Instant.parse("2026-12-24T05:00:00Z").plusSeconds(i * 3600L),
                Instant.parse("2026-12-24T06:00:00Z").plusSeconds(i * 3600L),
            )
        }
        val annotated = ScheduleLogic.annotate(
            ScheduleLogic.merge(emptyList(), listOf(finished) + upcoming, today = today), now,
        )
        val rows = ScheduleLogic.displayRows(annotated, today, maxItems = 3)
        val items = rows.filterIsInstance<ScheduleLogic.DisplayRow.Item>()
        assertEquals(3, items.size)
        // Only hidden ongoing/upcoming events count; the dropped finished one does not.
        assertEquals(ScheduleLogic.DisplayRow.Overflow(1), rows.last())
    }

    @Test
    fun displayRowsNoOverflowWhenOnlyFinishedHidden() {
        val today = LocalDate.of(2026, 12, 24)
        val now = Instant.parse("2026-12-24T01:00:00Z")
        val finished1 = device(70, "끝난1", Instant.parse("2026-12-23T22:00:00Z"), Instant.parse("2026-12-23T23:00:00Z"))
        val finished2 = device(71, "끝난2", Instant.parse("2026-12-23T23:00:00Z"), Instant.parse("2026-12-24T00:00:00Z"))
        val upcoming = device(72, "예정", Instant.parse("2026-12-24T05:00:00Z"), Instant.parse("2026-12-24T06:00:00Z"))
        val annotated = ScheduleLogic.annotate(
            ScheduleLogic.merge(emptyList(), listOf(finished1, finished2, upcoming), today = today), now,
        )
        val rows = ScheduleLogic.displayRows(annotated, today, maxItems = 1)
        assertTrue(rows.none { it is ScheduleLogic.DisplayRow.Overflow })
    }

    private fun annotatedDevices(
        specs: List<Triple<Long, String, String>>,
        today: LocalDate,
        now: Instant,
    ): List<ScheduleLogic.Annotated> {
        val devices = specs.map { (id, title, startIso) ->
            val start = Instant.parse(startIso)
            device(id, title, start, start.plusSeconds(3600))
        }
        return ScheduleLogic.annotate(
            ScheduleLogic.merge(emptyList(), devices, today = today), now,
        )
    }

    @Test
    fun displayRowsWithinExactFitHasNoOverflow() {
        val today = LocalDate.of(2026, 12, 24)
        val now = Instant.parse("2026-12-24T01:00:00Z") // 10:00 KST
        val annotated = annotatedDevices(
            listOf(
                Triple(80L, "오늘1", "2026-12-24T05:00:00Z"),
                Triple(81L, "오늘2", "2026-12-24T06:00:00Z"),
                Triple(82L, "내일1", "2026-12-25T00:00:00Z"),
                Triple(83L, "내일2", "2026-12-25T01:00:00Z"),
            ),
            today, now,
        )
        val rows = ScheduleLogic.displayRowsWithin(annotated, today, maxRows = 6)
        assertEquals(6, rows.size)
        assertTrue(rows.none { it is ScheduleLogic.DisplayRow.Overflow })
        // One row too few: the last item and the overflow line swap places and
        // the count stays exact (not 2 headers-only rows, no orphan header).
        val tight = ScheduleLogic.displayRowsWithin(annotated, today, maxRows = 5)
        assertEquals(4, tight.size)
        assertEquals(ScheduleLogic.DisplayRow.Overflow(2), tight.last())
        assertTrue(tight.first() is ScheduleLogic.DisplayRow.DayHeader)
        assertTrue(tight[tight.size - 2] is ScheduleLogic.DisplayRow.Item)
    }

    @Test
    fun displayRowsWithinNeverLeavesOrphanDayHeader() {
        val today = LocalDate.of(2026, 12, 24)
        val now = Instant.parse("2026-12-24T01:00:00Z")
        val annotated = annotatedDevices(
            listOf(
                Triple(90L, "오늘1", "2026-12-24T05:00:00Z"),
                Triple(91L, "내일1", "2026-12-25T00:00:00Z"),
                Triple(92L, "내일2", "2026-12-25T01:00:00Z"),
                Triple(93L, "내일3", "2026-12-25T02:00:00Z"),
            ),
            today, now,
        )
        for (budget in 1..7) {
            val rows = ScheduleLogic.displayRowsWithin(annotated, today, maxRows = budget)
            assertTrue("budget=$budget rows=$rows", rows.size <= budget)
            assertTrue(
                "budget=$budget orphan header in $rows",
                rows.lastOrNull() !is ScheduleLogic.DisplayRow.DayHeader,
            )
            // Every header is immediately followed by one of its items.
            for (i in rows.indices) {
                if (rows[i] is ScheduleLogic.DisplayRow.DayHeader) {
                    assertTrue(
                        "budget=$budget header at $i not followed by item: $rows",
                        i + 1 < rows.size && rows[i + 1] is ScheduleLogic.DisplayRow.Item,
                    )
                }
            }
        }
        // Tightest useful budget shows today's header+item and an exact overflow.
        val rows = ScheduleLogic.displayRowsWithin(annotated, today, maxRows = 3)
        assertEquals(ScheduleLogic.DisplayRow.DayHeader("오늘"), rows[0])
        assertEquals("오늘1", (rows[1] as ScheduleLogic.DisplayRow.Item).annotated.item.title)
        assertEquals(ScheduleLogic.DisplayRow.Overflow(3), rows[2])
    }

    @Test
    fun displayRowsWithinHandlesZeroOneAndFinishedOnlyHidden() {
        val today = LocalDate.of(2026, 12, 24)
        val now = Instant.parse("2026-12-24T01:00:00Z")
        assertEquals(emptyList<ScheduleLogic.DisplayRow>(), ScheduleLogic.displayRowsWithin(emptyList(), today, 5))
        val one = annotatedDevices(
            listOf(Triple(95L, "하나", "2026-12-24T05:00:00Z")), today, now,
        )
        assertEquals(2, ScheduleLogic.displayRowsWithin(one, today, 2).size)
        // Budget 1 cannot hold header+item, so only the exact overflow remains.
        assertEquals(
            listOf(ScheduleLogic.DisplayRow.Overflow(1)),
            ScheduleLogic.displayRowsWithin(one, today, 1),
        )
        assertTrue(ScheduleLogic.displayRowsWithin(one, today, 0).isEmpty())
        // A finished item dropped to fit is not counted in the overflow.
        val withFinished = annotatedDevices(
            listOf(
                Triple(96L, "끝난 것", "2026-12-23T22:00:00Z"), // 07:00 KST today, finished
                Triple(97L, "예정1", "2026-12-24T05:00:00Z"),
                Triple(98L, "예정2", "2026-12-24T06:00:00Z"),
            ),
            today, now,
        )
        val rows = ScheduleLogic.displayRowsWithin(withFinished, today, maxRows = 3)
        assertEquals(3, rows.size)
        assertTrue(rows.none { it is ScheduleLogic.DisplayRow.Overflow })
        assertEquals(
            listOf("예정1", "예정2"),
            rows.filterIsInstance<ScheduleLogic.DisplayRow.Item>().map { it.annotated.item.title },
        )
    }

    @Test
    fun nextBoundaryIncludesMidnightAndAgentStaleFlip() {
        val now = Instant.parse("2026-12-23T14:00:00Z") // 12-23 23:00 KST
        val reportedAt = Instant.parse("2026-12-23T13:50:00Z") // 22:50 KST, flips stale at 23:05 KST
        val boundary = ScheduleLogic.nextBoundaryInstant(emptyList(), now, reportedAt)
        assertEquals(Instant.parse("2026-12-23T14:05:00Z"), boundary) // reportedAt + 15min, before midnight
    }

    @Test
    fun mergeSortsTodayFirstThenByTime() {
        val nowItems = listOf(
            itin("내일 일정", LocalDate.of(2026, 12, 25), LocalTime.of(9, 0)),
            itin("오늘 늦은 일정", LocalDate.of(2026, 12, 24), LocalTime.of(18, 0)),
            itin("오늘 이른 일정", LocalDate.of(2026, 12, 24), LocalTime.of(9, 0)),
        )
        val merged = ScheduleLogic.merge(nowItems, emptyList())
        assertEquals(listOf("오늘 이른 일정", "오늘 늦은 일정", "내일 일정"), merged.map { it.title })
    }
}
