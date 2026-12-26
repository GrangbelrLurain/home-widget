package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.widget.TextView
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.pure.ItineraryItem
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.ui.AllAppsActivity
import com.deletehorizon.homewidget.ui.AppShortcutLauncherActivity
import com.deletehorizon.homewidget.ui.EventDetailActivity
import com.deletehorizon.homewidget.ui.SettingsActivity
import com.deletehorizon.homewidget.widget.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/**
 * Regression tests for the sheet-over-settings bug: the detail sheet and
 * the all-apps screen used to share the settings screen's (default) task
 * affinity, so a widget tap with FLAG_ACTIVITY_NEW_TASK brought the
 * settings task forward and stacked the sheet on top of it. Each screen
 * now has its own task affinity, so finishing the sheet (its task's root)
 * drops straight back to whatever was showing before (the home screen).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TaskAffinityTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val today = WidgetFixtures.TODAY
    private val baseUrl = "https://home-lab.example.com"

    private fun activityInfo(cls: Class<*>): ActivityInfo =
        context.packageManager.getActivityInfo(
            ComponentName(context.packageName, cls.name),
            0,
        )

    /** Affinity the system actually uses: an unspecified affinity defaults to the package name. */
    private fun effectiveAffinity(info: ActivityInfo): String =
        info.taskAffinity ?: info.packageName

    @Test
    fun affinitiesAreDistinctAndLaunchModesMatch() {
        val settings = activityInfo(SettingsActivity::class.java)
        val detail = activityInfo(EventDetailActivity::class.java)
        val allApps = activityInfo(AllAppsActivity::class.java)
        val trampoline = activityInfo(AppShortcutLauncherActivity::class.java)

        assertEquals(context.packageName, effectiveAffinity(settings))
        assertEquals(
            "com.deletehorizon.homewidget.detail",
            effectiveAffinity(detail),
        )
        assertEquals(
            "com.deletehorizon.homewidget.allapps",
            effectiveAffinity(allApps),
        )
        assertEquals(
            "com.deletehorizon.homewidget.appshortcut",
            effectiveAffinity(trampoline),
        )
        assertEquals(
            4,
            setOf(
                effectiveAffinity(settings),
                effectiveAffinity(detail),
                effectiveAffinity(allApps),
                effectiveAffinity(trampoline),
            ).size,
        )

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, detail.launchMode)
        // Standard launch mode has no named constant: it is 0.
        assertEquals(0, settings.launchMode)
        assertEquals(0, allApps.launchMode)
        assertEquals(0, trampoline.launchMode)
        assertTrue(
            trampoline.flags and ActivityInfo.FLAG_NO_HISTORY != 0,
        )

        // Both transient screens stay out of recents; settings remains the
        // launcher screen and is untouched.
        assertTrue(
            detail.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0,
        )
        assertTrue(
            allApps.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0,
        )
        assertTrue(settings.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS == 0)
    }

    private fun itin(id: String, title: String, hour: Int) = ItineraryItem(
        id = id, tripId = "tt", tripTitle = "여행", title = title,
        date = today, startTime = LocalTime.of(hour, 0), placeName = null,
        url = "https://home-lab.example.com/trips/tt/itinerary/$id",
    )

    private fun annotated(
        itinerary: List<ItineraryItem>,
    ): List<ScheduleLogic.Annotated> = ScheduleLogic.annotate(
        ScheduleLogic.merge(itinerary, emptyList(), today = today),
        WidgetFixtures.NOW,
    )

    @Test
    fun widgetIntentsCarryNewTaskToTheirDedicatedTasks() {
        val item = ScheduleLogic.toUnified(itin("a1", "첫 일정", 13))

        val detail = WidgetIntents.eventDetailIntent(context, item)
        assertEquals(EventDetailActivity::class.java.name, detail.component?.className)
        assertTrue(detail.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        val list = WidgetIntents.scheduleListIntent(context)
        assertEquals(EventDetailActivity::class.java.name, list.component?.className)
        assertTrue(list.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        val allApps = WidgetIntents.allAppsIntent(context)
        assertEquals(AllAppsActivity::class.java.name, allApps.component?.className)
        assertTrue(allApps.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        // Opening settings from the widget intentionally keeps NEW_TASK:
        // it targets the settings task (its default affinity), not the
        // sheet's or the all-apps task.
        val settings = WidgetIntents.settingsIntent(context)
        assertEquals(SettingsActivity::class.java.name, settings.component?.className)
        assertTrue(settings.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)

        // The in-app picker launch carries no NEW_TASK, so it stays on top
        // of the settings screen that started it for a result.
        val picker = AllAppsActivity.pickerIntent(context, emptyList())
        assertEquals(AllAppsActivity::class.java.name, picker.component?.className)
        assertTrue(picker.flags and Intent.FLAG_ACTIVITY_NEW_TASK == 0)
    }

    @Test
    fun onNewIntentRefreshesTheAlreadyOpenSheet() {
        val items = annotated(
            listOf(
                itin("a1", "첫 일정", 13),
                itin("a2", "둘째 일정", 15),
                itin("a3", "셋째 일정", 17),
            ),
        )
        val controller = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.eventDetailIntent(context, items[0].item),
        ).create().start().resume()
        val activity = controller.get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(
            "첫 일정",
            activity.findViewById<TextView>(R.id.detail_title).text.toString(),
        )

        // While the sheet is open, tapping another widget row must reuse
        // the same sheet instance (singleTask) and show the new item via
        // onNewIntent, not stack a second sheet.
        controller.newIntent(WidgetIntents.eventDetailIntent(context, items[2].item))
        assertEquals(
            "셋째 일정",
            activity.findViewById<TextView>(R.id.detail_title).text.toString(),
        )
        assertEquals(
            "3 / 3",
            activity.findViewById<TextView>(R.id.detail_position).text.toString(),
        )
        assertTrue("sheet must stay open after onNewIntent", !activity.isFinishing)
    }
}
