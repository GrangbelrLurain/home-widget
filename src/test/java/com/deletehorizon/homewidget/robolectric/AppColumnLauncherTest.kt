package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.ui.AppShortcutLauncherActivity
import com.deletehorizon.homewidget.widget.WidgetIntents
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class AppColumnLauncherTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        WidgetFixtures.seedFakeIcons(40)
        // Only FAKE_SHORTCUTS[0] is a registered shortcut.
        SettingsStore(context).save(
            WidgetPrefs(appShortcutComponents = listOf(WidgetFixtures.FAKE_SHORTCUTS[0])),
        )
    }

    private fun launchWith(
        flat: String?,
        action: String? = WidgetIntents.ACTION_LAUNCH_APP_SHORTCUT,
    ): AppShortcutLauncherActivity {
        val intent = Intent(context, AppShortcutLauncherActivity::class.java)
        intent.action = action
        if (flat != null) {
            intent.putExtra(AppShortcutLauncherActivity.EXTRA_COMPONENT, flat)
        }
        val activity = Robolectric.buildActivity(AppShortcutLauncherActivity::class.java, intent)
            .create().get()
        assertTrue("trampoline must finish immediately", activity.isFinishing)
        return activity
    }

    @Test
    fun registeredShortcutIsLaunchedExplicitly() {
        val activity = launchWith(WidgetFixtures.FAKE_SHORTCUTS[0])
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("registered app must be started", started)
        val expected = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[0])
        assertEquals(expected, started.component)
        assertEquals(Intent.ACTION_MAIN, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun unregisteredShortcutIsRejected() {
        // Installed and seeded, but not in the saved shortcut list.
        val activity = launchWith(WidgetFixtures.FAKE_SHORTCUTS[1])
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun missingOrMalformedComponentIsRejected() {
        assertNull(shadowOf(launchWith(null)).nextStartedActivity)
        assertNull(shadowOf(launchWith("not a component")).nextStartedActivity)
        val activity = launchWith("com.example.fakeapp1/.Activity1")
        // Parses to component 1 already covered above; the shorthand form
        // of the registered app must still be recognized.
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(
            WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[0]),
            started.component,
        )
    }

    @Test
    fun wrongOrMissingActionIsRejectedEvenForRegisteredApp() {
        assertNull(
            shadowOf(launchWith(WidgetFixtures.FAKE_SHORTCUTS[0], action = "android.intent.action.VIEW"))
                .nextStartedActivity,
        )
        assertNull(
            shadowOf(launchWith(WidgetFixtures.FAKE_SHORTCUTS[0], action = null))
                .nextStartedActivity,
        )
    }

    @Test
    fun activityIsInvisibleOwnTaskAndNotExported() {
        val info = context.packageManager.getActivityInfo(
            ComponentName(
                context.packageName,
                AppShortcutLauncherActivity::class.java.name,
            ),
            0,
        )
        assertEquals(false, info.exported)
        assertEquals(
            "com.deletehorizon.homewidget.appshortcut",
            info.taskAffinity,
        )
        assertTrue(
            "excludeFromRecents flag=${info.flags}",
            info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0,
        )
        assertTrue(
            "noHistory flag=${info.flags}",
            info.flags and ActivityInfo.FLAG_NO_HISTORY != 0,
        )
    }

    @Test
    fun fillInIntentTemplatePairsWithTrampoline() {
        // The renderer-facing factories agree: fill-in names the app, the
        // template targets only the trampoline (mutable, updated current).
        val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[0])
        val fillIn = WidgetIntents.appShortcutFillInIntent(component)
        assertEquals(
            WidgetFixtures.FAKE_SHORTCUTS[0],
            fillIn.getStringExtra(AppShortcutLauncherActivity.EXTRA_COMPONENT),
        )
        val pending = WidgetIntents.appColumnTemplatePending(context, 4242)
        val shadow = shadowOf(pending)
        val flags = shadow.javaClass.methods.firstOrNull { it.name == "getFlags" }
            ?.invoke(shadow) as? Int
        assertNotNull(flags)
        assertTrue(flags!! and android.app.PendingIntent.FLAG_MUTABLE != 0)
        assertTrue(flags and android.app.PendingIntent.FLAG_UPDATE_CURRENT != 0)
        val saved = shadow.javaClass.methods.firstOrNull { it.name == "getSavedIntent" }
            ?.invoke(shadow) as? Intent
        assertEquals(
            AppShortcutLauncherActivity::class.java.name,
            saved?.component?.className,
        )
        assertEquals(WidgetIntents.ACTION_LAUNCH_APP_SHORTCUT, saved?.action)
        assertEquals(context.packageName, saved?.component?.packageName)
    }
}
