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
import com.deletehorizon.homewidget.data.TokenLoadResult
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
        val retryForToken = runRefresh(
            context = applicationContext,
            mode = inputData.getString(WorkScheduler.INPUT_MODE) ?: WorkScheduler.MODE_FULL,
            runAttemptCount = runAttemptCount,
            runId = inputData.getString(WorkScheduler.INPUT_RUN_ID),
        )
        return if (retryForToken) Result.retry() else Result.success()
    }
}

/** Max WorkManager retries for a stored-but-unreadable token before giving up this run. */
const val MAX_TOKEN_UNREADABLE_RETRIES = 5

/**
 * One refresh pass. Returns true when the caller should ask WorkManager to
 * retry (a token is stored but unreadable right now): the cached dashboard
 * and the previous fetch status are then left untouched, and after
 * [MAX_TOKEN_UNREADABLE_RETRIES] retries this run finishes normally so the
 * regular periodic refresh keeps trying on its own schedule.
 */
internal suspend fun runRefresh(
    context: Context,
    mode: String,
    runAttemptCount: Int,
    loadToken: () -> TokenLoadResult = { TokenStore(context).load() },
    runId: String? = null,
): Boolean {
    val cache = CacheStore(context)
    var retryForUnreadableToken = false
    try {
    val settings = SettingsStore(context)
    val prefs = settings.load()

    if (mode == WorkScheduler.MODE_FULL) {
        when (val tokenResult = loadToken()) {
            is TokenLoadResult.Loaded -> {
                val result = withContext(Dispatchers.IO) {
                    DashboardClient.fetch(prefs.baseUrl, tokenResult.token, prefs.latitude, prefs.longitude)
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
            TokenLoadResult.NoToken -> {
                cache.fetchStatus = FetchStatus.NOT_CONFIGURED
            }
            TokenLoadResult.Unreadable -> {
                // Stored but unreadable now (e.g. a transient Keystore error
                // right after an update/boot): keep the cached dashboard and
                // the last status, and let WorkManager retry with backoff.
                retryForUnreadableToken = runAttemptCount < MAX_TOKEN_UNREADABLE_RETRIES
            }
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

    } finally {
        // Success, failure, offline and cancellation all land here. Only
        // the manual run that owns the progress marker clears it (and only
        // when it is not about to be retried), so other passes finishing
        // in between never hide a manual refresh still running. A run
        // cancelled by REPLACE still passes through here and clears its
        // own marker. (If the process dies instead, the expiry alarm and
        // the 30s render expiry hide the indicator.)
        if (!retryForUnreadableToken && cache.clearRefreshMarkerIfOwner(runId)) {
            WidgetUpdater.cancelRefreshExpiry(context)
        }
        WidgetUpdater.updateAll(context)
    }
    return retryForUnreadableToken
}
