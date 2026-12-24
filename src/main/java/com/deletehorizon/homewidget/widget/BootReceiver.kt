package com.deletehorizon.homewidget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.app.NotificationManager
import com.deletehorizon.homewidget.data.AppVersionInfo
import com.deletehorizon.homewidget.data.UpdateDownloader
import com.deletehorizon.homewidget.data.UpdateNotifier
import com.deletehorizon.homewidget.data.UpdateStateStore
import com.deletehorizon.homewidget.work.WorkScheduler

/**
 * Restores the inexact re-render alarm (and WorkManager jobs) after a reboot
 * or app update, when all previously scheduled alarms are dropped.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    // The process was replaced by the update, so callbacks
                    // (STATUS_SUCCESS) may never arrive: drop every trace of
                    // the install that brought us here. scheduleAll below
                    // re-schedules the daily update check.
                    val store = UpdateStateStore(context)
                    store.reconcileWithInstalled(
                        AppVersionInfo.installedVersionName(context),
                    )
                    store.installMessage = null
                    store.clearPendingSession()
                    InstallStatusReceiver.clearPendingConfirm()
                    UpdateDownloader.cleanLeftovers(context.cacheDir)
                    val notifications = context.getSystemService(
                        Context.NOTIFICATION_SERVICE,
                    ) as? NotificationManager
                    notifications?.cancel(UpdateNotifier.NOTIFICATION_ID)
                }
                WorkScheduler.scheduleAll(context)
                WidgetUpdater.updateAll(context)
            }
        }
    }
}
