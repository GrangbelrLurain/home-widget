package com.deletehorizon.homewidget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.deletehorizon.homewidget.work.WorkScheduler

/**
 * Restores the inexact re-render alarm (and WorkManager jobs) after a reboot
 * or app update, when all previously scheduled alarms are dropped.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                WorkScheduler.scheduleAll(context)
                WidgetUpdater.updateAll(context)
            }
        }
    }
}
