package com.deletehorizon.homewidget.widget

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.pure.WidgetRequestCodes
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
        // One widget's failure must not block the others or the alarm.
        runWidgetUpdates(ids) { id ->
            applyUpdate(context, id, manager) {
                WidgetRenderer.responsiveRemoteViews(context, model, id)
            }
        }
        scheduleNextAlarm(context, model)
    }

    /** Runs [block] per widget id, isolating per-widget failures. */
    internal fun runWidgetUpdates(ids: IntArray, block: (Int) -> Unit) {
        for (id in ids) {
            try {
                block(id)
            } catch (_: Exception) {
                // Skip this widget; the rest and the alarm still proceed.
            }
        }
    }

    fun updateWidget(context: Context, widgetId: Int, now: Instant = Instant.now()) {
        val model = WidgetRenderer.buildModel(context, now)
        val manager = AppWidgetManager.getInstance(context)
        applyUpdate(context, widgetId, manager) {
            WidgetRenderer.responsiveRemoteViews(context, model, widgetId)
        }
        scheduleNextAlarm(context, model)
    }

    /**
     * Builds and applies one widget update. The column scroll signatures
     * are persisted only after updateAppWidget succeeds; a failed update
     * leaves the stored signatures untouched so the next successful draw
     * still resets the scroll position.
     */
    internal fun applyUpdate(
        context: Context,
        widgetId: Int,
        manager: AppWidgetManager,
        build: () -> RemoteViews,
    ) {
        val views = build()
        applyBuiltUpdate(context, widgetId, views) { manager.updateAppWidget(widgetId, it) }
    }

    /** Applies already-built views; commits signatures only after [update] succeeds. */
    internal fun applyBuiltUpdate(
        context: Context,
        widgetId: Int,
        views: RemoteViews,
        update: (RemoteViews) -> Unit,
    ) {
        update(views)
        WidgetRenderer.commitColumnSignatures(context, widgetId)
    }

    /**
     * One inexact alarm (no exact-alarm permission, no foreground service) at the
     * next event start / ongoing end. It only re-renders from cache.
     */
    fun scheduleNextAlarm(context: Context, model: RenderModel) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = WidgetIntents.broadcastPending(
            context, WidgetIntents.alarmIntent(context), WidgetRequestCodes.EVENT_ALARM,
        )
        val annotated = WidgetRenderer.mergedAnnotated(model)
        val boundary = ScheduleLogic.nextBoundaryInstant(
            annotated.map { it.item },
            model.now,
        )
        if (boundary == null) {
            alarmManager.cancel(pending)
            return
        }
        // RTC (not RTC_WAKEUP): a plain re-render does not need to wake the CPU.
        alarmManager.set(AlarmManager.RTC, boundary.toEpochMilli(), pending)
    }

    /**
     * One inexact alarm about 30s after a manual refresh starts, so the
     * widget re-renders (and drops the progress indicator) even when the
     * refresh worker died before finishing. Separate PendingIntent from
     * the event-boundary alarm above; no exact-alarm permission needed.
     */
    fun scheduleRefreshExpiry(context: Context, triggerAt: Instant) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = WidgetIntents.broadcastPending(
            context, WidgetIntents.refreshExpiryIntent(context), WidgetRequestCodes.REFRESH_EXPIRY,
        )
        alarmManager.set(AlarmManager.RTC, triggerAt.toEpochMilli(), pending)
    }

    fun cancelRefreshExpiry(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = WidgetIntents.broadcastPending(
            context, WidgetIntents.refreshExpiryIntent(context), WidgetRequestCodes.REFRESH_EXPIRY,
        )
        alarmManager.cancel(pending)
    }

    fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = WidgetIntents.broadcastPending(
            context, WidgetIntents.alarmIntent(context), WidgetRequestCodes.EVENT_ALARM,
        )
        alarmManager.cancel(pending)
        cancelRefreshExpiry(context)
    }
}
