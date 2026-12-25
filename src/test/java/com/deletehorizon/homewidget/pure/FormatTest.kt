package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FormatTest {

    @Test
    fun pm10GradeBoundaries() {
        assertEquals(PmGrade.GOOD, PmGradeFallback.pm10(30))
        assertEquals(PmGrade.MODERATE, PmGradeFallback.pm10(31))
        assertEquals(PmGrade.MODERATE, PmGradeFallback.pm10(80))
        assertEquals(PmGrade.BAD, PmGradeFallback.pm10(81))
        assertEquals(PmGrade.BAD, PmGradeFallback.pm10(150))
        assertEquals(PmGrade.VERY_BAD, PmGradeFallback.pm10(151))
        assertEquals(null, PmGradeFallback.pm10(null))
    }

    @Test
    fun pm25GradeBoundaries() {
        assertEquals(PmGrade.GOOD, PmGradeFallback.pm25(15))
        assertEquals(PmGrade.MODERATE, PmGradeFallback.pm25(16))
        assertEquals(PmGrade.MODERATE, PmGradeFallback.pm25(35))
        assertEquals(PmGrade.BAD, PmGradeFallback.pm25(36))
        assertEquals(PmGrade.BAD, PmGradeFallback.pm25(75))
        assertEquals(PmGrade.VERY_BAD, PmGradeFallback.pm25(76))
    }

    @Test
    fun koreanGradeLabels() {
        assertEquals("좋음", Format.gradeLabel(PmGrade.GOOD))
        assertEquals("보통", Format.gradeLabel(PmGrade.MODERATE))
        assertEquals("나쁨", Format.gradeLabel(PmGrade.BAD))
        assertEquals("매우나쁨", Format.gradeLabel(PmGrade.VERY_BAD))
        assertEquals("미세먼지 35 보통", Format.pmLine("미세먼지", 35, PmGrade.MODERATE))
        assertEquals("미세먼지 정보 없음", Format.pmLine("미세먼지", null, null))
    }

    @Test
    fun ageLabel() {
        val from = Instant.parse("2026-12-23T00:00:00Z")
        assertEquals("방금 전", Format.ageLabel(from, Instant.parse("2026-12-23T00:00:30Z")))
        assertEquals("5분 전", Format.ageLabel(from, Instant.parse("2026-12-23T00:05:00Z")))
        assertEquals("2시간 전", Format.ageLabel(from, Instant.parse("2026-12-23T02:00:00Z")))
        assertEquals("1일 전", Format.ageLabel(from, Instant.parse("2026-12-24T01:00:00Z")))
        assertEquals("정보 없음", Format.ageLabel(null, from))
    }

    @Test
    fun weatherConditionKorean() {
        assertEquals("맑음", Format.weatherConditionKo(0))
        assertEquals("흐림", Format.weatherConditionKo(3))
        assertEquals("비", Format.weatherConditionKo(61))
        assertEquals("폭우", Format.weatherConditionKo(65))
        assertEquals("눈", Format.weatherConditionKo(71))
        assertEquals("뇌우", Format.weatherConditionKo(95))
        assertEquals("기타", Format.weatherConditionKo(999))
    }

    @Test
    fun dateHeaderUsesKst() {
        // 2026-12-23T15:30Z is already 12-24 in KST.
        assertEquals("12월 24일 목요일", Format.dateHeader(Instant.parse("2026-12-23T15:30:00Z")))
    }

    @Test
    fun absoluteUpdatedLabel() {
        val now = Instant.parse("2026-12-23T03:00:00Z") // 12:00 KST, 12-23
        assertEquals(
            "10:05 업데이트",
            Format.updatedLabel(Instant.parse("2026-12-23T01:05:00Z"), now),
        )
        assertEquals(
            "12월 22일 09:05 업데이트",
            Format.updatedLabel(Instant.parse("2026-12-22T00:05:00Z"), now),
        )
    }

    @Test
    fun weatherLineIsOneLineWithPlace() {
        val w = WeatherInfo(temperatureC = 3.0, code = 3, isDay = true)
        assertEquals("3° 흐림 · 서울", Format.weatherLine(w, "서울"))
    }

    private fun detailWeather(
        maxC: Double? = 15.0,
        minC: Double? = 3.0,
        pm10: PmGrade? = PmGrade.MODERATE,
        pm25: PmGrade? = PmGrade.GOOD,
    ) = WeatherInfo(
        temperatureC = 10.0, code = 0, todayMaxC = maxC, todayMinC = minC,
        pm10Grade = pm10, pm25Grade = pm25,
    )

    @Test
    fun weatherDetailLineFull() {
        assertEquals(
            "최고 15° 최저 3° · 미세 보통 · 초미세 좋음",
            Format.weatherDetailLine(detailWeather()),
        )
    }

    @Test
    fun weatherDetailLineOmitsEachMissingPart() {
        assertEquals(
            "최저 3° · 미세 보통 · 초미세 좋음",
            Format.weatherDetailLine(detailWeather(maxC = null)),
        )
        assertEquals(
            "최고 15° · 미세 보통 · 초미세 좋음",
            Format.weatherDetailLine(detailWeather(minC = null)),
        )
        assertEquals(
            "최고 15° 최저 3° · 초미세 좋음",
            Format.weatherDetailLine(detailWeather(pm10 = null)),
        )
        assertEquals(
            "최고 15° 최저 3° · 미세 보통",
            Format.weatherDetailLine(detailWeather(pm25 = null)),
        )
        assertEquals(
            "최고 15° 최저 3°",
            Format.weatherDetailLine(detailWeather(pm10 = null, pm25 = null)),
        )
        assertEquals(
            "미세 보통",
            Format.weatherDetailLine(detailWeather(maxC = null, minC = null, pm25 = null)),
        )
        assertEquals(
            "초미세 좋음",
            Format.weatherDetailLine(detailWeather(maxC = null, minC = null, pm10 = null)),
        )
    }

    @Test
    fun weatherDetailLineNullWhenNothingAvailable() {
        assertEquals(
            null,
            Format.weatherDetailLine(
                detailWeather(maxC = null, minC = null, pm10 = null, pm25 = null),
            ),
        )
    }

    @Test
    fun weatherDetailLineNegativeTempsAndRounding() {
        assertEquals(
            "최고 -2° 최저 -10°",
            Format.weatherDetailLine(
                detailWeather(maxC = -2.4, minC = -9.6, pm10 = null, pm25 = null),
            ),
        )
    }

    @Test
    fun weatherDetailLineBadGradePrefix() {
        assertEquals(
            "⚠ 최고 15° 최저 3° · 미세 나쁨 · 초미세 좋음",
            Format.weatherDetailLine(detailWeather(pm10 = PmGrade.BAD)),
        )
        assertEquals(
            "⚠ 최고 15° 최저 3° · 미세 보통 · 초미세 매우나쁨",
            Format.weatherDetailLine(detailWeather(pm25 = PmGrade.VERY_BAD)),
        )
        // GOOD/MODERATE never get the prefix (also covered by the full line).
        assertEquals(
            "⚠ 미세 나쁨",
            Format.weatherDetailLine(
                detailWeather(maxC = null, minC = null, pm10 = PmGrade.BAD, pm25 = null),
            ),
        )
    }

    @Test
    fun dayLabelsTodayTomorrowDayAfterAndLater() {
        val today = java.time.LocalDate.of(2026, 12, 25) // Friday
        assertEquals("오늘", Format.dayLabel(today, today))
        assertEquals("12/26 토 · 내일", Format.dayLabel(today.plusDays(1), today))
        assertEquals("12/27 일 · 모레", Format.dayLabel(today.plusDays(2), today))
        assertEquals("12/28 월 · 3일 뒤", Format.dayLabel(today.plusDays(3), today))
        assertEquals("12/29 화 · 4일 뒤", Format.dayLabel(today.plusDays(4), today))
    }

    @Test
    fun dayLabelsMonthAndYearRollover() {
        val newYearsEve = java.time.LocalDate.of(2026, 12, 31) // Thursday
        assertEquals("1/1 금 · 내일", Format.dayLabel(java.time.LocalDate.of(2027, 1, 1), newYearsEve))
        assertEquals("1/2 토 · 모레", Format.dayLabel(java.time.LocalDate.of(2027, 1, 2), newYearsEve))
        assertEquals("1/3 일 · 3일 뒤", Format.dayLabel(java.time.LocalDate.of(2027, 1, 3), newYearsEve))
        // Past dates keep the plain short label (no relative suffix).
        assertEquals("12/30 수", Format.dayLabel(java.time.LocalDate.of(2026, 12, 30), newYearsEve))
    }

    private fun item(
        title: String,
        place: String? = null,
        start: Instant,
        allDay: Boolean = false,
        date: java.time.LocalDate? = null,
    ) = UnifiedScheduleItem(
        source = ScheduleSource.DEVICE,
        title = title,
        place = place,
        date = date ?: start.atZone(KST).toLocalDate(),
        startTime = if (allDay) null else start.atZone(KST).toLocalTime(),
        startInstant = start,
        endInstant = start.plusSeconds(3600),
        allDay = allDay,
        deviceEventId = 1,
    )

    private fun annotated(item: UnifiedScheduleItem, next: Boolean = false) =
        ScheduleLogic.Annotated(item, next = next)

    // 10:00 KST on 2026-12-24.
    private val titleNow: Instant = Instant.parse("2026-12-24T01:00:00Z")

    @Test
    fun remainingTimeLabelAtHalfHourBoundaries() {
        fun text(minutesAhead: Long): String {
            val a = annotated(item("다음 일정", start = titleNow.plusSeconds(minutesAhead * 60)), next = true)
            return Format.scheduleTitleText(a, titleNow)
        }
        // Exact half-hour ties already carry the new (lower) label, matching
        // the alarm boundary at start-(k+0.5)h (see ScheduleLogic).
        assertEquals("다음 일정 · 곧 시작", text(29))
        assertEquals("다음 일정 · 곧 시작", text(30))
        assertEquals("다음 일정 · 약 1시간 뒤", text(31))
        assertEquals("다음 일정 · 약 1시간 뒤", text(89))
        assertEquals("다음 일정 · 약 1시간 뒤", text(90))
        assertEquals("다음 일정 · 약 2시간 뒤", text(91))
        assertEquals("다음 일정 · 약 5시간 뒤", text(300))
    }

    @Test
    fun remainingTimeLabelOnlyForTodayTimedNextItem() {
        // Starts another day: no label even though it is next.
        val tomorrow = annotated(
            item("내일 일정", start = Instant.parse("2026-12-25T01:00:00Z")),
            next = true,
        )
        assertEquals("내일 일정", Format.scheduleTitleText(tomorrow, titleNow))
        // All-day: no label.
        val allDay = annotated(
            item(
                "종일 일정",
                start = Instant.parse("2026-12-25T00:00:00Z"),
                allDay = true,
                date = java.time.LocalDate.of(2026, 12, 25),
            ),
            next = true,
        )
        assertEquals(null, Format.remainingTimeLabel(allDay, titleNow))
        // Not the next item: no label.
        val later = annotated(item("뒤 일정", start = titleNow.plusSeconds(3600)), next = false)
        assertEquals(null, Format.remainingTimeLabel(later, titleNow))
        assertEquals("뒤 일정", Format.scheduleTitleText(later, titleNow))
        // Already started: no label.
        val started = annotated(item("시작한 일정", start = titleNow.minusSeconds(600)), next = true)
        assertEquals(null, Format.remainingTimeLabel(started, titleNow))
    }

    @Test
    fun remainingTimeLabelGoesBeforePlace() {
        val a = annotated(
            item("회의", place = "회의실", start = titleNow.plusSeconds(2 * 3600)),
            next = true,
        )
        val parts = Format.scheduleTitleParts(a, titleNow)
        assertEquals("회의 · 약 2시간 뒤 · 회의실", parts.text)
        assertEquals(" · 회의실", parts.text.substring(parts.placeStart))
    }

    @Test
    fun placeOmittedWhenTitleAlreadyContainsIt() {
        fun partsOf(title: String, place: String?) =
            Format.scheduleTitleParts(annotated(item(title, place = place, start = titleNow)))
        // Equal after normalization (the spec example).
        assertEquals("낙산사", partsOf("낙산사", "낙산사").text)
        assertEquals(-1, partsOf("낙산사", "낙산사").placeStart)
        // Title contains the place.
        assertEquals("낙산사 산책", partsOf("낙산사 산책", "낙산사").text)
        // Normalization: case and repeated spaces do not matter.
        val normalized = partsOf("  Naksan   Temple tour ", "naksan temple")
        assertEquals(-1, normalized.placeStart)
        // A distinct place is kept, dimmed-span range covers " · place".
        val kept = partsOf("회의", "회의실")
        assertEquals("회의 · 회의실", kept.text)
        assertEquals(" · 회의실", kept.text.substring(kept.placeStart))
        // Blank/absent place: nothing appended.
        assertEquals("회의", partsOf("회의", null).text)
        assertEquals("회의", partsOf("회의", "   ").text)
    }

    @Test
    fun scheduleEmptyShowsPermissionHintOnlyInScheduleArea() {
        assertEquals(
            "캘린더 권한을 허용해 주세요",
            StateText.scheduleEmptyText(
                FetchStatus.NOT_CONFIGURED, hasAnyData = false, calendarNoPermission = true,
            ),
        )
        assertEquals(
            "일정 없음",
            StateText.scheduleEmptyText(
                FetchStatus.NOT_CONFIGURED, hasAnyData = false, calendarNoPermission = false,
            ),
        )
    }

    @Test
    fun scheduleEmptyOnlyWhenEverySourceLoaded() {
        // Calendar read failed: never claim there are no events.
        assertEquals(
            "일정을 불러오지 못했어요",
            StateText.scheduleEmptyText(FetchStatus.OK, hasAnyData = false, calendarFailed = true),
        )
        assertEquals(
            "일정 없음",
            StateText.scheduleEmptyText(FetchStatus.OK, hasAnyData = false, calendarFailed = false),
        )
    }

    @Test
    fun stateTextNeverClaimsNoScheduleWhenLoadingFailed() {
        assertEquals("일정 없음", StateText.scheduleEmptyText(FetchStatus.OK, hasAnyData = false))
        assertEquals("일정을 불러오지 못했어요", StateText.scheduleEmptyText(FetchStatus.OFFLINE, hasAnyData = false))
        // Unauthorized is said only once under the date; no token text here.
        assertEquals("일정 없음", StateText.scheduleEmptyText(FetchStatus.UNAUTHORIZED, hasAnyData = false))
        assertEquals("토큰 확인 필요", StateText.banner(FetchStatus.UNAUTHORIZED, hasCache = true, fetchedAt = Instant.EPOCH, now = Instant.EPOCH))
        // Offline with a good cache shows no banner; the cached data times are
        // shown absolutely on the agent line instead.
        assertEquals(
            null,
            StateText.banner(FetchStatus.OFFLINE, hasCache = true, fetchedAt = Instant.parse("2026-12-23T00:00:00Z"), now = Instant.parse("2026-12-23T00:32:00Z")),
        )
        // Older than one hour: one absolute 기준 line, dated when not today.
        assertEquals(
            "연결 없음 · 08:31 기준",
            StateText.banner(
                FetchStatus.OFFLINE, hasCache = true,
                fetchedAt = Instant.parse("2026-12-22T23:31:00Z"),
                now = Instant.parse("2026-12-23T00:32:00Z"),
            ),
        )
        assertEquals(
            "연결 없음 · 12월 22일 09:00 기준",
            StateText.banner(
                FetchStatus.OFFLINE, hasCache = true,
                fetchedAt = Instant.parse("2026-12-22T00:00:00Z"),
                now = Instant.parse("2026-12-23T00:32:00Z"),
            ),
        )
        assertEquals(
            "설정에서 서버와 토큰을 입력해 주세요",
            StateText.banner(FetchStatus.NOT_CONFIGURED, hasCache = false, fetchedAt = null, now = Instant.EPOCH),
        )
        assertEquals("데이터를 불러오지 못했어요", StateText.banner(FetchStatus.OFFLINE, hasCache = false, fetchedAt = null, now = Instant.EPOCH))
    }
}
