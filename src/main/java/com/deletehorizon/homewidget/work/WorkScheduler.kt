package com.deletehorizon.homewidget.work

import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.data.UpdateStateStore
import com.deletehorizon.homewidget.pure.RefreshProgress
import java.time.Instant
import java.util.concurrent.TimeUnit

object WorkScheduler {

    const val UNIQUE_PERIODIC = "widget-refresh-periodic"
    const val UNIQUE_IMMEDIATE = "widget-refresh-immediate"
    const val UNIQUE_CALENDAR = "widget-calendar-trigger"
    const val UNIQUE_UPDATE_CHECK = "app-update-check"

    /** Observe the whole calendar provider (with descendants), not just Instances. */
    val CALENDAR_TRIGGER_URI: Uri = CalendarContract.CONTENT_URI

    const val INPUT_MODE = "mode"
    const val MODE_FULL = "full"
    const val MODE_CALENDAR = "calendar"

    /** Owner token of a manual (widget-tap) refresh run; absent for other passes. */
    const val INPUT_RUN_ID = "refresh_run_id"

    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(Data.Builder().putString(INPUT_MODE, MODE_FULL).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun scheduleCalendarTrigger(context: Context) {
        if (!DeviceCalendarReader.hasPermission(context)) {
            // No observer can be registered without READ_CALENDAR; clean up any stale job.
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_CALENDAR)
            return
        }
        val constraints = Constraints.Builder()
            .addContentUriTrigger(CALENDAR_TRIGGER_URI, true)
            .build()
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setInputData(Data.Builder().putString(INPUT_MODE, MODE_CALENDAR).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(UNIQUE_CALENDAR, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Once-a-day GitHub release check; network required, kept unique. */
    fun scheduleUpdateCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(UNIQUE_UPDATE_CHECK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancelUpdateCheck(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_UPDATE_CHECK)
    }

    fun scheduleAll(context: Context) {
        schedulePeriodic(context)
        scheduleCalendarTrigger(context)
        if (UpdateStateStore(context).autoCheckEnabled) {
            scheduleUpdateCheck(context)
        } else {
            cancelUpdateCheck(context)
        }
    }

    /**
     * The run id a new immediate run should carry: the supplied one if
     * any, otherwise the still-active manual marker's owner. REPLACE must
     * not orphan a manual refresh that is still pending, so callers that
     * supply no run id (onUpdate/onEnabled/settings/boot) inherit the
     * active manual run instead of replacing it with an ownerless run
     * (which left the marker until the 30s expiry render).
     */
    internal fun effectiveRunId(
        context: Context,
        suppliedRunId: String?,
        now: Instant = Instant.now(),
    ): String? {
        if (suppliedRunId != null) return suppliedRunId
        val cache = CacheStore(context)
        return if (RefreshProgress.isActive(cache.refreshStartedAt, now)) {
            cache.refreshRunId
        } else {
            null
        }
    }

    fun enqueueImmediate(context: Context, runId: String? = null) {
        val effectiveRunId = effectiveRunId(context, runId)
        val data = Data.Builder().putString(INPUT_MODE, MODE_FULL)
        if (effectiveRunId != null) data.putString(INPUT_RUN_ID, effectiveRunId)
        val request = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(data.build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork(UNIQUE_IMMEDIATE, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.cancelUniqueWork(UNIQUE_PERIODIC)
        wm.cancelUniqueWork(UNIQUE_IMMEDIATE)
        wm.cancelUniqueWork(UNIQUE_CALENDAR)
        wm.cancelUniqueWork(UNIQUE_UPDATE_CHECK)
    }
}
