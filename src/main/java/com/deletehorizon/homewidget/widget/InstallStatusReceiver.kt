package com.deletehorizon.homewidget.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.deletehorizon.homewidget.data.InstallForegroundTracker
import com.deletehorizon.homewidget.data.UpdateStateStore
import com.deletehorizon.homewidget.pure.InstallStatusMessages

/**
 * Receives PackageInstaller session callbacks for our own install sessions
 * (declared non-exported, addressed by an explicit intent, and committed
 * with a mutable PendingIntent only because PackageInstaller requires it).
 *
 * A `STATUS_PENDING_USER_ACTION` confirm intent is launched only for our
 * own session id and only while the settings activity is in front;
 * otherwise it is kept here and the user continues with a tap in settings.
 */
class InstallStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val store = UpdateStateStore(context)
        if (sessionId < 0 || sessionId != store.pendingSessionId) return

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = extractConfirmIntent(intent) ?: return
                pendingConfirmIntent = confirm
                pendingSessionId = sessionId
                store.pendingConfirmAvailable = true
                if (InstallForegroundTracker.isInForeground) {
                    launchConfirm(context, confirm)
                }
                // Otherwise: leave the user a tap in the settings section.
            }
            PackageInstaller.STATUS_SUCCESS -> {
                pendingConfirmIntent = null
                pendingSessionId = -1
                store.clearPendingSession()
                store.clearAvailable()
                store.installMessage = null
            }
            else -> {
                pendingConfirmIntent = null
                pendingSessionId = -1
                store.installMessage = InstallStatusMessages.messageFor(status)
                store.clearPendingSession()
                runCatching {
                    context.packageManager.packageInstaller.abandonSession(sessionId)
                }
            }
        }
    }

    private fun extractConfirmIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent
        }
    }

    companion object {
        const val ACTION_INSTALL_STATUS = "com.deletehorizon.homewidget.ACTION_INSTALL_STATUS"

        @Volatile
        var pendingConfirmIntent: Intent? = null
            private set

        @Volatile
        var pendingSessionId: Int = -1
            private set

        /** Launches the held confirm intent, but only for our own session. */
        fun launchPendingConfirm(context: Context): Boolean {
            val confirm = pendingConfirmIntent ?: return false
            val store = UpdateStateStore(context)
            if (pendingSessionId < 0 || pendingSessionId != store.pendingSessionId) {
                return false
            }
            return launchConfirm(context, confirm)
        }

        private fun launchConfirm(context: Context, confirm: Intent): Boolean {
            return try {
                val launch = Intent(confirm).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(launch)
                true
            } catch (_: Exception) {
                false
            }
        }

        fun clearPendingConfirm() {
            pendingConfirmIntent = null
            pendingSessionId = -1
        }
    }
}
