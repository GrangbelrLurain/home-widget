package com.deletehorizon.homewidget.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.deletehorizon.homewidget.data.AppVersionInfo
import com.deletehorizon.homewidget.data.GithubUpdateClient
import com.deletehorizon.homewidget.data.UpdateCheckResult
import com.deletehorizon.homewidget.data.UpdateDownloader
import com.deletehorizon.homewidget.data.UpdateNotifier
import com.deletehorizon.homewidget.data.UpdateStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Daily background release check. It only looks up the newest GitHub
 * release (never downloads an APK) and, when a newer version exists,
 * records it and posts at most one notification per version. Rate limits
 * and offline failures keep the last known result silently.
 */
class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val store = UpdateStateStore(context)
        val installed = AppVersionInfo.installedVersionName(context)
        store.reconcileWithInstalled(installed)

        // Clean leftovers from an interrupted or cancelled download, but only
        // stale ones: a download may be running in the settings screen.
        withContext(Dispatchers.IO) {
            UpdateDownloader.cleanLeftovers(
                context.cacheDir,
                maxAgeMillis = java.util.concurrent.TimeUnit.HOURS.toMillis(1),
            )
        }

        if (!store.autoCheckEnabled) return Result.success()

        val client = GithubUpdateClient(userAgent = GithubUpdateClient.userAgentFor(installed))
        val result = withContext(Dispatchers.IO) {
            client.fetchLatestRelease(installed)
        }
        val now = System.currentTimeMillis()
        when (result) {
            is UpdateCheckResult.Available -> {
                store.saveAvailable(result.release, now)
                UpdateNotifier.notifyIfNewVersion(context, result.release.version)
            }
            UpdateCheckResult.UpToDate, UpdateCheckResult.NoRelease -> {
                store.markCheckedUpToDate(now)
            }
            is UpdateCheckResult.Failed -> {
                // Keep the last known result; never shout about this.
                store.lastCheckedAtMillis = now
            }
        }
        return Result.success()
    }
}
