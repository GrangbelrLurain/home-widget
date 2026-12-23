package com.deletehorizon.homewidget.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.pure.AgentTapType
import com.deletehorizon.homewidget.pure.UrlPolicy
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.ui.AgentDetailActivity
import java.time.Instant

object WidgetIntents {

    const val ACTION_REFRESH = "com.deletehorizon.homewidget.ACTION_REFRESH_WIDGET"
    const val ACTION_EVENT_ALARM = "com.deletehorizon.homewidget.ACTION_EVENT_ALARM"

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

    /** Date tap: open the calendar app at today. */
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

    fun agentsIntent(context: Context, prefs: WidgetPrefs): Intent {
        val internal = Intent(context, AgentDetailActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return when (prefs.agentTapType) {
            AgentTapType.INTERNAL -> internal
            AgentTapType.APP -> {
                val pkg = prefs.agentTapValue.trim()
                if (pkg.isEmpty()) internal
                else context.packageManager.getLaunchIntentForPackage(pkg) ?: internal
            }
            AgentTapType.URL -> {
                if (UrlPolicy.isHttpsUrl(prefs.agentTapValue)) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(prefs.agentTapValue.trim())).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                } else internal
            }
        }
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

    fun activityOrNull(context: Context, intent: Intent?, requestCode: Int): PendingIntent? =
        intent?.let { activityPending(context, it, requestCode) }
}
