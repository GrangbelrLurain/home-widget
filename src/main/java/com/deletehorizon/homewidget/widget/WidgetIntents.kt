package com.deletehorizon.homewidget.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.ComponentName
import android.provider.CalendarContract
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.pure.CalendarInsert
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.pure.ScheduleSource
import com.deletehorizon.homewidget.pure.UnifiedScheduleItem
import com.deletehorizon.homewidget.ui.AllAppsActivity
import com.deletehorizon.homewidget.ui.AppShortcutLauncherActivity
import com.deletehorizon.homewidget.ui.EventDetailActivity
import java.time.Instant
import java.time.LocalDate

object WidgetIntents {

    const val ACTION_REFRESH = "com.deletehorizon.homewidget.ACTION_REFRESH_WIDGET"
    const val ACTION_EVENT_ALARM = "com.deletehorizon.homewidget.ACTION_EVENT_ALARM"
    const val ACTION_REFRESH_EXPIRY = "com.deletehorizon.homewidget.ACTION_REFRESH_EXPIRY"

    /** Fixed action on the app-column template; the trampoline requires it. */
    const val ACTION_LAUNCH_APP_SHORTCUT = "com.deletehorizon.homewidget.ACTION_LAUNCH_APP_SHORTCUT"

    private fun activityPending(context: Context, intent: Intent, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun broadcastPending(context: Context, intent: Intent, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Main date-line tap: open the calendar app at today (1.5.0 behaviour). */
    fun calendarIntent(context: Context, now: Instant = Instant.now()): Intent {
        val view = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("content://com.android.calendar/time/${now.toEpochMilli()}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (context.packageManager.resolveActivity(view, 0) != null) return view
        for (pkg in listOf("com.google.android.calendar", "com.android.calendar", "com.samsung.android.calendar")) {
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { return it }
        }
        return view
    }

    /**
     * Schedule day-header tap: insert a new event starting on that header's
     * date. The data URI stays the standard events dir URI (with its type
     * set explicitly); dates are told apart by the intent identifier
     * ("insert-<date>"), which is part of PendingIntent identity
     * (filterEquals) unlike extras, so each date's tap is a different
     * PendingIntent even at the same request code.
     */
    fun addEventIntent(
        date: LocalDate,
        now: Instant = Instant.now(),
    ): Intent {
        val range = CalendarInsert.rangeFor(date, now)
        return Intent(Intent.ACTION_INSERT).apply {
            setDataAndType(CalendarContract.Events.CONTENT_URI, "vnd.android.cursor.dir/event")
            identifier = "insert-$date"
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, range.start.toEpochMilli())
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, range.end.toEpochMilli())
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** [addEventIntent] for [date], or null when no app handles inserting events. */
    fun addEventIntentOrNull(context: Context, date: LocalDate, now: Instant = Instant.now()): Intent? {
        val intent = addEventIntent(date, now)
        return intent.takeIf { context.packageManager.resolveActivity(it, 0) != null }
    }

    /**
     * Schedule-row tap: open the in-app detail sheet for this item. Extras
     * carry only the stable key (itinerary id, or device eventId + start);
     * the data URI differs per item so PendingIntents never overwrite each
     * other. No address or URL is placed in the intent.
     */
    fun eventDetailIntent(context: Context, item: UnifiedScheduleItem): Intent =
        Intent(context, EventDetailActivity::class.java).apply {
            data = Uri.Builder()
                .scheme("homewidget")
                .authority("event-detail")
                .appendPath(ScheduleLogic.stableKey(item))
                .build()
            putExtra(EventDetailActivity.EXTRA_MODE, EventDetailActivity.MODE_DETAIL)
            putExtra(EventDetailActivity.EXTRA_SOURCE, item.source.name)
            if (item.source == ScheduleSource.ITINERARY) {
                putExtra(EventDetailActivity.EXTRA_ITINERARY_ID, item.itineraryId.orEmpty())
            } else {
                putExtra(
                    EventDetailActivity.EXTRA_DEVICE_EVENT_ID,
                    item.deviceEventId ?: -1L,
                )
                putExtra(
                    EventDetailActivity.EXTRA_START_EPOCH_MILLI,
                    item.startInstant?.toEpochMilli() ?: -1L,
                )
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Overflow-line tap: the full schedule list (same activity, list mode). */
    fun scheduleListIntent(context: Context): Intent =
        Intent(context, EventDetailActivity::class.java).apply {
            data = Uri.Builder()
                .scheme("homewidget")
                .authority("schedule-list")
                .appendPath("all")
                .build()
            putExtra(EventDetailActivity.EXTRA_MODE, EventDetailActivity.MODE_LIST)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Device event row: open that event in the calendar app. */
    fun calendarEventIntent(context: Context, eventId: Long): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            data = DeviceCalendarReader.eventUri(eventId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Weather tap: Samsung Weather when installed, otherwise a real weather page. */
    fun weatherIntent(context: Context): Intent {
        for (pkg in listOf(
            "com.sec.android.daemonapp",
            "com.samsung.android.weather",
            "com.samsung.android.weatherapp",
        )) {
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { return it }
        }
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://weather.naver.com/")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Trip row: only https URLs on the configured host (enforced by the caller too). */
    fun serverUrlIntent(url: String): Intent? =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    /**
     * App-column template: one mutable PendingIntent for the whole column
     * ListView, aimed only at this app's own trampoline activity. The host
     * merges each item's fill-in intent into it on tap.
     */
    fun appColumnTemplatePending(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, AppShortcutLauncherActivity::class.java).apply {
            // Fixed action: a fill-in intent cannot replace it (fillIn only
            // supplies fields the template leaves unset), and the receiver
            // verifies it, so a merged intent cannot be retargeted.
            action = ACTION_LAUNCH_APP_SHORTCUT
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Per-item fill-in naming the tapped shortcut app. */
    fun appShortcutFillInIntent(component: ComponentName): Intent =
        Intent().apply {
            putExtra(AppShortcutLauncherActivity.EXTRA_COMPONENT, component.flattenToString())
        }

    /** Shortcut tap: launch this explicit app component in a new task. */
    fun appIntent(component: ComponentName): Intent =
        Intent(Intent.ACTION_MAIN).apply {
            this.component = component
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** "전체 앱" tap: the in-app all-apps screen. */
    fun allAppsIntent(context: Context): Intent =
        Intent(context, AllAppsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    /** Attribution link target (Open-Meteo licence: a link next to displayed data). */
    fun openMeteoIntent(): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun settingsIntent(context: Context): Intent =
        Intent(context, com.deletehorizon.homewidget.ui.SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun refreshIntent(context: Context, widgetId: Int): Intent =
        Intent(context, HomeWidgetProvider::class.java).apply {
            action = ACTION_REFRESH
            putExtra(HomeWidgetProvider.EXTRA_WIDGET_ID, widgetId)
        }

    fun alarmIntent(context: Context): Intent =
        Intent(context, HomeWidgetProvider::class.java).apply {
            action = ACTION_EVENT_ALARM
        }

    /** One-shot broadcast that re-renders the widget after the refresh marker expires. */
    fun refreshExpiryIntent(context: Context): Intent =
        Intent(context, HomeWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_EXPIRY
        }

    fun activityOrNull(context: Context, intent: Intent?, requestCode: Int): PendingIntent? =
        intent?.let { activityPending(context, it, requestCode) }
}
