package com.deletehorizon.homewidget.pure

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

object Format {

    private val dateFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M월 d일 E요일", Locale.KOREAN)
    private val clockFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.KOREAN)
    private val dayShortFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M/d E", Locale.KOREAN)

    fun dateHeader(now: Instant): String = now.atZone(KST).format(dateFmt)

    fun clockLabel(instant: Instant): String = instant.atZone(KST).format(clockFmt)

    fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "오늘"
        today.plusDays(1) -> "내일"
        else -> date.format(dayShortFmt)
    }

    fun gradeLabel(grade: PmGrade?): String = when (grade) {
        PmGrade.GOOD -> "좋음"
        PmGrade.MODERATE -> "보통"
        PmGrade.BAD -> "나쁨"
        PmGrade.VERY_BAD -> "매우나쁨"
        null -> "정보 없음"
    }

    fun pmLine(label: String, value: Int?, grade: PmGrade?): String {
        if (value == null) return "$label 정보 없음"
        return "$label ${value} ${gradeLabel(grade)}"
    }

    /** WMO weather codes (Open-Meteo) to Korean. */
    fun weatherConditionKo(code: Int): String = when (code) {
        0 -> "맑음"
        1 -> "대체로 맑음"
        2 -> "부분적으로 흐림"
        3 -> "흐림"
        45, 48 -> "안개"
        51, 53, 55 -> "이슬비"
        56, 57 -> "어는 이슬비"
        61, 63, 66, 67 -> "비"
        65 -> "폭우"
        71, 73, 77, 85, 86 -> "눈"
        75 -> "폭설"
        80, 81 -> "소나기"
        82 -> "강한 소나기"
        95 -> "뇌우"
        96, 99 -> "뇌우와 우박"
        else -> "기타"
    }

    fun tempLabel(c: Double?): String = c?.let { "${it.roundToInt()}°" } ?: "정보 없음"

    fun todayMinMaxLabel(w: WeatherInfo): String {
        val lo = w.todayMinC?.roundToInt()?.toString() ?: "-"
        val hi = w.todayMaxC?.roundToInt()?.toString() ?: "-"
        return "오늘 최저 ${lo}° 최고 ${hi}°"
    }

    fun weatherSummary(w: WeatherInfo): String {
        val cond = weatherConditionKo(w.code)
        val apparent = w.apparentC?.let { " · 체감 ${it.roundToInt()}°" } ?: ""
        return "${tempLabel(w.temperatureC)} $cond$apparent"
    }

    private val timeFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.KOREAN)
    private val dateTimeAbsFmt: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREAN)

    /** Absolute KST time, with the date when it is not today. Never a baked relative age. */
    fun absoluteTimeLabel(at: Instant, now: Instant): String {
        val zoned = at.atZone(KST)
        return if (zoned.toLocalDate() == todayInKst(now)) {
            zoned.format(timeFmt)
        } else {
            zoned.format(dateTimeAbsFmt)
        }
    }

    fun updatedLabel(at: Instant, now: Instant): String = "${absoluteTimeLabel(at, now)} 업데이트"

    fun ageLabel(from: Instant?, now: Instant): String {
        if (from == null) return "정보 없음"
        val d = Duration.between(from, now)
        if (d.isNegative) return "방금 전"
        val minutes = d.toMinutes()
        return when {
            minutes < 1 -> "방금 전"
            minutes < 60 -> "${minutes}분 전"
            minutes < 60 * 24 -> "${minutes / 60}시간 전"
            else -> "${minutes / (60 * 24)}일 전"
        }
    }

    fun scheduleTimeLabel(item: UnifiedScheduleItem): String {
        if (item.allDay || item.startTime == null) return "종일"
        return item.startTime.format(clockFmt)
    }

    /** Title slot text for a schedule row (the time has its own bold column). */
    fun scheduleTitleText(a: ScheduleLogic.Annotated): String {
        val marker = if (a.ongoing) "● 진행 중 · " else ""
        val place = a.item.place?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
        return "$marker${a.item.title}$place"
    }

    fun weatherLine(w: WeatherInfo, placeLabel: String): String =
        "${tempLabel(w.temperatureC)} ${weatherConditionKo(w.code)} · $placeLabel"

    /**
     * Second weather line: today's high/low and PM grades, e.g.
     * "최고 15° 최저 3° · 미세 보통 · 초미세 좋음". Missing parts are omitted
     * entirely (no "정보 없음", no dangling separators); null when nothing is
     * available. Prefixed with "⚠ " when either grade is BAD or VERY_BAD.
     */
    fun weatherDetailLine(w: WeatherInfo): String? {
        val parts = mutableListOf<String>()
        val temps = mutableListOf<String>()
        w.todayMaxC?.let { temps += "최고 ${it.roundToInt()}°" }
        w.todayMinC?.let { temps += "최저 ${it.roundToInt()}°" }
        if (temps.isNotEmpty()) parts += temps.joinToString(" ")
        w.pm10Grade?.let { parts += "미세 ${gradeLabel(it)}" }
        w.pm25Grade?.let { parts += "초미세 ${gradeLabel(it)}" }
        if (parts.isEmpty()) return null
        val bad = w.pm10Grade == PmGrade.BAD || w.pm10Grade == PmGrade.VERY_BAD ||
            w.pm25Grade == PmGrade.BAD || w.pm25Grade == PmGrade.VERY_BAD
        return (if (bad) "⚠ " else "") + parts.joinToString(" · ")
    }

}
