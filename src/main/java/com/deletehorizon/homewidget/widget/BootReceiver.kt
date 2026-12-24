package com.deletehorizon.homewidget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.deletehorizon.homewidget.data.AppVersionInfo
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
                    // After an update the known release is no longer "new";
                    // drop stale update-available state. scheduleAll below
                    // re-schedules the daily update check.
                    UpdateStateStore(context).reconcileWithInstalled(
                        AppVersionInfo.installedVersionName(context),
                    )
                }
                WorkScheduler.scheduleAll(context)
                WidgetUpdater.updateAll(context)
            }
        }
    }
}
