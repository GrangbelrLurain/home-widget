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
    fun remainingPercent() {
        assertEquals(100, Format.remainingPercent(0))
        assertEquals(72, Format.remainingPercent(28))
        assertEquals(0, Format.remainingPercent(100))
        assertEquals(0, Format.remainingPercent(140))
        assertEquals(100, Format.remainingPercent(-5))
    }

    @Test
    fun resetLabelInKst() {
        val now = Instant.parse("2026-12-23T00:00:00Z")
        assertEquals("12월 23일 14:00 초기화", Format.resetLabel(Instant.parse("2026-12-23T05:00:00Z"), now))
        assertEquals("초기화 시간 정보 없음", Format.resetLabel(null, now))
        assertEquals("초기화 예정 시각 지남", Format.resetLabel(Instant.parse("2026-12-22T00:00:00Z"), now))
    }

    @Test
    fun usageLineShowsRemainingAndUnavailable() {
        val now = Instant.parse("2026-12-23T00:00:00Z")
        val usage = AgentUsage("claude", UsageStatus.OK, listOf(UsageWindow(WindowKind.SESSION, 28, Instant.parse("2026-12-23T05:00:00Z"))))
        assertEquals("Claude 세션 72% 남음 · 12월 23일 14:00 초기화", Format.usageLine(usage, usage.windows[0], now))
        val down = AgentUsage("antigravity", UsageStatus.UNAVAILABLE)
        assertEquals("Antigravity 확인 불가", Format.usageLine(down, UsageWindow(WindowKind.WEEKLY, 0), now))
    }

    @Test
    fun staleAfterFifteenMinutes() {
        val reported = Instant.parse("2026-12-23T00:00:00Z")
        assertFalse(Format.isAgentsStale(reported, Instant.parse("2026-12-23T00:15:00Z")))
        assertTrue(Format.isAgentsStale(reported, Instant.parse("2026-12-23T00:16:00Z")))
        assertTrue(Format.isAgentsStale(null, reported))
        // reported 00:00Z = 09:00 KST; stale text uses the absolute report time, not a baked relative age.
        assertEquals(
            "에이전트 · 09:00 기준 · 오래됨",
            Format.agentsHeader(reported, Instant.parse("2026-12-23T00:32:00Z")),
        )
        assertEquals("에이전트", Format.agentsHeader(reported, Instant.parse("2026-12-23T00:05:00Z")))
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
    fun botStateLabels() {
        assertEquals("작업 중", Format.botStateLabel(BotState.WORKING))
        assertEquals("대기", Format.botStateLabel(BotState.IDLE))
        assertEquals("확인 필요", Format.botStateLabel(BotState.NEEDS_ATTENTION))
        assertEquals("알 수 없음", Format.botStateLabel(BotState.UNKNOWN))
        assertEquals("코덱스 · 작업 중 · 작업자 2", Format.botLine(AgentBot("코덱스", BotState.WORKING, 2)))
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
    fun botLineHidesZeroWorkers() {
        assertEquals("사서 · 확인 필요", Format.botLine(AgentBot("사서", BotState.NEEDS_ATTENTION, 0)))
        assertEquals("집사 · 작업 중 · 작업자 2", Format.botLine(AgentBot("집사", BotState.WORKING, 2)))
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
    fun agentsSummaryTwoLinesFresh() {
        val now = Instant.parse("2026-12-23T01:00:00Z") // 10:00 KST
        val agents = AgentInfo(
            reportedAt = Instant.parse("2026-12-23T00:55:00Z"), // 09:55 KST
            bots = listOf(
                AgentBot("집사", BotState.WORKING, 2),
                AgentBot("사서", BotState.IDLE, 0),
            ),
            usage = listOf(
                AgentUsage("claude", UsageStatus.OK, listOf(UsageWindow(WindowKind.SESSION, 28, null))),
                AgentUsage("antigravity", UsageStatus.OK, listOf(UsageWindow(WindowKind.SESSION, 10, null))),
            ),
        )
        val lines = Format.agentsSummary(agents, now)
        assertEquals("집사 작업 중 · 사서 대기", lines.botsLine)
        assertEquals("Claude 28% 사용 · 09:55 갱신", lines.usageLine)
        assertFalse(lines.botsProblem)
        assertFalse(lines.usageProblem)
    }

    @Test
    fun agentsSummarySkipsUnavailableProvidersAndFlagsProblems() {
        val now = Instant.parse("2026-12-23T01:00:00Z")
        val agents = AgentInfo(
            reportedAt = Instant.parse("2026-12-23T00:28:00Z"), // 09:28 KST, stale
            bots = listOf(AgentBot("집사", BotState.NEEDS_ATTENTION, 0)),
            usage = listOf(
                AgentUsage("claude", UsageStatus.UNAVAILABLE, emptyList()),
                AgentUsage("antigravity", UsageStatus.OK, listOf(UsageWindow(WindowKind.SESSION, 95, null))),
            ),
        )
        val lines = Format.agentsSummary(agents, now)
        assertEquals("집사 확인 필요", lines.botsLine)
        assertTrue(lines.botsProblem) // needs attention
        assertEquals("Antigravity 95% 사용 · 09:28 기준 · 오래됨", lines.usageLine)
        assertTrue(lines.usageProblem) // stale and used >= 90%
    }

    @Test
    fun agentsSummaryShowsWeeklyWindowAtNinetyPercent() {
        val now = Instant.parse("2026-12-23T01:00:00Z")
        val agents = AgentInfo(
            reportedAt = Instant.parse("2026-12-23T00:55:00Z"),
            bots = listOf(AgentBot("집사", BotState.WORKING, 1)),
            usage = listOf(
                AgentUsage(
                    "claude", UsageStatus.OK,
                    listOf(
                        UsageWindow(WindowKind.SESSION, 50, null),
                        UsageWindow(WindowKind.WEEKLY, 95, null),
                    ),
                ),
            ),
        )
        val lines = Format.agentsSummary(agents, now)
        assertEquals("Claude 주간 95% 사용 · 09:55 갱신", lines.usageLine)
        assertTrue(lines.usageProblem)
    }

    @Test
    fun agentsSummaryAlertSearchesEveryProviderWindow() {
        val now = Instant.parse("2026-12-23T01:00:00Z")
        val agents = AgentInfo(
            reportedAt = Instant.parse("2026-12-23T00:55:00Z"),
            bots = emptyList(),
            usage = listOf(
                AgentUsage("claude", UsageStatus.OK, listOf(UsageWindow(WindowKind.SESSION, 10, null))),
                AgentUsage(
                    "antigravity", UsageStatus.OK,
                    listOf(
                        UsageWindow(WindowKind.SESSION, 30, null),
                        UsageWindow(WindowKind.WEEKLY, 92, null),
                    ),
                ),
            ),
        )
        val lines = Format.agentsSummary(agents, now)
        assertEquals("Antigravity 주간 92% 사용 · 09:55 갱신", lines.usageLine)
        assertTrue(lines.usageProblem)
    }

    @Test
    fun agentsSummaryAllProvidersUnavailable() {
        val now = Instant.parse("2026-12-23T01:00:00Z")
        val agents = AgentInfo(
            reportedAt = Instant.parse("2026-12-23T00:55:00Z"),
            bots = emptyList(),
            usage = listOf(AgentUsage("claude", UsageStatus.UNAVAILABLE, emptyList())),
        )
        val lines = Format.agentsSummary(agents, now)
        assertEquals(null, lines.botsLine)
        assertEquals("사용량 확인 불가 · 09:55 갱신", lines.usageLine)
        assertTrue(lines.usageProblem)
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
