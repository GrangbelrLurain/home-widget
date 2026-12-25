package com.deletehorizon.homewidget.robolectric

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.res.Configuration as AndroidConfiguration
import android.os.Looper
import android.view.View
import android.widget.ScrollView
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.InstallForegroundTracker
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.data.TokenStore
import com.deletehorizon.homewidget.data.UpdateNotifier
import com.deletehorizon.homewidget.data.UpdateStateStore
import com.deletehorizon.homewidget.pure.GithubUpdateConfig
import com.deletehorizon.homewidget.pure.ReleaseAsset
import com.deletehorizon.homewidget.pure.ReleaseCandidate
import com.deletehorizon.homewidget.ui.SettingsActivity
import com.deletehorizon.homewidget.widget.BootReceiver
import com.deletehorizon.homewidget.widget.InstallStatusReceiver
import com.deletehorizon.homewidget.work.WorkScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class AppUpdateTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val application: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("secure_token", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(UpdateStateStore.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        InstallStatusReceiver.clearPendingConfirm()
        InstallForegroundTracker.isInForeground = false
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    private fun launch(): SettingsActivity =
        Robolectric.buildActivity(SettingsActivity::class.java).create().start().resume().get()

    private fun candidate(version: String = "9.9.9") = ReleaseCandidate(
        version = version,
        tagName = "v$version",
        apkAsset = ReleaseAsset(
            name = GithubUpdateConfig.apkAssetName(version),
            browserDownloadUrl = GithubUpdateConfig.apkDownloadUrl(version),
            digestHex = "a".repeat(64),
        ),
        checksumAsset = ReleaseAsset(
            name = GithubUpdateConfig.checksumAssetName(version),
            browserDownloadUrl = GithubUpdateConfig.checksumDownloadUrl(version),
        ),
    )

    private fun workInfos(): List<WorkInfo> =
        WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(WorkScheduler.UNIQUE_UPDATE_CHECK)
            .get(10, TimeUnit.SECONDS)

    // ---- Legacy (1.0.x) preferences load unchanged -------------------------

    @Test
    fun legacyPreferencesFileLoadsUnchangedWithTokenPresent() {
        // Simulate a file saved by 1.0.2/1.0.3: base_url written in the same
        // save as the token, plus every existing key.
        TokenStore(context) { testKey }.save("hwr_legacy_token")
        val prefs = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("base_url", "https://example.com")
            .putBoolean("show_date_weather", false)
            .putBoolean("show_schedule", true)
            .putBoolean("show_agents", false)
            .putString("placement", "TOP")
            .putString("alignment", "RIGHT")
            .putString("text_size", "LARGE")
            .putInt("margin_dp", 24)
            .putFloat("lat", 35.1796f)
            .putFloat("lon", 129.0756f)
            .putString("location_label", "부산")
            .putStringSet("calendar_ids", setOf("7", "9"))
            .putBoolean("calendars_configured", true)
            .putString("agent_tap_type", "URL")
            .putString("agent_tap_value", "https://example.com/agents")
            .commit()

        val loaded = SettingsStore(context).load()
        assertEquals("https://example.com", loaded.baseUrl)
        assertFalse(loaded.showDateWeather)
        assertTrue(loaded.showSchedule)
        assertFalse(loaded.showAgents)
        assertEquals(
            com.deletehorizon.homewidget.pure.Placement.TOP,
            loaded.placement,
        )
        assertEquals(
            com.deletehorizon.homewidget.pure.TextAlignmentSetting.RIGHT,
            loaded.alignment,
        )
        assertEquals(
            com.deletehorizon.homewidget.pure.TextSizeSetting.LARGE,
            loaded.textSize,
        )
        assertEquals(24, loaded.marginDp)
        assertEquals(35.1796, loaded.latitude, 0.001)
        assertEquals(129.0756, loaded.longitude, 0.001)
        assertEquals("부산", loaded.locationLabel)
        assertEquals(setOf(7L, 9L), loaded.selectedCalendarIds)
        assertTrue(loaded.calendarsConfigured)
        assertEquals(
            com.deletehorizon.homewidget.pure.AgentTapType.URL,
            loaded.agentTapType,
        )
        assertEquals("https://example.com/agents", loaded.agentTapValue)
        // The token lives in its own encrypted store and is untouched.
        assertEquals(
            com.deletehorizon.homewidget.data.TokenLoadResult.Loaded("hwr_legacy_token"),
            TokenStore(context) { testKey }.load(),
        )
    }

    @Test
    fun myPackageReplacedAfterLegacyUpgradeKeepsAllSettingsAndCiphertextIdentical() {
        // Prefs written exactly as 1.0.2/1.0.3 wrote them, token included.
        TokenStore(context) { testKey }.save("hwr_legacy_token")
        val tokenPrefs = context.getSharedPreferences("secure_token", Context.MODE_PRIVATE)
        val ciphertextBefore = tokenPrefs.getString("token_ciphertext", null)
        val prefs = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("base_url", "https://example.com")
            .putBoolean("show_date_weather", false)
            .putBoolean("show_schedule", true)
            .putBoolean("show_agents", false)
            .putString("placement", "TOP")
            .putString("alignment", "RIGHT")
            .putString("text_size", "LARGE")
            .putInt("margin_dp", 24)
            .putFloat("lat", 35.1796f)
            .putFloat("lon", 129.0756f)
            .putString("location_label", "부산")
            .putStringSet("calendar_ids", setOf("7", "9"))
            .putBoolean("calendars_configured", true)
            .putString("agent_tap_type", "URL")
            .putString("agent_tap_value", "https://example.com/agents")
            .commit()

        val settingsBefore = SettingsStore(context).load()

        BootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertEquals(settingsBefore, SettingsStore(context).load())
        assertEquals(ciphertextBefore, tokenPrefs.getString("token_ciphertext", null))
        assertEquals(
            com.deletehorizon.homewidget.data.TokenLoadResult.Loaded("hwr_legacy_token"),
            TokenStore(context) { testKey }.load(),
        )
    }

    // ---- MY_PACKAGE_REPLACED -----------------------------------------------

    @Test
    fun myPackageReplacedSchedulesDailyCheckAndClearsStaleState() {
        val store = UpdateStateStore(context)
        // Known release equals the installed version (1.3.0): stale.
        store.saveAvailable(candidate("1.3.0"), 123L)
        assertEquals("1.3.0", store.availableVersion)

        BootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertNull(store.availableVersion)
        val infos = workInfos()
        assertTrue("expected scheduled daily check, got $infos", infos.isNotEmpty())
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
    }

    @Test
    fun myPackageReplacedClearsInstallTracesLeftoverAndNotification() {
        val store = UpdateStateStore(context)
        store.saveAvailable(candidate("1.3.0"), 123L)
        store.installMessage = "설치 확인을 기다리는 중입니다."
        store.pendingSessionId = 77
        store.pendingConfirmAvailable = true
        val leftover = java.io.File(context.cacheDir, "app-update-download.tmp")
        leftover.writeText("partial")
        val keep = java.io.File(context.cacheDir, "keep.txt")
        keep.writeText("keep")

        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateNotifier.notifyIfNewVersion(context, "1.1.0"))
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as android.app.NotificationManager
        assertEquals(
            UpdateNotifier.NOTIFICATION_ID,
            shadowOf(manager).getNotification(UpdateNotifier.NOTIFICATION_ID)?.let { UpdateNotifier.NOTIFICATION_ID },
        )

        BootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertNull(store.availableVersion)
        assertNull(store.installMessage)
        assertEquals(-1, store.pendingSessionId)
        assertFalse(store.pendingConfirmAvailable)
        assertNull(InstallStatusReceiver.pendingConfirmIntent)
        assertFalse("leftover gone", leftover.exists())
        assertTrue("unrelated file kept", keep.exists())
        assertNull(shadowOf(manager).getNotification(UpdateNotifier.NOTIFICATION_ID))
    }

    // ---- Update state store -------------------------------------------------

    @Test
    fun updateStoreDefaultsAndRoundTrip() {
        val store = UpdateStateStore(context)
        assertTrue(store.autoCheckEnabled)
        assertNull(store.availableVersion)
        assertEquals(-1, store.pendingSessionId)
        assertFalse(store.lastManualCheckFailed)

        store.saveAvailable(candidate("1.2.0"), 456L)
        val known = store.knownCandidate()
        assertNotNull(known)
        assertEquals("1.2.0", known!!.version)
        assertEquals(GithubUpdateConfig.apkDownloadUrl("1.2.0"), known.apkAsset.browserDownloadUrl)
        assertEquals("a".repeat(64), known.apkAsset.digestHex)
        assertEquals(456L, store.lastCheckedAtMillis)

        store.reconcileWithInstalled("1.2.0")
        assertNull(store.availableVersion)
        store.saveAvailable(candidate("1.2.0"), 456L)
        store.reconcileWithInstalled("1.1.0")
        assertEquals("1.2.0", store.availableVersion)
    }

    @Test
    fun backgroundFailureDoesNotClaimUpToDate() {
        val store = UpdateStateStore(context)
        assertFalse(store.hasCheckedSuccessfully)
        // The worker's failure path only bumps the check timestamp...
        store.lastCheckedAtMillis = System.currentTimeMillis()
        // ...which must not flip the section to "up to date".
        assertFalse(store.hasCheckedSuccessfully)
        assertEquals(
            "아직 확인하지 않았습니다",
            com.deletehorizon.homewidget.pure.UpdateStateText.resolve(
                availableVersion = null,
                manualCheckFailed = store.lastManualCheckFailed,
                hasCheckedSuccessfully = store.hasCheckedSuccessfully,
            ),
        )
        store.markCheckedUpToDate(1000L)
        assertTrue(store.hasCheckedSuccessfully)
        store.markManualCheckFailed(2000L)
        assertTrue(store.lastManualCheckFailed)
        assertTrue(store.hasCheckedSuccessfully)
    }

    // ---- Settings section ---------------------------------------------------

    @Test
    fun settingsShowsInstalledVersionAndOffersUpdateOnlyWhenNewerKnown() {
        UpdateStateStore(context).saveAvailable(candidate("9.9.9"), 100L)
        val activity = launch()
        assertEquals(
            "현재 버전: 1.3.0",
            activity.findViewById<TextView>(R.id.text_installed_version).text.toString(),
        )
        assertEquals(
            "새 버전 9.9.9 사용 가능",
            activity.findViewById<TextView>(R.id.text_update_state).text.toString(),
        )
        assertEquals(
            View.VISIBLE,
            activity.findViewById<Button>(R.id.button_install_update).visibility,
        )
        assertTrue(activity.findViewById<Switch>(R.id.switch_auto_update).isChecked)
    }

    @Test
    fun settingsHidesUpdateButtonAndClearsStaleKnownVersion() {
        UpdateStateStore(context).saveAvailable(candidate("1.3.0"), 100L)
        val activity = launch()
        assertEquals(
            View.GONE,
            activity.findViewById<Button>(R.id.button_install_update).visibility,
        )
        assertNull(UpdateStateStore(context).availableVersion)
        // saveAvailable recorded a successful check, so this reads up-to-date.
        assertEquals(
            "최신 버전을 사용 중입니다",
            activity.findViewById<TextView>(R.id.text_update_state).text.toString(),
        )
    }

    @Test
    fun launchNeverRequestsNotificationPermissionButSectionTapDoes() {
        val activity = launch()
        assertNull(shadowOf(activity).lastRequestedPermission)

        // Tapping "지금 확인" asks (Android 13+), and only from this section.
        // The launched coroutine stays parked on Robolectric's paused main
        // looper, so no network call happens here.
        activity.findViewById<Button>(R.id.button_check_update).performClick()
        val requested = shadowOf(activity).lastRequestedPermission
        assertNotNull(requested)
        assertEquals(
            listOf(Manifest.permission.POST_NOTIFICATIONS),
            requested!!.requestedPermissions.toList(),
        )
    }

    @Test
    fun switchOffCancelsDailyCheckAndSwitchOnReschedules() {
        WorkScheduler.scheduleUpdateCheck(context)
        assertEquals(WorkInfo.State.ENQUEUED, workInfos().single().state)

        val activity = launch()
        val switch = activity.findViewById<Switch>(R.id.switch_auto_update)
        assertTrue(switch.isChecked)
        switch.performClick()
        assertFalse(switch.isChecked)
        assertFalse(UpdateStateStore(context).autoCheckEnabled)
        val afterOff = workInfos()
        assertTrue(
            "expected cancelled work, got $afterOff",
            afterOff.all { it.state == WorkInfo.State.CANCELLED },
        )

        switch.performClick()
        assertTrue(switch.isChecked)
        assertTrue(UpdateStateStore(context).autoCheckEnabled)
        // Cancelling then re-enqueuing leaves an active (enqueued) job; the
        // earlier cancelled info may be pruned or replaced depending on
        // WorkManager timing, so accept any non-cancelled active info.
        val afterOn = workInfos()
        assertTrue(
            "expected an active job after switching on, got $afterOn",
            afterOn.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING },
        )
    }

    // ---- Live refresh of the resumed settings screen ---------------------------

    @Test
    fun resumedSettingsRefreshesWhenUpdateStateChanges() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        val message = activity.findViewById<TextView>(R.id.text_update_message)
        assertEquals("", message.text.toString())

        // A state change (e.g. broadcast-driven) re-renders without onResume.
        UpdateStateStore(context).installMessage = "설치가 취소되었습니다."
        assertEquals("설치가 취소되었습니다.", message.text.toString())

        // After onPause the listener is gone: no more live refresh.
        controller.pause()
        UpdateStateStore(context).installMessage = "저장 공간이 부족합니다."
        assertEquals("설치가 취소되었습니다.", message.text.toString())

        controller.resume()
        assertEquals("저장 공간이 부족합니다.", message.text.toString())
    }

    @Test
    fun installFailureBroadcastRefreshesResumedSettings() {
        val store = UpdateStateStore(context)
        store.pendingSessionId = 77
        val activity = launch()
        val message = activity.findViewById<TextView>(R.id.text_update_message)
        InstallStatusReceiver().onReceive(
            context,
            statusIntent(77, PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertEquals("설치가 취소되었습니다.", message.text.toString())
    }

    @Test
    fun newIntentWithUpdateExtraScrollsToUpdateSection() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume().visible()
        val activity = controller.get()
        val scroll = activity.findViewById<ScrollView>(R.id.settings_scroll)
        val section = activity.findViewById<View>(R.id.section_app_update)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("section top=${section.top}", section.top > 0)
        assertEquals(0, scroll.scrollY)

        controller.newIntent(
            Intent(activity, SettingsActivity::class.java)
                .putExtra(UpdateNotifier.EXTRA_OPEN_UPDATE_SECTION, true),
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(section.top, scroll.scrollY)
    }

    @Test
    fun foldConfigurationChangeDoesNotRecreateActivity() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume().visible()
        val activity = controller.get()
        val switch = activity.findViewById<Switch>(R.id.switch_auto_update)
        switch.performClick()
        assertFalse(switch.isChecked)

        val config = AndroidConfiguration(activity.resources.configuration)
        config.orientation = AndroidConfiguration.ORIENTATION_LANDSCAPE
        config.smallestScreenWidthDp = 600
        config.screenWidthDp = 840
        config.screenHeightDp = 600
        config.screenLayout = config.screenLayout or
            AndroidConfiguration.SCREENLAYOUT_LONG_YES or
            AndroidConfiguration.SCREENLAYOUT_SIZE_LARGE
        controller.configurationChange(config)
        shadowOf(Looper.getMainLooper()).idle()

        // Handled via configChanges: same instance, view state intact.
        assertTrue(controller.get() === activity)
        val switchAfter = activity.findViewById<Switch>(R.id.switch_auto_update)
        assertTrue(switchAfter === switch)
        assertFalse(switchAfter.isChecked)
        assertEquals(
            "현재 버전: 1.3.0",
            activity.findViewById<TextView>(R.id.text_installed_version).text.toString(),
        )
        assertTrue(
            activity.findViewById<TextView>(R.id.text_update_state).text.isNotEmpty(),
        )
    }

    // ---- Notifications --------------------------------------------------------

    @Test
    fun notificationPostedOncePerVersionWhenPermissionGranted() {
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = shadowOf(
            context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager,
        )
        assertTrue(UpdateNotifier.notifyIfNewVersion(context, "1.2.0"))
        assertEquals(1, manager.allNotifications.size)
        assertFalse(UpdateNotifier.notifyIfNewVersion(context, "1.2.0"))
        assertEquals(1, manager.allNotifications.size)
        assertEquals("1.2.0", UpdateStateStore(context).notifiedVersion)

        // The tap target opens settings at the update section.
        val posted = manager.allNotifications.single()
        assertEquals(
            R.drawable.ic_update_notification,
            shadowOf(posted.smallIcon).resId,
        )
        val savedIntent = shadowOf(posted.contentIntent).savedIntent
        assertEquals(SettingsActivity::class.java.name, savedIntent.component?.className)
        assertTrue(savedIntent.getBooleanExtra(UpdateNotifier.EXTRA_OPEN_UPDATE_SECTION, false))

        // A different version notifies again (replacing the same-id post).
        assertTrue(UpdateNotifier.notifyIfNewVersion(context, "1.3.0"))
        assertEquals("1.3.0", UpdateStateStore(context).notifiedVersion)
    }

    @Test
    fun deniedNotificationPermissionStillShowsVersionInSection() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = shadowOf(
            context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager,
        )
        val store = UpdateStateStore(context)
        store.saveAvailable(candidate("9.9.9"), 100L)

        assertFalse(UpdateNotifier.notifyIfNewVersion(context, "9.9.9"))
        assertTrue(manager.allNotifications.isEmpty())
        // Not marked notified, and the known version is retained for the UI.
        assertNull(store.notifiedVersion)
        assertEquals("9.9.9", store.availableVersion)

        val activity = launch()
        assertEquals(
            "새 버전 9.9.9 사용 가능",
            activity.findViewById<TextView>(R.id.text_update_state).text.toString(),
        )
        assertEquals(
            View.VISIBLE,
            activity.findViewById<Button>(R.id.button_install_update).visibility,
        )
    }

    // ---- Install status receiver ----------------------------------------------

    private fun statusIntent(sessionId: Int, status: Int, confirm: Intent? = null): Intent {
        val intent = Intent(context, InstallStatusReceiver::class.java).apply {
            action = InstallStatusReceiver.ACTION_INSTALL_STATUS
            putExtra(PackageInstaller.EXTRA_STATUS, status)
            putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
        }
        if (confirm != null) intent.putExtra(Intent.EXTRA_INTENT, confirm)
        return intent
    }

    @Test
    fun pendingUserActionFromOtherSessionIsIgnored() {
        val store = UpdateStateStore(context)
        store.pendingSessionId = 77
        val receiver = InstallStatusReceiver()
        receiver.onReceive(
            context,
            statusIntent(
                sessionId = 78,
                status = PackageInstaller.STATUS_PENDING_USER_ACTION,
                confirm = Intent(context, SettingsActivity::class.java),
            ),
        )
        assertNull(InstallStatusReceiver.pendingConfirmIntent)
        assertFalse(store.pendingConfirmAvailable)
        receiver.onReceive(
            context,
            statusIntent(sessionId = 78, status = PackageInstaller.STATUS_FAILURE),
        )
        assertEquals(77, store.pendingSessionId)
        assertNull(store.installMessage)
    }

    @Test
    fun pendingUserActionWhileBackgroundedIsLeftForUserTap() {
        val store = UpdateStateStore(context)
        store.pendingSessionId = 77
        InstallForegroundTracker.isInForeground = false
        val confirm = Intent(context, SettingsActivity::class.java)
        InstallStatusReceiver().onReceive(
            context,
            statusIntent(77, PackageInstaller.STATUS_PENDING_USER_ACTION, confirm),
        )
        // Held, flagged, but not launched from the background.
        assertNotNull(InstallStatusReceiver.pendingConfirmIntent)
        assertTrue(store.pendingConfirmAvailable)
        assertNull(shadowOf(application).nextStartedActivity)

        InstallForegroundTracker.isInForeground = true
        assertTrue(InstallStatusReceiver.launchPendingConfirm(context))
        val started = shadowOf(application).nextStartedActivity
        assertNotNull(started)
        assertEquals(SettingsActivity::class.java.name, started!!.component?.className)
    }

    @Test
    fun installFailureMapsToShortKoreanMessageAndClearsPending() {
        val store = UpdateStateStore(context)
        store.pendingSessionId = 77
        InstallStatusReceiver().onReceive(
            context,
            statusIntent(77, PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertEquals("설치가 취소되었습니다.", store.installMessage)
        assertEquals(-1, store.pendingSessionId)
        assertFalse(store.pendingConfirmAvailable)
    }

    @Test
    fun installSuccessClearsPendingAndStaleUpdateState() {
        val store = UpdateStateStore(context)
        store.pendingSessionId = 77
        store.saveAvailable(candidate("9.9.9"), 100L)
        InstallStatusReceiver().onReceive(
            context,
            statusIntent(77, PackageInstaller.STATUS_SUCCESS),
        )
        assertEquals(-1, store.pendingSessionId)
        assertNull(store.availableVersion)
        assertNull(InstallStatusReceiver.pendingConfirmIntent)
    }

    companion object {
        private val testKey: SecretKey by lazy {
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }
    }
}
