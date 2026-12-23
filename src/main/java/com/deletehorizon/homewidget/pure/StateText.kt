package com.deletehorizon.homewidget.pure

import java.time.Instant

object StateText {

    /**
     * The single status line under the date, or null when healthy.
     * Unconfigured shows exactly one line (never repeated elsewhere).
     */
    fun banner(
        status: FetchStatus,
        hasCache: Boolean,
        fetchedAt: Instant?,
        now: Instant,
    ): String? = when (status) {
        FetchStatus.NOT_CONFIGURED -> "설정에서 서버와 토큰을 입력해 주세요"
        FetchStatus.UNAUTHORIZED -> "토큰 확인 필요"
        FetchStatus.OFFLINE -> when {
            !hasCache -> "데이터를 불러오지 못했어요"
            fetchedAt != null &&
                java.time.Duration.between(fetchedAt, now).toMinutes() > 60 ->
                "연결 없음 · ${Format.absoluteTimeLabel(fetchedAt, now)} 기준"
            else -> null
        }
        FetchStatus.UNKNOWN ->
            if (hasCache) null else "데이터를 불러오지 못했어요"
        FetchStatus.OK -> null
    }

    /**
     * Schedule empty-state text. "일정 없음" appears only when every enabled
     * source loaded successfully; a failed calendar read or a missing calendar
     * permission is said so here (and only here).
     */
    fun scheduleEmptyText(
        status: FetchStatus,
        hasAnyData: Boolean,
        calendarFailed: Boolean = false,
        calendarNoPermission: Boolean = false,
    ): String {
        if (hasAnyData) return ""
        if (calendarFailed) return "일정을 불러오지 못했어요"
        if (calendarNoPermission) return "캘린더 권한을 허용해 주세요"
        return when (status) {
            // UNAUTHORIZED is said once under the date; the schedule area stays quiet.
            FetchStatus.OK, FetchStatus.NOT_CONFIGURED, FetchStatus.UNAUTHORIZED -> "일정 없음"
            FetchStatus.OFFLINE, FetchStatus.UNKNOWN -> "일정을 불러오지 못했어요"
        }
    }
}
