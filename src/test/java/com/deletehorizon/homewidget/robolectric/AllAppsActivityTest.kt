package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.pm.PackageManager
import android.widget.EditText
import android.widget.ListView
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.ui.AllAppsActivity
import com.deletehorizon.homewidget.ui.AppListItem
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class AllAppsActivityTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun excludedFromRecentsAndHasSearchBox() {
        val info = context.packageManager.getActivityInfo(
            ComponentName(context.packageName, AllAppsActivity::class.java.name),
            0,
        )
        assertTrue(
            "excludeFromRecents flag missing: ${info.flags}",
            info.flags and android.content.pm.ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0,
        )
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        assertTrue(activity.findViewById<EditText>(R.id.input_app_search) != null)
        assertTrue(activity.findViewById<ListView>(R.id.list_all_apps) != null)
    }

    @Test
    fun tappingAnAppOpensItAndFinishes() {
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        val component = ComponentName("com.example.fakeapp1", "com.example.fakeapp1.Activity1")
        activity.showApps(listOf(AppListItem("가짜 앱", component)))
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        list.performItemClick(list.getChildAt(0), 0, 0)
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(component, started.component)
        assertTrue("activity should finish after launching", activity.isFinishing)
        // The activity must not run with QUERY_ALL_PACKAGES or other new permissions.
        val perms = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS,
        ).requestedPermissions?.toList().orEmpty()
        assertTrue(perms.none { it.contains("QUERY_ALL") })
    }
}
