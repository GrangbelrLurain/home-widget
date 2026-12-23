package com.deletehorizon.homewidget.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import com.deletehorizon.homewidget.pure.ScheduleLogic
import java.time.Instant

object WidgetUpdater {

    fun widgetIds(context: Context): IntArray {
        val manager = AppWidgetManager.getInstance(context)
        val component = ComponentName(context, HomeWidgetProvider::class.java)
        return manager.getAppWidgetIds(component)
    }

    fun updateAll(context: Context, now: Instant = Instant.now()) {
        val ids = widgetIds(context)
        if (ids.isEmpty()) return
        val model = WidgetRenderer.buildModel(context, now)
        val manager = AppWidgetManager.getInstance(context)
        for (id in ids) {
            manager.updateAppWidget(id, WidgetRenderer.responsiveRemoteViews(context, model, id))
        }
        scheduleNextAlarm(context, model)
    }

    fun updateWidget(context: Context, widgetId: Int, now: Instant = Instant.now()) {
        val model = WidgetRenderer.buildModel(context, now)
        AppWidgetManager.getInstance(context)
            .updateAppWidget(widgetId, WidgetRenderer.responsiveRemoteViews(context, model, widgetId))
        scheduleNextAlarm(context, model)
    }

    /**
     * One inexact alarm (no exact-alarm permission, no foreground service) at the
     * next event start / ongoing end. It only re-renders from cache.
     */
    fun scheduleNextAlarm(context: Context, model: RenderModel) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = WidgetIntents.broadcastPending(context, WidgetIntents.alarmIntent(context), 20_000)
        val annotated = WidgetRenderer.mergedAnnotated(model)
        val boundary = ScheduleLogic.nextBoundaryInstant(
            annotated.map { it.item },
            model.now,
            agentsReportedAt = model.dashboard?.agents?.reportedAt,
        )
        if (boundary == null) {
            alarmManager.cancel(pending)
            return
        }
        // RTC (not RTC_WAKEUP): a plain re-render does not need to wake the CPU.
        alarmManager.set(AlarmManager.RTC, boundary.toEpochMilli(), pending)
    }

    fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = WidgetIntents.broadcastPending(context, WidgetIntents.alarmIntent(context), 20_000)
        alarmManager.cancel(pending)
    }
}
