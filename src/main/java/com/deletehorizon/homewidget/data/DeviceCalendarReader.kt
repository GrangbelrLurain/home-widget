package com.deletehorizon.homewidget.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.deletehorizon.homewidget.pure.DeviceEventRaw
import com.deletehorizon.homewidget.pure.KST
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.pure.todayInKst
import java.time.Instant

data class CalendarInfo(
    val id: Long,
    val name: String,
    val accountType: String?,
    val visible: Boolean,
)

/**
 * Outcome of a calendar read. FAILURE is distinct from an empty success:
 * callers must keep the last good snapshot on failure instead of overwriting
 * it with "no events".
 */
sealed class CalendarReadResult {
    data class Success(val events: List<DeviceEventRaw>) : CalendarReadResult()
    object Failure : CalendarReadResult()
    object NoPermission : CalendarReadResult()
}

/** This server's subscribed iCal feed calendar name; excluded from defaults to avoid duplicates. */
const val SERVER_FEED_CALENDAR_NAME = "여행 일정"

object DeviceCalendarReader {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun listCalendars(context: Context): List<CalendarInfo> {
        if (!hasPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.VISIBLE,
        )
        val out = mutableListOf<CalendarInfo>()
        try {
            context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, null, null, null)
                ?.use { c ->
                    while (c.moveToNext()) {
                        out += CalendarInfo(
                            id = c.getLong(0),
                            name = c.getString(1) ?: "",
                            accountType = if (c.isNull(2)) null else c.getString(2),
                            visible = c.getInt(3) != 0,
                        )
                    }
                }
        } catch (_: Exception) {
            return out
        }
        return out
    }

    /**
     * Default selection: visible Google calendars, falling back to all visible ones.
     * The calendar named exactly "여행 일정" (this server's subscribed feed) is
     * left unselected by default because its events duplicate the itinerary.
     */
    fun defaultCalendarIds(calendars: List<CalendarInfo>): Set<Long> {
        val eligible = calendars.filter { it.name.trim() != SERVER_FEED_CALENDAR_NAME }
        val googleVisible = eligible
            .filter { it.visible && it.accountType?.contains("google", ignoreCase = true) == true }
            .map { it.id }.toSet()
        if (googleVisible.isNotEmpty()) return googleVisible
        return eligible.filter { it.visible }.map { it.id }.toSet()
    }

    /**
     * Instances for [today, today+7 days) in Asia/Seoul. Instances expands
     * recurring and multi-day events. All-day rows keep their UTC-midnight
     * instants; [com.deletehorizon.homewidget.pure.ScheduleLogic] interprets them.
     */
    fun readEvents(
        context: Context,
        prefs: WidgetPrefs,
        now: Instant = Instant.now(),
        resolver: ContentResolver = context.contentResolver,
    ): CalendarReadResult {
        if (!hasPermission(context)) return CalendarReadResult.NoPermission
        val today = todayInKst(now)
        val begin = today.atStartOfDay(KST).toInstant()
        val end = today.plusDays(7).atStartOfDay(KST).toInstant()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(begin.toEpochMilli().toString())
            .appendPath(end.toEpochMilli().toString())
            .build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            CalendarContract.Instances.STATUS,
        )
        val events = mutableListOf<DeviceEventRaw>()
        try {
            if (prefs.calendarsConfigured && prefs.selectedCalendarIds.isEmpty()) {
                return CalendarReadResult.Success(emptyList())
            }
            val selection: String?
            val args: Array<String>?
            if (prefs.selectedCalendarIds.isNotEmpty()) {
                val placeholders = prefs.selectedCalendarIds.joinToString(",") { "?" }
                selection = "${CalendarContract.Instances.CALENDAR_ID} IN ($placeholders)"
                args = prefs.selectedCalendarIds.map { it.toString() }.toTypedArray()
            } else {
                selection = null
                args = null
            }
            resolver.query(uri, projection, selection, args, "${CalendarContract.Instances.BEGIN} ASC")
                ?.use { c ->
                    while (c.moveToNext()) {
                        val eventId = c.getLong(0)
                        val title = c.getString(1) ?: continue
                        events += DeviceEventRaw(
                            eventId = eventId,
                            title = title,
                            start = Instant.ofEpochMilli(c.getLong(2)),
                            end = Instant.ofEpochMilli(c.getLong(3)),
                            allDay = c.getInt(4) != 0,
                            calendarId = c.getLong(5),
                            syncId = null, // filled below
                            // STATUS is an integer column (Events.STATUS_CANCELED = 2).
                            status = if (c.isNull(8)) null else c.getInt(8),
                            selfAttendeeStatus = if (c.isNull(7)) null else c.getInt(7),
                            location = if (c.isNull(6)) null else c.getString(6),
                        )
                    }
                }
        } catch (_: Exception) {
            // A failed or partial read is NOT "no events": keep the caller's snapshot.
            return CalendarReadResult.Failure
        }
        if (events.isEmpty()) return CalendarReadResult.Success(events)
        val ids = readSyncIds(resolver, events.map { it.eventId }.distinct())
        return CalendarReadResult.Success(
            events.map { e ->
                val (syncId, uid) = ids[e.eventId] ?: (null to null)
                e.copy(syncId = syncId, uid2445 = uid)
            }
        )
    }

    /**
     * Reads _SYNC_ID ("_sync_id") and UID_2445 through the framework constants.
     * Providers differ: some reject one of the columns, so each projection is
     * tried in turn and a rejection falls through to the next. Sync ids are
     * only a dedupe optimisation (UID matching survives server-side edits that
     * break title+start matching), so total failure here is not a read failure.
     */
    private fun readSyncIds(resolver: ContentResolver, eventIds: List<Long>): Map<Long, Pair<String?, String?>> {
        if (eventIds.isEmpty()) return emptyMap()
        val placeholders = eventIds.joinToString(",") { "?" }
        val selection = "${CalendarContract.Events._ID} IN ($placeholders)"
        val args = eventIds.map { it.toString() }.toTypedArray()
        val attempts: List<Array<String>> = listOf(
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events._SYNC_ID, CalendarContract.Events.UID_2445),
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events._SYNC_ID),
            arrayOf(CalendarContract.Events._ID, CalendarContract.Events.UID_2445),
        )
        for (projection in attempts) {
            val out = mutableMapOf<Long, Pair<String?, String?>>()
            try {
                resolver.query(CalendarContract.Events.CONTENT_URI, projection, selection, args, null)
                    ?.use { c ->
                        while (c.moveToNext()) {
                            val syncId = if (projection.size > 1 && !c.isNull(1)) c.getString(1) else null
                            val uid = if (projection.size > 2 && !c.isNull(2)) c.getString(2) else null
                            out[c.getLong(0)] = syncId to uid
                        }
                    }
                return out
            } catch (_: Exception) {
                // Provider rejected this projection; try the next one.
            }
        }
        return emptyMap()
    }

    /** View intent data for a device event in the calendar app. */
    fun eventUri(eventId: Long): Uri = Uri.parse("content://com.android.calendar/events/$eventId")
}
