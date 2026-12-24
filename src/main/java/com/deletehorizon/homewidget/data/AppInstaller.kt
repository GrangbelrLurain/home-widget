package com.deletehorizon.homewidget.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import com.deletehorizon.homewidget.widget.InstallStatusReceiver
import java.io.File

/** Tracks whether the settings activity is in front, for install confirm handling. */
object InstallForegroundTracker {
    @Volatile
    var isInForeground: Boolean = false
}

sealed class InstallStartResult {
    data class Started(val sessionId: Int) : InstallStartResult()
    data class Failed(val message: String) : InstallStartResult()
}

/**
 * Installs a verified APK through a [PackageInstaller] session written from
 * the downloaded file, so no FileProvider and no URI grant is needed. The
 * session is committed with a broadcast PendingIntent to our own
 * (non-exported) status receiver. The app never installs silently: the
 * system confirm dialog still decides.
 */
object AppInstaller {

    fun install(context: Context, file: File): InstallStartResult {
        val installer = context.packageManager.packageInstaller
        val store = UpdateStateStore(context)
        var sessionId = -1
        return try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(file.length())
            }
            sessionId = installer.createSession(params)
            store.pendingSessionId = sessionId
            installer.openSession(sessionId).use { session ->
                session.openWrite("update.apk", 0, file.length()).use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                    session.fsync(output)
                }
                val intent = Intent(context, InstallStatusReceiver::class.java).apply {
                    action = InstallStatusReceiver.ACTION_INSTALL_STATUS
                }
                // FLAG_MUTABLE is required by PackageInstaller for the status
                // callback; this is the only mutable PendingIntent in the app.
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    intent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(pending.intentSender)
            }
            InstallStartResult.Started(sessionId)
        } catch (_: Exception) {
            if (sessionId >= 0) {
                runCatching { installer.abandonSession(sessionId) }
            }
            store.clearPendingSession()
            InstallStartResult.Failed("설치를 시작하지 못했습니다.")
        }
    }
}
