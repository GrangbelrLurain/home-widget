package com.deletehorizon.homewidget.pure

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

enum class PmGrade { GOOD, MODERATE, BAD, VERY_BAD }

data class WeatherInfo(
    val temperatureC: Double,
    val apparentC: Double? = null,
    val code: Int,
    val isDay: Boolean = true,
    val todayMinC: Double? = null,
    val todayMaxC: Double? = null,
    val pm10: Int? = null,
    val pm25: Int? = null,
    val pm10Grade: PmGrade? = null,
    val pm25Grade: PmGrade? = null,
    val observedAt: Instant? = null,
)

/**
 * One server-supplied map search action (see the mapSearches contract):
 * the widget opens [appHref] first and falls back to [href]; it never
 * builds a search URL from [keyword] itself. [type] is kept verbatim so
 * kinds the server adds later still display without an app update.
 */
data class MapSearchEntry(
    val type: String,
    val label: String,
    val keyword: String,
    val href: String,
    val appHref: String? = null,
)

data class ItineraryItem(
    val id: String,
    val tripId: String,
    val tripTitle: String,
    val title: String,
    val date: LocalDate,
    val startTime: LocalTime? = null,
    val placeName: String? = null,
    val url: String = "",
    /** Street address from newer servers; null on old servers. */
    val address: String? = null,
    /** Coordinates are kept only as a valid pair (see DashboardParser). */
    val lat: Double? = null,
    val lng: Double? = null,
    /** Saved map link (Naver/Google) from newer servers; null on old servers. */
    val mapUrl: String? = null,
    /**
     * Server map searches; null when the field is absent (old server, old
     * cache, device-calendar item), an empty list when the server sent
     * `[]` (searches explicitly turned off for this item).
     */
    val mapSearches: List<MapSearchEntry>? = null,
)

data class Dashboard(
    val generatedAt: Instant? = null,
    val timezone: String? = null,
    val weather: WeatherInfo? = null,
    val itinerary: List<ItineraryItem> = emptyList(),
    // The server's "agents" field, when present, is deliberately not parsed:
    // the widget no longer shows agent status.
)

/** Raw device-calendar row as read by the Android adapter. Kept Android-free for JVM tests. */
data class DeviceEventRaw(
    val eventId: Long,
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean = false,
    val calendarId: Long = 0,
    val syncId: String? = null,
    /** CalendarContract.Events.STATUS as a typed int (STATUS_CANCELED = 2). */
    val status: Int? = null,
    val selfAttendeeStatus: Int? = null,
    val location: String? = null,
    /** CalendarContract.Events.UID_2445, when the provider exposes it. */
    val uid2445: String? = null,
)

enum class ScheduleSource { ITINERARY, DEVICE }

data class UnifiedScheduleItem(
    val source: ScheduleSource,
    val title: String,
    val place: String? = null,
    val date: LocalDate,
    val startTime: LocalTime? = null,
    val startInstant: Instant? = null,
    val endInstant: Instant? = null,
    val allDay: Boolean = false,
    val url: String? = null,
    val deviceEventId: Long? = null,
    val tripTitle: String? = null,
    /** Last covered calendar date for all-day/untimed items (inclusive). */
    val endDateInclusive: LocalDate? = null,
    /** Stable itinerary item id (detail-sheet key); null for device events. */
    val itineraryId: String? = null,
    val address: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val mapUrl: String? = null,
    /** Same distinction as [ItineraryItem.mapSearches]: null = absent, [] = off. */
    val mapSearches: List<MapSearchEntry>? = null,
)

enum class Placement { CENTER_EMPTY, TOP, BOTTOM }
enum class TextAlignmentSetting { LEFT, RIGHT }
enum class TextSizeSetting { SMALL, NORMAL, LARGE }

data class WidgetPrefs(
    val baseUrl: String = DEFAULT_BASE_URL,
    val showDateWeather: Boolean = true,
    val showSchedule: Boolean = true,
    /** Show the bottom app shortcut row (default on). */
    val showAppShortcuts: Boolean = true,
    /** Selected shortcut apps as flattened ComponentName strings, in display order (max 6). */
    val appShortcutComponents: List<String> = emptyList(),
    val placement: Placement = Placement.CENTER_EMPTY,
    val alignment: TextAlignmentSetting = TextAlignmentSetting.LEFT,
    val textSize: TextSizeSetting = TextSizeSetting.NORMAL,
    val marginDp: Int = 20,
    val latitude: Double = 37.5665,
    val longitude: Double = 126.9780,
    val locationLabel: String = "서울",
    val selectedCalendarIds: Set<Long> = emptySet(),
    /** False until the user has confirmed a calendar selection in settings. */
    val calendarsConfigured: Boolean = false,
) {
    companion object {
        const val DEFAULT_BASE_URL = ""
    }
}

data class CityPreset(val label: String, val latitude: Double, val longitude: Double)

val CITY_PRESETS: List<CityPreset> = listOf(
    CityPreset("서울", 37.5665, 126.9780),
    CityPreset("부산", 35.1796, 129.0756),
    CityPreset("대구", 35.8714, 128.6014),
    CityPreset("인천", 37.4563, 126.7052),
    CityPreset("광주", 35.1595, 126.8526),
    CityPreset("대전", 36.3504, 127.3845),
    CityPreset("울산", 35.5384, 129.3114),
    CityPreset("수원", 37.2636, 127.0286),
    CityPreset("제주", 33.4996, 126.5312),
)

enum class FetchStatus { OK, UNAUTHORIZED, OFFLINE, NOT_CONFIGURED, UNKNOWN }

/** Outcome of the last device-calendar read; FAILURE must not overwrite the good snapshot. */
enum class CalendarLoadStatus { SUCCESS, FAILURE, NO_PERMISSION, NOT_READ }
