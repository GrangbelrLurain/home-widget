package com.deletehorizon.homewidget.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.ui.SettingsActivity

/**
 * Posts the once-per-version "new version available" notification. Without
 * the POST_NOTIFICATIONS permission (Android 13+) nothing is posted and the
 * version is not marked notified; everything else still works.
 */
object UpdateNotifier {

    const val EXTRA_OPEN_UPDATE_SECTION = "open_update_section"
    const val NOTIFICATION_ID = 7001
    private const val CHANNEL_ID = "app_update"

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /** Returns true when a notification was posted for [version]. */
    fun notifyIfNewVersion(context: Context, version: String): Boolean {
        val store = UpdateStateStore(context)
        if (store.notifiedVersion == version) return false
        if (!hasNotificationPermission(context)) return false

        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false
        val channel = NotificationChannel(
            CHANNEL_ID,
            "앱 업데이트",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(channel)

        val openIntent = Intent(context, SettingsActivity::class.java).apply {
            putExtra(EXTRA_OPEN_UPDATE_SECTION, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_update_notification)
            .setContentTitle("새 버전 사용 가능")
            .setContentText("홈 대시보드 v$version 업데이트가 있습니다.")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
        store.notifiedVersion = version
        return true
    }
}
