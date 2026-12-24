package com.deletehorizon.homewidget.data

import android.content.Context
import android.content.SharedPreferences
import com.deletehorizon.homewidget.pure.AppVersion
import com.deletehorizon.homewidget.pure.ReleaseCandidate

/**
 * Persisted app-update state in its own preferences file, separate from the
 * widget settings: whether daily checks run, the last known newer release,
 * which version was already notified about, and the pending install session.
 */
class UpdateStateStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var autoCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK, value).apply()

    var availableVersion: String?
        get() = prefs.getString(KEY_AVAILABLE_VERSION, null)
        set(value) = prefs.edit().putString(KEY_AVAILABLE_VERSION, value).apply()

    var availableApkUrl: String?
        get() = prefs.getString(KEY_AVAILABLE_APK_URL, null)
        set(value) = prefs.edit().putString(KEY_AVAILABLE_APK_URL, value).apply()

    var availableChecksumUrl: String?
        get() = prefs.getString(KEY_AVAILABLE_CHECKSUM_URL, null)
        set(value) = prefs.edit().putString(KEY_AVAILABLE_CHECKSUM_URL, value).apply()

    var availableDigestHex: String?
        get() = prefs.getString(KEY_AVAILABLE_DIGEST, null)
        set(value) = prefs.edit().putString(KEY_AVAILABLE_DIGEST, value).apply()

    var notifiedVersion: String?
        get() = prefs.getString(KEY_NOTIFIED_VERSION, null)
        set(value) = prefs.edit().putString(KEY_NOTIFIED_VERSION, value).apply()

    var lastCheckedAtMillis: Long
        get() = prefs.getLong(KEY_LAST_CHECKED_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHECKED_AT, value).apply()

    /** Set only by a failed manual check; background failures never set this. */
    var lastManualCheckFailed: Boolean
        get() = prefs.getBoolean(KEY_MANUAL_CHECK_FAILED, false)
        set(value) = prefs.edit().putBoolean(KEY_MANUAL_CHECK_FAILED, value).apply()

    /**
     * True after a check completed successfully (up-to-date or update
     * available). Background failures only bump [lastCheckedAtMillis] and
     * must not make the UI claim the app is up to date.
     */
    var hasCheckedSuccessfully: Boolean
        get() = prefs.getBoolean(KEY_HAS_CHECKED_OK, false)
        set(value) = prefs.edit().putBoolean(KEY_HAS_CHECKED_OK, value).apply()

    /** PackageInstaller session awaiting the user's confirm action, or -1. */
    var pendingSessionId: Int
        get() = prefs.getInt(KEY_PENDING_SESSION_ID, -1)
        set(value) = prefs.edit().putInt(KEY_PENDING_SESSION_ID, value).apply()

    var pendingConfirmAvailable: Boolean
        get() = prefs.getBoolean(KEY_PENDING_CONFIRM, false)
        set(value) = prefs.edit().putBoolean(KEY_PENDING_CONFIRM, value).apply()

    /** Last short Korean install outcome, shown in the settings section. */
    var installMessage: String?
        get() = prefs.getString(KEY_INSTALL_MESSAGE, null)
        set(value) = prefs.edit().putString(KEY_INSTALL_MESSAGE, value).apply()

    fun saveAvailable(candidate: ReleaseCandidate, checkedAtMillis: Long) {
        prefs.edit()
            .putString(KEY_AVAILABLE_VERSION, candidate.version)
            .putString(KEY_AVAILABLE_APK_URL, candidate.apkAsset.browserDownloadUrl)
            .putString(KEY_AVAILABLE_CHECKSUM_URL, candidate.checksumAsset.browserDownloadUrl)
            .putString(KEY_AVAILABLE_DIGEST, candidate.apkAsset.digestHex)
            .putLong(KEY_LAST_CHECKED_AT, checkedAtMillis)
            .putBoolean(KEY_MANUAL_CHECK_FAILED, false)
            .putBoolean(KEY_HAS_CHECKED_OK, true)
            .apply()
    }

    /** Rebuilds a candidate from the persisted known release, when complete. */
    fun knownCandidate(): ReleaseCandidate? {
        val version = availableVersion ?: return null
        val apkUrl = availableApkUrl ?: return null
        val checksumUrl = availableChecksumUrl ?: return null
        return ReleaseCandidate(
            version = version,
            tagName = "v$version",
            apkAsset = com.deletehorizon.homewidget.pure.ReleaseAsset(
                name = com.deletehorizon.homewidget.pure.GithubUpdateConfig.apkAssetName(version),
                browserDownloadUrl = apkUrl,
                digestHex = availableDigestHex,
            ),
            checksumAsset = com.deletehorizon.homewidget.pure.ReleaseAsset(
                name = com.deletehorizon.homewidget.pure.GithubUpdateConfig.checksumAssetName(version),
                browserDownloadUrl = checksumUrl,
            ),
        )
    }

    fun clearAvailable() {
        prefs.edit()
            .remove(KEY_AVAILABLE_VERSION)
            .remove(KEY_AVAILABLE_APK_URL)
            .remove(KEY_AVAILABLE_CHECKSUM_URL)
            .remove(KEY_AVAILABLE_DIGEST)
            .apply()
    }

    fun markCheckedUpToDate(checkedAtMillis: Long) {
        prefs.edit()
            .remove(KEY_AVAILABLE_VERSION)
            .remove(KEY_AVAILABLE_APK_URL)
            .remove(KEY_AVAILABLE_CHECKSUM_URL)
            .remove(KEY_AVAILABLE_DIGEST)
            .putLong(KEY_LAST_CHECKED_AT, checkedAtMillis)
            .putBoolean(KEY_MANUAL_CHECK_FAILED, false)
            .putBoolean(KEY_HAS_CHECKED_OK, true)
            .apply()
    }

    fun markManualCheckFailed(checkedAtMillis: Long) {
        prefs.edit()
            .putLong(KEY_LAST_CHECKED_AT, checkedAtMillis)
            .putBoolean(KEY_MANUAL_CHECK_FAILED, true)
            .apply()
    }

    /**
     * Drops stale "update available" state once the installed version has
     * caught up with (or passed) the known release.
     */
    fun reconcileWithInstalled(installedVersionName: String?) {
        val known = availableVersion ?: return
        if (!AppVersion.isNewer(known, installedVersionName)) {
            clearAvailable()
        }
    }

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun clearPendingSession() {
        prefs.edit()
            .putInt(KEY_PENDING_SESSION_ID, -1)
            .putBoolean(KEY_PENDING_CONFIRM, false)
            .apply()
    }

    companion object {
        const val FILE = "app_update_state"
        private const val KEY_AUTO_CHECK = "auto_check_enabled"
        private const val KEY_AVAILABLE_VERSION = "available_version"
        private const val KEY_AVAILABLE_APK_URL = "available_apk_url"
        private const val KEY_AVAILABLE_CHECKSUM_URL = "available_checksum_url"
        private const val KEY_AVAILABLE_DIGEST = "available_digest_hex"
        private const val KEY_NOTIFIED_VERSION = "notified_version"
        private const val KEY_LAST_CHECKED_AT = "last_checked_at"
        private const val KEY_MANUAL_CHECK_FAILED = "last_manual_check_failed"
        private const val KEY_HAS_CHECKED_OK = "has_checked_successfully"
        private const val KEY_PENDING_SESSION_ID = "pending_session_id"
        private const val KEY_PENDING_CONFIRM = "pending_confirm_available"
        private const val KEY_INSTALL_MESSAGE = "install_message"
    }
}
