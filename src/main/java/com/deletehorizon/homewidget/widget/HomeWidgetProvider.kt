package com.deletehorizon.homewidget.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.deletehorizon.homewidget.data.AppColumnStateStore
import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.pure.RefreshProgress
import com.deletehorizon.homewidget.work.WorkScheduler
import java.time.Instant
import java.util.UUID

class HomeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) WidgetUpdater.updateWidget(context, id)
        WorkScheduler.scheduleAll(context)
        WorkScheduler.enqueueImmediate(context)
    }

    override fun onEnabled(context: Context) {
        WorkScheduler.scheduleAll(context)
        WorkScheduler.enqueueImmediate(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val store = AppColumnStateStore(context)
        for (id in appWidgetIds) store.clearWidget(id)
    }

    override fun onDisabled(context: Context) {
        WorkScheduler.cancelAll(context)
        WidgetUpdater.cancelAlarm(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        newOptions: Bundle,
    ) {
        WidgetUpdater.updateWidget(context, id)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            WidgetIntents.ACTION_REFRESH -> {
                // One manual refresh at a time: while the progress marker
                // is fresh, extra taps neither restart nor duplicate it.
                // The worker clears the marker when done; if it dies, the
                // 30s expiry in RefreshProgress frees the next tap.
                val cache = CacheStore(context)
                val now = Instant.now()
                if (!RefreshProgress.isActive(cache.refreshStartedAt, now)) {
                    val runId = UUID.randomUUID().toString()
                    cache.saveRefreshMarker(now, runId)
                    WidgetUpdater.updateAll(context, now)
                    // Re-render once the marker expires even if the worker dies.
                    WidgetUpdater.scheduleRefreshExpiry(
                        context, now.plusSeconds(RefreshProgress.TIMEOUT_SECONDS),
                    )
                    WorkScheduler.scheduleAll(context)
                    WorkScheduler.enqueueImmediate(context, runId)
                }
            }
            WidgetIntents.ACTION_REFRESH_EXPIRY -> {
                // The 30s marker has expired; render from cache so the
                // progress indicator is replaced by the refresh icon. The
                // worker (if still running) clears the marker at the end
                // and re-renders again.
                WidgetUpdater.updateAll(context)
            }
            WidgetIntents.ACTION_EVENT_ALARM -> {
                // Re-render from cache only; the next refresh stays on WorkManager.
                WidgetUpdater.updateAll(context)
            }
        }
    }

    companion object {
        const val EXTRA_WIDGET_ID = "widget_id"
    }
}
