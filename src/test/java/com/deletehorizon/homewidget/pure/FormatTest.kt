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
