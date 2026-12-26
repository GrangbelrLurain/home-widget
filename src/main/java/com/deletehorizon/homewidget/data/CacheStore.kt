package com.deletehorizon.homewidget.data

import android.content.Context
import com.deletehorizon.homewidget.pure.CalendarLoadStatus
import com.deletehorizon.homewidget.pure.FetchStatus
import java.time.Instant

class CacheStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Last good dashboard body, verbatim. Never overwritten by a failed fetch. */
    var dashboardJson: String?
        get() = prefs.getString(KEY_DASHBOARD, null)
        set(value) = prefs.edit().putString(KEY_DASHBOARD, value).apply()

    var dashboardFetchedAt: Instant?
        get() = prefs.getLong(KEY_FETCHED_AT, -1L).takeIf { it >= 0 }?.let { Instant.ofEpochMilli(it) }
        set(value) = prefs.edit().putLong(KEY_FETCHED_AT, value?.toEpochMilli() ?: -1L).apply()

    var fetchStatus: FetchStatus
        get() = runCatching { FetchStatus.valueOf(prefs.getString(KEY_STATUS, FetchStatus.NOT_CONFIGURED.name)!!) }
            .getOrDefault(FetchStatus.UNKNOWN)
        set(value) = prefs.edit().putString(KEY_STATUS, value.name).apply()

    var deviceEventsJson: String?
        get() = prefs.getString(KEY_EVENTS, null)
        set(value) = prefs.edit().putString(KEY_EVENTS, value).apply()

    var calendarLoadStatus: CalendarLoadStatus
        get() = runCatching {
            CalendarLoadStatus.valueOf(prefs.getString(KEY_CALENDAR_STATUS, CalendarLoadStatus.NOT_READ.name)!!)
        }.getOrDefault(CalendarLoadStatus.NOT_READ)
        set(value) = prefs.edit().putString(KEY_CALENDAR_STATUS, value.name).apply()

    var deviceEventsReadAt: Instant?
        get() = prefs.getLong(KEY_EVENTS_AT, -1L).takeIf { it >= 0 }?.let { Instant.ofEpochMilli(it) }
        set(value) = prefs.edit().putLong(KEY_EVENTS_AT, value?.toEpochMilli() ?: -1L).apply()

    /**
     * Start of the current manual refresh, while the widget shows its
     * progress indicator. Cleared by the refresh worker when it finishes;
     * renders 30s later ignore a leftover value (see RefreshProgress), so a
     * killed worker never leaves the spinner stuck.
     */
    var refreshStartedAt: Instant?
        get() = prefs.getLong(KEY_REFRESH_STARTED_AT, -1L).takeIf { it >= 0 }?.let { Instant.ofEpochMilli(it) }
        set(value) = prefs.edit().putLong(KEY_REFRESH_STARTED_AT, value?.toEpochMilli() ?: -1L).apply()

    /**
     * Owner token of the in-progress manual refresh. Only the worker run
     * carrying this id may clear the marker, so a periodic/calendar pass
     * finishing in between never hides a manual refresh still running.
     */
    var refreshRunId: String?
        get() = prefs.getString(KEY_REFRESH_RUN_ID, null)
        set(value) = prefs.edit().putString(KEY_REFRESH_RUN_ID, value).apply()

    /** Stores the refresh start time and its owner run id in a single edit. */
    fun saveRefreshMarker(startedAt: Instant, runId: String) {
        prefs.edit()
            .putLong(KEY_REFRESH_STARTED_AT, startedAt.toEpochMilli())
            .putString(KEY_REFRESH_RUN_ID, runId)
            .apply()
    }

    /** Clears the marker only when [runId] is still the recorded owner. */
    fun clearRefreshMarkerIfOwner(runId: String?): Boolean {
        if (runId == null || refreshRunId != runId) return false
        prefs.edit()
            .putLong(KEY_REFRESH_STARTED_AT, -1L)
            .remove(KEY_REFRESH_RUN_ID)
            .apply()
        return true
    }

    fun saveGoodDashboard(json: String, at: Instant) {
        prefs.edit()
            .putString(KEY_DASHBOARD, json)
            .putLong(KEY_FETCHED_AT, at.toEpochMilli())
            .putString(KEY_STATUS, FetchStatus.OK.name)
            .apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val FILE = "widget_cache"
        private const val KEY_DASHBOARD = "dashboard_json"
        private const val KEY_FETCHED_AT = "dashboard_fetched_at"
        private const val KEY_STATUS = "fetch_status"
        private const val KEY_CALENDAR_STATUS = "calendar_load_status"
        private const val KEY_EVENTS = "device_events_json"
        private const val KEY_EVENTS_AT = "device_events_read_at"
        private const val KEY_REFRESH_STARTED_AT = "refresh_started_at"
        private const val KEY_REFRESH_RUN_ID = "refresh_run_id"
    }
}
