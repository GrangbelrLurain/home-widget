package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.pm.PackageManager
import android.view.View
import android.widget.Button
import android.widget.CheckBox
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

    // Changed for multi-select: a tap now toggles the check instead of
    // returning one app and closing; 완료 returns the whole selection.
    @Test
    fun pickerModeTogglesWithoutLaunchingAndDoneReturnsSelection() {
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
        assertEquals(false, picker.isFinishing)
        val done = picker.findViewById<android.widget.Button>(R.id.button_picker_done)
        assertEquals("완료 (1개)", done.text.toString())
        done.performClick()
        assertEquals(true, picker.isFinishing)
        val result = shadowOf(picker).resultIntent
        assertEquals(
            listOf(component.flattenToString()),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
        assertEquals(
            listOf("가짜 메일"),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_LABELS),
        )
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

    private fun checkBoxOf(rowView: View): CheckBox {
        fun find(view: View): CheckBox? {
            if (view is CheckBox) return view
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        return checkNotNull(find(rowView)) { "no checkbox in row" }
    }

    private fun doneButton(activity: AllAppsActivity): Button =
        activity.findViewById(R.id.button_picker_done)

    /** Taps the app row showing [label] through the adapter view. */
    private fun tapLabel(activity: AllAppsActivity, label: String) {
        val adapter = adapterOf(activity)
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        val position = (0 until adapter.count).first { position ->
            (adapter.getItem(position) as? AppListRow.App)?.item?.label == label
        }
        (adapter.getView(position, null, list) as LinearLayout).performClick()
    }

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

    // Changed for multi-select: the " · 선택됨" text is gone (a checkbox
    // shows the state instead), tapping toggles instead of returning,
    // and only 완료 returns the selection.
    @Test
    fun pickerModeUsesPendingSelectionOrderWithChecksAndDoneReturnsAll() {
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

        // The label carries no " · 선택됨" suffix any more; the checkbox
        // shows the state, and the row's single accessibility label
        // still announces the selection exactly once.
        val favoriteRow = adapter.getView(1, null, list) as LinearLayout
        assertEquals("Charlie", labelText(favoriteRow, favorite = true))
        assertEquals("즐겨찾기 · Charlie · 선택됨", favoriteRow.contentDescription)
        assertNull((favoriteRow.getChildAt(2) as TextView).contentDescription)
        assertNull(favoriteRow.getChildAt(1).contentDescription)
        val favoriteCheck = checkBoxOf(favoriteRow)
        assertTrue(favoriteCheck.isChecked)
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO,
            favoriteCheck.importantForAccessibility,
        )
        val plainRow = adapter.getView(4, null, list) as LinearLayout
        assertEquals("Alpha", labelText(plainRow, favorite = false))
        assertEquals("Alpha", plainRow.contentDescription)
        assertFalse(checkBoxOf(plainRow).isChecked)
        // The gone favorite counts toward 완료 (N개) from the start.
        val done = picker.findViewById<android.widget.Button>(R.id.button_picker_done)
        assertEquals("완료 (3개)", done.text.toString())

        // The heading above the favorites does nothing when tapped...
        assertFalse(adapter.getView(0, null, list).performClick())
        assertFalse(picker.isFinishing)

        // ...while tapping the favorite row unchecks it in place: the
        // screen stays open and the frozen sections do not move.
        favoriteRow.performClick()
        assertFalse(picker.isFinishing)
        assertFalse(checkBoxOf(favoriteRow).isChecked)
        assertEquals("완료 (2개)", done.text.toString())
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

        // Checking a plain app also leaves it in the 전체 앱 section.
        plainRow.performClick()
        assertTrue(checkBoxOf(plainRow).isChecked)
        assertEquals("Alpha · 선택됨", plainRow.contentDescription)
        assertEquals("제목:전체 앱", rowLabels(adapter)[3])
        assertEquals("Alpha", rowLabels(adapter)[4])

        // 완료 returns the rest in order: Delta (kept its slot), the gone
        // app (kept its slot), then Alpha (newly checked, appended last).
        done.performClick()
        assertTrue(picker.isFinishing)
        val result = shadowOf(picker).resultIntent
        assertEquals(
            listOf(flat(1), "com.example.gone/com.example.gone.Main", flat(2)),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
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

    // --- Multi-select picker (1.10.0) -----------------------------------

    @Test
    fun pickerDoneReturnsNewChecksInTapOrderAndReaddedAppGoesLast() {
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, emptyList()),
        ).create().start().resume().get()
        picker.showApps(unsortedItems())
        val done = doneButton(picker)
        assertEquals("완료 (0개)", done.text.toString())

        tapLabel(picker, "Charlie")
        tapLabel(picker, "Alpha")
        assertEquals("완료 (2개)", done.text.toString())
        // Off and back on: Charlie moves behind Alpha.
        tapLabel(picker, "Charlie")
        tapLabel(picker, "Charlie")
        assertEquals("완료 (2개)", done.text.toString())

        done.performClick()
        val result = shadowOf(picker).resultIntent
        assertEquals(
            listOf(flat(2), flat(3)),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
        assertEquals(
            listOf("Alpha", "Charlie"),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_LABELS),
        )
    }

    @Test
    fun pickerSelectionSurvivesSearchChanges() {
        saveFavorites(emptyList())
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, listOf(flat(3))),
        ).create().start().resume().get()
        picker.showApps(unsortedItems())
        val search = picker.findViewById<EditText>(R.id.input_app_search)

        tapLabel(picker, "Alpha")
        search.setText("Alpha")
        val adapter = adapterOf(picker)
        assertEquals(listOf("Alpha"), rowLabels(adapter).filter { it.startsWith("Alpha") })
        search.setText("없는앱")
        assertEquals(0, adapter.count)
        search.setText("")
        // Both checks are still on after the searches.
        assertEquals("완료 (2개)", doneButton(picker).text.toString())
        doneButton(picker).performClick()
        assertEquals(
            listOf(flat(3), flat(2)),
            shadowOf(picker).resultIntent
                .getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
    }

    @Test
    fun pickerBackCancelsWithoutReturningSelection() {
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, listOf(flat(3))),
        ).create().start().resume().get()
        picker.showApps(unsortedItems())
        tapLabel(picker, "Alpha")
        picker.onBackPressedDispatcher.onBackPressed()
        assertTrue(picker.isFinishing)
        assertEquals(android.app.Activity.RESULT_CANCELED, shadowOf(picker).resultCode)
    }

    @Test
    fun pickerSelectionAndOrderSurviveRecreationAndOnResume() {
        val controller = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, listOf(flat(3))),
        ).create().start().resume()
        val picker = controller.get()
        picker.showApps(unsortedItems())
        tapLabel(picker, "Alpha")
        tapLabel(picker, "Charlie")
        tapLabel(picker, "Charlie")
        // Selection order now: Alpha, Charlie. Returning (onResume) with
        // different saved favorites must not overwrite it.
        saveFavorites(listOf(flat(4)))
        controller.pause().resume()
        assertEquals("완료 (2개)", doneButton(controller.get()).text.toString())

        controller.recreate()
        val recreated = controller.get()
        recreated.showApps(unsortedItems())
        assertEquals("완료 (2개)", doneButton(recreated).text.toString())
        val adapter = adapterOf(recreated)
        val list = recreated.findViewById<ListView>(R.id.list_all_apps)
        val charliePosition = (0 until adapter.count).first { position ->
            (adapter.getItem(position) as? AppListRow.App)?.item?.label == "Charlie"
        }
        val charlieRow = adapter.getView(charliePosition, null, list) as LinearLayout
        assertTrue(checkBoxOf(charlieRow).isChecked)
        doneButton(recreated).performClick()
        assertEquals(
            listOf(flat(2), flat(3)),
            shadowOf(recreated).resultIntent
                .getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun pickerDoneDuringLoadingKeepsExistingSelection() {
        // No showApps() yet: the app list is still loading, but 완료 must
        // return the existing registration (including the gone app).
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(
                context,
                listOf(flat(3), "com.example.gone/com.example.gone.Main"),
                listOf("Charlie", "없는 앱"),
            ),
        ).create().start().resume().get()
        val done = doneButton(picker)
        assertEquals("완료 (2개)", done.text.toString())
        done.performClick()
        assertTrue(picker.isFinishing)
        val result = shadowOf(picker).resultIntent
        assertEquals(
            listOf(flat(3), "com.example.gone/com.example.gone.Main"),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
        assertEquals(
            listOf("Charlie", "없는 앱"),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_LABELS),
        )
    }

    @Test
    fun doneButtonHiddenInNormalMode() {
        saveFavorites(emptyList())
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(unsortedItems())
        assertEquals(View.GONE, doneButton(activity).visibility)
    }

    @Test
    fun longPressInNormalModeTogglesFavoriteSavesOnlyShortcutsAndToasts() {
        // Distinct other settings that the long-press save must not touch.
        SettingsStore(context).save(
            WidgetPrefs(
                baseUrl = "https://example.com",
                marginDp = 24,
                appShortcutComponents = listOf(flat(3)),
            ),
        )
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(unsortedItems())
        val adapter = adapterOf(activity)
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        while (shadowOf(activity).peekNextStartedActivity() != null) {
            shadowOf(activity).nextStartedActivity
        }
        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Charlie(즐겨찾기)",
                "제목:전체 앱",
                "Alpha",
                "Bravo",
                "Delta",
            ),
            rowLabels(adapter),
        )

        // Long-press the plain Alpha row: it becomes a favorite, saved
        // immediately at the end, sections redraw, the app does not open.
        val plainRow = adapter.getView(3, null, list) as LinearLayout
        assertEquals(
            "즐겨찾기 추가",
            longClickLabelOf(plainRow),
        )
        assertTrue(plainRow.performLongClick())
        assertFalse(activity.isFinishing)
        assertNull(shadowOf(activity).peekNextStartedActivity())
        assertEquals(
            "즐겨찾기에 추가했어요",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast(),
        )
        var saved = SettingsStore(context).load()
        assertEquals(listOf(flat(3), flat(2)), saved.appShortcutComponents)
        assertEquals("https://example.com", saved.baseUrl)
        assertEquals(24, saved.marginDp)
        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Charlie(즐겨찾기)",
                "Alpha(즐겨찾기)",
                "제목:전체 앱",
                "Bravo",
                "Delta",
            ),
            rowLabels(adapter),
        )

        // Long-press the now-favorite Alpha row: it is removed again.
        val favoriteRow = adapter.getView(2, null, list) as LinearLayout
        assertEquals("즐겨찾기 해제", longClickLabelOf(favoriteRow))
        assertTrue(favoriteRow.performLongClick())
        assertFalse(activity.isFinishing)
        assertNull(shadowOf(activity).peekNextStartedActivity())
        assertEquals(
            "즐겨찾기에서 뺐어요",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast(),
        )
        saved = SettingsStore(context).load()
        assertEquals(listOf(flat(3)), saved.appShortcutComponents)
        assertEquals("https://example.com", saved.baseUrl)
        assertEquals(24, saved.marginDp)
        assertEquals(
            listOf(
                "제목:즐겨찾기",
                "Charlie(즐겨찾기)",
                "제목:전체 앱",
                "Alpha",
                "Bravo",
                "Delta",
            ),
            rowLabels(adapter),
        )
    }

    @Test
    fun pickerCheckboxIsMeasuredInsideRowEvenWithLongNames() {
        saveFavorites(listOf(flat(3)))
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, listOf(flat(3))),
        ).create().start().resume().get()
        val longFavorite = "매우 긴 이름의 즐겨찾기 앱입니다 ".repeat(3).trim()
        val longPlain = "매우 긴 이름의 일반 앱입니다 ".repeat(3).trim()
        picker.showApps(
            listOf(
                fakeItem(3, longFavorite),
                fakeItem(2, longPlain),
            ),
        )
        val adapter = adapterOf(picker)
        val list = picker.findViewById<ListView>(R.id.list_all_apps)
        // Favorite row (position 1) and plain row (position 3).
        for (position in listOf(1, 3)) {
            val row = adapter.getView(position, null, list) as LinearLayout
            row.layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            row.measure(
                View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            row.layout(0, 0, row.measuredWidth, row.measuredHeight)
            val checkBox = checkBoxOf(row)
            assertTrue(
                "checkbox width must be > 0 at position $position",
                checkBox.width > 0,
            )
            assertTrue(checkBox.left >= 0)
            assertTrue(
                "checkbox must sit inside the row at position $position",
                checkBox.right <= row.width,
            )
        }
    }

    @Test
    fun pickerLabelsStayAlignedWhenSelectionHasDuplicates() {
        // The duplicate Charlie entry must not shift Delta's label onto
        // the duplicate's name.
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(
                context,
                listOf(flat(3), flat(3), flat(1)),
                listOf("Charlie", "중복 이름", "Delta"),
            ),
        ).create().start().resume().get()
        doneButton(picker).performClick()
        val result = shadowOf(picker).resultIntent
        assertEquals(
            listOf(flat(3), flat(1)),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
        assertEquals(
            listOf("Charlie", "Delta"),
            result.getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_LABELS),
        )
    }

    @Test
    fun recycledCheckedPickerRowDoesNotPolluteSelection() {
        saveFavorites(emptyList())
        val picker = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, emptyList()),
        ).create().start().resume().get()
        picker.showApps(unsortedItems())
        tapLabel(picker, "Alpha")
        val adapter = adapterOf(picker)
        val list = picker.findViewById<ListView>(R.id.list_all_apps)
        // Positions in plain label order: Alpha 0, Bravo 1, Charlie 2, Delta 3.
        val alphaRow = adapter.getView(0, null, list) as LinearLayout
        assertTrue(checkBoxOf(alphaRow).isChecked)

        // Recycle Alpha's checked row view for the unchecked Bravo row:
        // the checkbox and the label must show Bravo, unchecked.
        val bravoRow = adapter.getView(1, alphaRow, list) as LinearLayout
        assertSame(alphaRow, bravoRow)
        assertEquals("Bravo", labelText(bravoRow, favorite = false))
        assertEquals("Bravo", bravoRow.contentDescription)
        assertFalse(checkBoxOf(bravoRow).isChecked)

        // Tapping the recycled row toggles Bravo only; Alpha stays checked.
        bravoRow.performClick()
        assertTrue(checkBoxOf(bravoRow).isChecked)
        doneButton(picker).performClick()
        assertEquals(
            listOf(flat(2), flat(4)),
            shadowOf(picker).resultIntent
                .getStringArrayListExtra(AllAppsActivity.EXTRA_RESULT_COMPONENTS),
        )
    }

    @Test
    fun recycledNormalRowsRetargetLongPressAndItsAccessibilityName() {
        saveFavorites(listOf(flat(3), flat(1)))
        val activity = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume().get()
        activity.showApps(unsortedItems())
        val adapter = adapterOf(activity)
        val list = activity.findViewById<ListView>(R.id.list_all_apps)
        // Rows: header, Charlie(fav), Delta(fav), header, Alpha, Bravo.
        val charlieRow = adapter.getView(1, null, list) as LinearLayout
        assertEquals("즐겨찾기 해제", longClickLabelOf(charlieRow))

        // Recycled into Delta's favorite row: same view, Delta's target
        // and still the 해제 action name.
        val deltaRow = adapter.getView(2, charlieRow, list) as LinearLayout
        assertSame(charlieRow, deltaRow)
        assertEquals("Delta", labelText(deltaRow, favorite = true))
        assertEquals("즐겨찾기 해제", longClickLabelOf(deltaRow))
        assertTrue(deltaRow.performLongClick())
        // Delta was removed, Charlie was not touched.
        assertEquals(listOf(flat(3)), SettingsStore(context).load().appShortcutComponents)

        // Rows now: header, Charlie(fav), header, Alpha, Bravo, Delta.
        // Recycle Alpha's plain row into Bravo's: the long-press must
        // add Bravo (with the 추가 name), not Alpha.
        val alphaRow = adapter.getView(3, null, list) as LinearLayout
        assertEquals("즐겨찾기 추가", longClickLabelOf(alphaRow))
        val bravoRow = adapter.getView(4, alphaRow, list) as LinearLayout
        assertSame(alphaRow, bravoRow)
        assertEquals("Bravo", labelText(bravoRow, favorite = false))
        assertEquals("즐겨찾기 추가", longClickLabelOf(bravoRow))
        assertTrue(bravoRow.performLongClick())
        assertEquals(
            listOf(flat(3), flat(4)),
            SettingsStore(context).load().appShortcutComponents,
        )
    }

    private fun longClickLabelOf(row: View): String? {
        val action = row.createAccessibilityNodeInfo().actionList.firstOrNull {
            it.id == android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK
        }
        return action?.label?.toString()
    }
}
