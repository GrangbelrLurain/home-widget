package com.deletehorizon.homewidget.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.data.CalendarReadResult
import com.deletehorizon.homewidget.data.DashboardClient
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.data.FetchResult
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.data.TokenStore
import com.deletehorizon.homewidget.pure.CalendarLoadStatus
import com.deletehorizon.homewidget.pure.DashboardParser
import com.deletehorizon.homewidget.pure.DeviceEventCodec
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

class RefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val mode = inputData.getString(WorkScheduler.INPUT_MODE) ?: WorkScheduler.MODE_FULL
        val settings = SettingsStore(context)
        val prefs = settings.load()
        val cache = CacheStore(context)

        if (mode == WorkScheduler.MODE_FULL) {
            val token = TokenStore(context).load()
            val result = withContext(Dispatchers.IO) {
                DashboardClient.fetch(prefs.baseUrl, token, prefs.latitude, prefs.longitude)
            }
            when (result) {
                is FetchResult.Success -> {
                    if (DashboardParser.parse(result.json) != null) {
                        cache.saveGoodDashboard(result.json, Instant.now())
                    } else {
                        cache.fetchStatus = FetchStatus.OFFLINE
                    }
                }
                FetchResult.Unauthorized -> cache.fetchStatus = FetchStatus.UNAUTHORIZED
                FetchResult.NotConfigured -> cache.fetchStatus = FetchStatus.NOT_CONFIGURED
                is FetchResult.HttpError, is FetchResult.NetworkError ->
                    cache.fetchStatus = FetchStatus.OFFLINE
            }
        }

        // Refresh the device-calendar snapshot (both modes, permission permitting).
        // A failed read keeps the last good snapshot; only a successful or
        // permission-less result replaces it (permission gone means the source
        // is intentionally unavailable, so stale events must disappear).
        val readResult = withContext(Dispatchers.IO) {
            DeviceCalendarReader.readEvents(context, prefs)
        }
        when (readResult) {
            is CalendarReadResult.Success -> {
                cache.deviceEventsJson = DeviceEventCodec.encode(readResult.events)
                cache.deviceEventsReadAt = Instant.now()
                cache.calendarLoadStatus = CalendarLoadStatus.SUCCESS
            }
            CalendarReadResult.Failure -> {
                cache.calendarLoadStatus = CalendarLoadStatus.FAILURE
            }
            CalendarReadResult.NoPermission -> {
                cache.deviceEventsJson = DeviceEventCodec.encode(emptyList())
                cache.deviceEventsReadAt = Instant.now()
                cache.calendarLoadStatus = CalendarLoadStatus.NO_PERMISSION
            }
        }

        WidgetUpdater.updateAll(context)
        return Result.success()
    }
}
