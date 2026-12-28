package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.pm.PackageManager
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.ListView
import android.widget.TextView
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.ui.AllAppsActivity
import com.deletehorizon.homewidget.ui.AppListItem
import com.deletehorizon.homewidget.ui.AppListRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
        assertEquals(false, info.exported)
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        assertTrue(activity.findViewById<EditText>(R.id.input_app_search) != null)
        assertTrue(activity.findViewById<ListView>(R.id.list_all_apps) != null)
    }

    @Test
    fun tappingAnAppOpensItAndFinishes() {
        WidgetFixtures.seedFakeIcons(40)
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[0])
        activity.showApps(listOf(AppListItem("가짜 앱", component)))
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        // Drain any started-activity intents recorded before this tap
        // (the instrumentation queue is shared within the sandbox).
        while (shadowOf(activity).peekNextStartedActivity() != null) {
            shadowOf(activity).nextStartedActivity
        }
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

    @Test
    fun tappingAMissingAppShowsToastAndStays() {
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        val missing = ComponentName("com.example.notinstalled", "com.example.notinstalled.Main")
        activity.showApps(listOf(AppListItem("없는 앱", missing)))
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        list.performItemClick(list.getChildAt(0), 0, 0)
        assertEquals(false, activity.isFinishing)
        assertEquals(
            "앱을 열 수 없습니다",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun pickerModeReturnsSelectionWithoutLaunching() {
        WidgetFixtures.seedFakeIcons(40)
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, emptyList()),
        ).create().start().resume().get()
        val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[1])
        picker.showApps(listOf(AppListItem("가짜 메일", component)))
        val list = picker.findViewById<ListView>(R.id.list_all_apps)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        list.performItemClick(list.getChildAt(0), 0, 0)
        assertEquals(true, picker.isFinishing)
        val result = shadowOf(picker).resultIntent
        assertEquals(component.flattenToString(), result.getStringExtra(AllAppsActivity.EXTRA_RESULT_COMPONENT))
        assertEquals(null, shadowOf(picker).nextStartedActivity)
    }

    // --- Favorite sections (1.9.0) -------------------------------------
    // Fake components 1..4 with plain labels, so label order is obvious:
    // 1=Delta, 2=Alpha, 3=Charlie, 4=Bravo.

    private fun flat(index: Int): String = WidgetFixtures.FAKE_SHORTCUTS[index - 1]

    private fun fakeItem(index: Int, label: String) =
        AppListItem(label, WidgetFixtures.fakeComponent(flat(index)))

    /** Deliberately unsorted: ordering must come from the screen, not the input. */
    private fun unsortedItems() = listOf(
        fakeItem(1, "Delta"),
        fakeItem(2, "Alpha"),
        fakeItem(4, "Bravo"),
        fakeItem(3, "Charlie"),
    )

    private fun adapterOf(activity: AllAppsActivity): ListAdapter =
        activity.findViewById<ListView>(R.id.list_all_apps).adapter

    private fun rowLabels(adapter: ListAdapter): List<String> =
        (0 until adapter.count).map { position ->
            when (val row = adapter.getItem(position) as AppListRow) {
                is AppListRow.Header -> "제목:${row.title}"
                is AppListRow.App -> row.item.label + if (row.favorite) "(즐겨찾기)" else ""
            }
        }

    private fun saveFavorites(components: List<String>) {
        SettingsStore(context).save(WidgetPrefs(appShortcutComponents = components))
    }

    private fun labelText(rowView: View, favorite: Boolean): String =
        (rowView as LinearLayout).getChildAt(if (favorite) 2 else 1).let { (it as TextView).text.toString() }

    @Test
    fun favoritesComeFirstInSavedOrderWithHeadingsStarAndNoDuplicates() {
        // Saved order Charlie, Delta; the gone app must be skipped.
        saveFavorites(listOf(flat(3), flat(1), "com.example.gone/com.example.gone.Main"))
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(unsortedItems())
        val adapter = adapterOf(activity)

        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Charlie(즐겨찾기)",
                "Delta(즐겨찾기)",
                "제목:전체 앱",
                "Alpha",
                "Bravo",
            ),
            rowLabels(adapter),
        )
        // Favorite labels appear exactly once (not repeated below).
        assertEquals(1, rowLabels(adapter).count { it.startsWith("Charlie") })

        // View types: heading, favorite and plain rows are all distinct.
        assertEquals(3, adapter.viewTypeCount)
        assertEquals(
            3,
            listOf(
                adapter.getItemViewType(0),
                adapter.getItemViewType(1),
                adapter.getItemViewType(4),
            ).distinct().size,
        )
        assertFalse(adapter.isEnabled(0))
        assertFalse(adapter.isEnabled(3))
        assertTrue(adapter.isEnabled(1))
        assertTrue(adapter.isEnabled(4))
        assertFalse(adapter.areAllItemsEnabled())

        // Favorite row carries a visible star; the row as a whole is the
        // single accessibility label, and every child is excluded from
        // accessibility so a screen reader reads the app exactly once.
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        val favoriteRow = adapter.getView(1, null, list) as LinearLayout
        assertEquals("즐겨찾기 · Charlie", favoriteRow.contentDescription)
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_YES,
            favoriteRow.importantForAccessibility,
        )
        val star = favoriteRow.getChildAt(1) as ImageView
        assertEquals(View.VISIBLE, star.visibility)
        assertNotNull(star.drawable)
        assertNull(star.contentDescription)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, star.importantForAccessibility)
        val favoriteIcon = favoriteRow.getChildAt(0) as ImageView
        assertNull(favoriteIcon.contentDescription)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, favoriteIcon.importantForAccessibility)
        val favoriteLabel = favoriteRow.getChildAt(2) as TextView
        assertEquals("Charlie", favoriteLabel.text.toString())
        assertNull(favoriteLabel.contentDescription)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, favoriteLabel.importantForAccessibility)

        // Plain row has no star, and its name is likewise read once, from
        // the row itself, with no favorite announcement.
        val plainRow = adapter.getView(4, null, list) as LinearLayout
        assertEquals(2, plainRow.childCount)
        assertEquals("Alpha", plainRow.contentDescription)
        assertEquals("Alpha", labelText(plainRow, favorite = false))
        assertNull(plainRow.getChildAt(0).contentDescription)
        assertNull(plainRow.getChildAt(1).contentDescription)
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO,
            plainRow.getChildAt(1).importantForAccessibility,
        )
    }

    @Test
    fun noFavoritesMeansNoHeadingsAndPlainLabelOrder() {
        saveFavorites(emptyList())
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(unsortedItems())
        val adapter = adapterOf(activity)

        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Delta"), rowLabels(adapter))
        assertTrue(adapter.areAllItemsEnabled())
        assertTrue((0 until adapter.count).all { adapter.isEnabled(it) })
    }

    @Test
    fun searchKeepsGroupingAndHidesEmptySectionHeadings() {
        saveFavorites(listOf(flat(3), flat(1)))
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(unsortedItems())
        val adapter = adapterOf(activity)
        val search = activity.findViewById<EditText>(R.id.input_app_search)

        // Only a plain app matches: no favorites heading, but the
        // "전체 앱" section the result sits in is still titled.
        search.setText("Alpha")
        assertEquals(listOf("제목:전체 앱", "Alpha"), rowLabels(adapter))

        // Only a favorite matches: no "전체 앱" heading.
        search.setText("Charlie")
        assertEquals(listOf("제목:즐겨찾기", "Charlie(즐겨찾기)"), rowLabels(adapter))

        // A query matching both sections keeps favorites first.
        search.setText("a")
        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Charlie(즐겨찾기)",
                "Delta(즐겨찾기)",
                "제목:전체 앱",
                "Alpha",
                "Bravo",
            ),
            rowLabels(adapter),
        )

        search.setText("없는앱")
        assertEquals(0, adapter.count)
    }

    @Test
    fun headingsAreNotTappableAndRecycledRowsDoNotLeakStarOrTitle() {
        saveFavorites(listOf(flat(2)))
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(
            listOf(
                fakeItem(2, "Alpha"),
                fakeItem(4, "Bravo"),
                fakeItem(3, "Charlie"),
            ),
        )
        val adapter = adapterOf(activity)
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        assertEquals(
            listOf("제목:즐겨찾기", "Alpha(즐겨찾기)", "제목:전체 앱", "Bravo", "Charlie"),
            rowLabels(adapter),
        )

        // Headings: disabled in the adapter and inert as views. In
        // particular isClickable stays false (setOnClickListener(null)
        // alone would flip it back to true), and TalkBack treats the
        // heading as a heading, not as a tappable row.
        val heading = adapter.getView(0, null, list)
        assertFalse(adapter.isEnabled(0))
        assertFalse(heading.hasOnClickListeners())
        assertFalse(heading.isClickable)
        assertTrue((heading as TextView).isAccessibilityHeading)
        assertFalse(heading.performClick())
        assertFalse(activity.isFinishing)

        val favoriteRow = adapter.getView(1, null, list) as LinearLayout
        val plainRow = adapter.getView(3, null, list) as LinearLayout
        assertEquals(3, favoriteRow.childCount)
        assertEquals(2, plainRow.childCount)

        // A favorite convertView forced into a plain row must not lend its
        // star (different view type: the view is rebuilt, not rebound).
        val plainFromFavorite = adapter.getView(3, favoriteRow, list) as LinearLayout
        assertNotSame(favoriteRow, plainFromFavorite)
        assertEquals(2, plainFromFavorite.childCount)
        assertEquals("Bravo", labelText(plainFromFavorite, favorite = false))

        // ... and the other crossings: plain into favorite, app into
        // heading, heading into app.
        val favoriteFromPlain = adapter.getView(1, plainRow, list) as LinearLayout
        assertNotSame(plainRow, favoriteFromPlain)
        assertEquals(3, favoriteFromPlain.childCount)
        assertEquals(View.VISIBLE, favoriteFromPlain.getChildAt(1).visibility)
        assertEquals("Alpha", labelText(favoriteFromPlain, favorite = true))

        val headingFromApp = adapter.getView(2, plainRow, list)
        assertTrue(headingFromApp is TextView)
        assertEquals("전체 앱", (headingFromApp as TextView).text.toString())
        assertFalse(headingFromApp.performClick())

        val appFromHeading = adapter.getView(3, heading, list)
        assertTrue(appFromHeading is LinearLayout)
        assertEquals("Bravo", labelText(appFromHeading, favorite = false))

        // Same-type recycling rebinds in place without stale text or a
        // stale accessibility label from the previous row.
        val rebound = adapter.getView(4, plainRow, list) as LinearLayout
        assertSame(plainRow, rebound)
        assertEquals("Charlie", labelText(rebound, favorite = false))
        assertEquals("Charlie", rebound.contentDescription)
    }

    @Test
    fun pickerModeUsesPendingSelectionOrderKeepsSelectedMarkAndReturnsTap() {
        // Saved settings say Alpha; the picker must ignore them in favour
        // of its pending selection (Charlie, Delta, plus a gone app).
        saveFavorites(listOf(flat(2)))
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(
                context,
                listOf(flat(3), flat(1), "com.example.gone/com.example.gone.Main"),
            ),
        ).create().start().resume().get()
        picker.showApps(unsortedItems())
        val adapter = adapterOf(picker)
        val list = picker.findViewById<ListView>(R.id.list_all_apps)

        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Charlie(즐겨찾기)",
                "Delta(즐겨찾기)",
                "제목:전체 앱",
                "Alpha",
                "Bravo",
            ),
            rowLabels(adapter),
        )

        // Picked favorites keep the " · 선택됨" suffix in the text and in
        // the row's single accessibility label; plain rows have neither
        // suffix nor favorite announcement.
        val favoriteRow = adapter.getView(1, null, list) as LinearLayout
        assertEquals("Charlie · 선택됨", labelText(favoriteRow, favorite = true))
        assertEquals("즐겨찾기 · Charlie · 선택됨", favoriteRow.contentDescription)
        assertNull((favoriteRow.getChildAt(2) as TextView).contentDescription)
        assertNull(favoriteRow.getChildAt(1).contentDescription)
        val plainRow = adapter.getView(4, null, list) as LinearLayout
        assertEquals("Alpha", labelText(plainRow, favorite = false))
        assertEquals("Alpha", plainRow.contentDescription)

        // The heading above the favorites does nothing when tapped...
        assertFalse(adapter.getView(0, null, list).performClick())
        assertFalse(picker.isFinishing)

        // ...while tapping the favorite row returns it without launching.
        favoriteRow.performClick()
        assertTrue(picker.isFinishing)
        val result = shadowOf(picker).resultIntent
        assertEquals(flat(3), result.getStringExtra(AllAppsActivity.EXTRA_RESULT_COMPONENT))
        assertEquals("Charlie", result.getStringExtra(AllAppsActivity.EXTRA_RESULT_LABEL))
        assertEquals(null, shadowOf(picker).nextStartedActivity)
    }

    @Test
    fun returningWithChangedSavedFavoritesRefreshesOrderButKeepsSearchText() {
        saveFavorites(listOf(flat(3)))
        val controller = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        activity.showApps(unsortedItems())
        val adapter = adapterOf(activity)
        val search = activity.findViewById<EditText>(R.id.input_app_search)

        // "l" matches Alpha, Charlie and Delta (not Bravo).
        search.setText("l")
        assertEquals(
            listOf("제목:즐겨찾기", "Charlie(즐겨찾기)", "제목:전체 앱", "Alpha", "Delta"),
            rowLabels(adapter),
        )

        // Favorites saved elsewhere while this screen was away: returning
        // re-reads them, in the new saved order, under the same query.
        saveFavorites(listOf(flat(1), flat(2)))
        controller.pause().resume()
        assertEquals("l", search.text.toString())
        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Delta(즐겨찾기)",
                "Alpha(즐겨찾기)",
                "제목:전체 앱",
                "Charlie",
            ),
            rowLabels(adapter),
        )

        // And when every saved favorite is gone, the headings disappear
        // entirely while the query still applies.
        saveFavorites(listOf("com.example.gone/com.example.gone.Main"))
        controller.pause().resume()
        assertEquals(listOf("Alpha", "Charlie", "Delta"), rowLabels(adapter))
        controller.pause().stop().destroy()
    }
}
