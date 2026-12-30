package com.deletehorizon.homewidget.robolectric

import android.content.Context
import android.widget.EditText
import android.widget.RadioButton
import android.widget.TextView
import androidx.work.Configuration
import androidx.work.WorkManager
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.Placement
import com.deletehorizon.homewidget.pure.UrlPolicy
import com.deletehorizon.homewidget.ui.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class SettingsActivityTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("secure_token", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("widget_cache", Context.MODE_PRIVATE).edit().clear().commit()
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    private fun launch(): SettingsActivity =
        Robolectric.buildActivity(SettingsActivity::class.java).create().start().resume().get()

    private fun shortcutRowLabels(activity: SettingsActivity): List<String> {
        val list = activity.findViewById<android.view.ViewGroup>(R.id.app_shortcut_list)
        return (0 until list.childCount).map { row ->
            (list.getChildAt(row) as android.view.ViewGroup)
                .getChildAt(1).let { (it as TextView).text.toString() }
        }
    }

    /** Opens the picker from settings and delivers an OK result with [components]/[labels]. */
    private fun deliverPickerResult(
        activity: SettingsActivity,
        components: List<String>,
        labels: List<String>,
    ) {
        activity.findViewById<android.widget.Button>(R.id.button_app_add).performClick()
        val started = shadowOf(activity).nextStartedActivityForResult
        val data = android.content.Intent().apply {
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_COMPONENTS,
                ArrayList(components),
            )
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_LABELS,
                ArrayList(labels),
            )
        }
        shadowOf(activity).receiveResult(started.intent, android.app.Activity.RESULT_OK, data)
    }

    @Test
    fun freshSettingsShowEmptyBaseUrlWithExampleHint() {
        val activity = launch()
        val input = activity.findViewById<EditText>(R.id.input_base_url)
        assertEquals("", input.text.toString())
        assertEquals("https://home-lab.example.com", input.hint.toString())
    }

    @Test
    fun connectionTestGuidesEmptyAndNonHttpsAddresses() {
        val activity = launch()
        val input = activity.findViewById<EditText>(R.id.input_base_url)
        val result = activity.findViewById<TextView>(R.id.text_test_result)

        input.setText("")
        activity.findViewById<android.widget.Button>(R.id.button_test).performClick()
        assertEquals(UrlPolicy.EMPTY_BASE_URL_MESSAGE, result.text.toString())

        input.setText("http://home-lab.example.com")
        activity.findViewById<android.widget.Button>(R.id.button_test).performClick()
        assertEquals(UrlPolicy.INVALID_BASE_URL_MESSAGE, result.text.toString())
    }

    @Test
    fun saveWithTokenButEmptyAddressIsBlockedWithGuidance() {
        val activity = launch()
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<EditText>(R.id.input_token).setText("hwr_example")
        activity.findViewById<RadioButton>(R.id.radio_placement_bottom).performClick()

        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()

        assertEquals(
            UrlPolicy.EMPTY_BASE_URL_WITH_TOKEN_MESSAGE,
            activity.findViewById<TextView>(R.id.text_saved_result).text.toString(),
        )
        // Nothing was saved: placement change must not leak through.
        assertEquals(Placement.CENTER_EMPTY, SettingsStore(context).load().placement)
    }

    @Test
    fun saveWithEmptyAddressAndTokenSavesOtherSettings() {
        val activity = launch()
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<EditText>(R.id.input_token).setText("")
        activity.findViewById<RadioButton>(R.id.radio_placement_bottom).performClick()

        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()

        assertEquals(
            "저장됨",
            activity.findViewById<TextView>(R.id.text_saved_result).text.toString(),
        )
        val saved = SettingsStore(context).load()
        assertEquals("", saved.baseUrl)
        assertEquals(Placement.BOTTOM, saved.placement)
    }

    @Test
    fun shortcutToggleSavesAndKeepsSelectedComponents() {
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val activity = launch()
        val check = activity.findViewById<android.widget.CheckBox>(R.id.check_app_shortcuts)
        assertEquals(true, check.isChecked)
        check.isChecked = false
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()
        val saved = SettingsStore(context).load()
        assertEquals(false, saved.showAppShortcuts)
        assertEquals(WidgetFixtures.FAKE_SHORTCUTS.take(2), saved.appShortcutComponents)
    }

    // Changed for multi-select: the picker returns the whole selection
    // as lists, which replace the pending shortcuts; the button reads
    // "앱 여러 개 고르기".
    @Test
    fun pickerAddReturnsSelectionPreservesInputsAndSurvivesRecreate() {
        WidgetFixtures.seedFakeIcons(40)
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        val baseUrl = activity.findViewById<EditText>(R.id.input_base_url)
        baseUrl.setText("https://example.com")
        val addButton = activity.findViewById<android.widget.Button>(R.id.button_app_add)
        assertEquals("앱 여러 개 고르기", addButton.text.toString())
        addButton.performClick()
        val started = shadowOf(activity).nextStartedActivityForResult
        assertEquals(
            com.deletehorizon.homewidget.ui.AllAppsActivity::class.java.name,
            started.intent.component?.className,
        )
        assertEquals(true, started.intent.getBooleanExtra(
            com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_PICKER_MODE, false,
        ))
        val data = android.content.Intent().apply {
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_COMPONENTS,
                ArrayList(WidgetFixtures.FAKE_SHORTCUTS.take(2)),
            )
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_LABELS,
                ArrayList(listOf("가짜 지도", "가짜 메일")),
            )
        }
        shadowOf(activity).receiveResult(started.intent, android.app.Activity.RESULT_OK, data)
        // Unsaved input typed before picking is still there, and both
        // picked apps are listed.
        assertEquals("https://example.com", baseUrl.text.toString())
        val list = activity.findViewById<android.view.ViewGroup>(R.id.app_shortcut_list)
        assertEquals(2, list.childCount)
        // Receiving the same result again does not duplicate anything.
        shadowOf(activity).receiveResult(started.intent, android.app.Activity.RESULT_OK, data)
        assertEquals(2, list.childCount)
        // Rotation/process recreation keeps the unsaved selection.
        controller.recreate()
        val recreated = controller.get()
        val recreatedList = recreated.findViewById<android.view.ViewGroup>(R.id.app_shortcut_list)
        assertEquals(2, recreatedList.childCount)
    }

    @Test
    fun pickerResultReplacesPendingSelectionWholesaleAndCancelKeepsIt() {
        WidgetFixtures.seedFakeIcons(40)
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val activity = launch()
        val list = activity.findViewById<android.view.ViewGroup>(R.id.app_shortcut_list)
        assertEquals(2, list.childCount)
        val addButton = activity.findViewById<android.widget.Button>(R.id.button_app_add)

        // A picker result replaces the pending selection wholesale --
        // it does not append to it.
        addButton.performClick()
        val started = shadowOf(activity).nextStartedActivityForResult
        val data = android.content.Intent().apply {
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_COMPONENTS,
                ArrayList(listOf(WidgetFixtures.FAKE_SHORTCUTS[5])),
            )
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_LABELS,
                ArrayList(listOf("가짜 사진")),
            )
        }
        shadowOf(activity).receiveResult(started.intent, android.app.Activity.RESULT_OK, data)
        assertEquals(1, list.childCount)

        // Back (RESULT_CANCELED) changes nothing, even with data attached.
        addButton.performClick()
        val restarted = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(
            restarted.intent,
            android.app.Activity.RESULT_CANCELED,
            data,
        )
        assertEquals(1, list.childCount)
        // And nothing was saved to the store along the way.
        assertEquals(
            WidgetFixtures.FAKE_SHORTCUTS.take(2),
            SettingsStore(context).load().appShortcutComponents,
        )
    }

    @Test
    fun pickerResultWithDuplicateComponentsIsDeduplicatedKeepingFirst() {
        val activity = launch()
        deliverPickerResult(
            activity,
            listOf(
                WidgetFixtures.FAKE_SHORTCUTS[0],
                WidgetFixtures.FAKE_SHORTCUTS[0],
                WidgetFixtures.FAKE_SHORTCUTS[1],
            ),
            listOf("가짜 지도", "중복 이름", "가짜 메일"),
        )
        assertEquals(listOf("가짜 지도", "가짜 메일"), shortcutRowLabels(activity))
    }

    @Test
    fun externalChangesMergeOnResumeKeepingUnsavedScreenEdits() {
        WidgetFixtures.seedFakeIcons(40)
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        assertEquals(listOf("가짜 지도", "가짜 메일"), shortcutRowLabels(activity))
        // Unsaved screen edit: a third app picked in the picker.
        deliverPickerResult(
            activity,
            WidgetFixtures.FAKE_SHORTCUTS.take(3),
            WidgetFixtures.FAKE_LABELS.take(3),
        )
        assertEquals(
            listOf("가짜 지도", "가짜 메일", "가짜 시계"),
            shortcutRowLabels(activity),
        )
        // Outside (all-apps long-press): 메일 removed, 사진 added.
        SettingsStore(context).saveAppShortcutComponents(
            listOf(WidgetFixtures.FAKE_SHORTCUTS[0], WidgetFixtures.FAKE_SHORTCUTS[5]),
        )
        controller.pause().resume()
        // External removal drops out, external addition appends, the
        // unsaved screen addition stays.
        assertEquals(
            listOf("가짜 지도", "가짜 시계", "가짜 사진"),
            shortcutRowLabels(activity),
        )
        // Resuming alone does not save anything.
        assertEquals(
            listOf(WidgetFixtures.FAKE_SHORTCUTS[0], WidgetFixtures.FAKE_SHORTCUTS[5]),
            SettingsStore(context).load().appShortcutComponents,
        )
        // Saving from settings now persists the merged list.
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()
        assertEquals(
            listOf(
                WidgetFixtures.FAKE_SHORTCUTS[0],
                WidgetFixtures.FAKE_SHORTCUTS[2],
                WidgetFixtures.FAKE_SHORTCUTS[5],
            ),
            SettingsStore(context).load().appShortcutComponents,
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun externalChangesAdoptStoredOrderWhenScreenUntouched() {
        WidgetFixtures.seedFakeIcons(40)
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        // Stored reordered outside: the untouched screen adopts it.
        SettingsStore(context).saveAppShortcutComponents(
            listOf(WidgetFixtures.FAKE_SHORTCUTS[1], WidgetFixtures.FAKE_SHORTCUTS[0]),
        )
        controller.pause().resume()
        assertEquals(listOf("가짜 메일", "가짜 지도"), shortcutRowLabels(activity))
        // And a later external removal is adopted the same way.
        SettingsStore(context).saveAppShortcutComponents(
            listOf(WidgetFixtures.FAKE_SHORTCUTS[1]),
        )
        controller.pause().resume()
        assertEquals(listOf("가짜 메일"), shortcutRowLabels(activity))
        controller.pause().stop().destroy()
    }

    @Test
    fun externalChangesMergeAcrossRecreationWithPreservedBaseline() {
        WidgetFixtures.seedFakeIcons(40)
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        deliverPickerResult(
            controller.get(),
            WidgetFixtures.FAKE_SHORTCUTS.take(3),
            WidgetFixtures.FAKE_LABELS.take(3),
        )
        // Outside while the screen is away: 메일 out, 사진 in.
        SettingsStore(context).saveAppShortcutComponents(
            listOf(WidgetFixtures.FAKE_SHORTCUTS[0], WidgetFixtures.FAKE_SHORTCUTS[5]),
        )
        controller.recreate()
        assertEquals(
            listOf("가짜 지도", "가짜 시계", "가짜 사진"),
            shortcutRowLabels(controller.get()),
        )
        // The baseline advanced at recreation, so a further external
        // removal of 사진 now drops it (a stale baseline would keep it).
        SettingsStore(context).saveAppShortcutComponents(
            listOf(WidgetFixtures.FAKE_SHORTCUTS[0]),
        )
        controller.pause().resume()
        assertEquals(
            listOf("가짜 지도", "가짜 시계"),
            shortcutRowLabels(controller.get()),
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun saveMergesExternalChangesMadeWhileScreenWasResumed() {
        WidgetFixtures.seedFakeIcons(40)
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val activity = launch()
        deliverPickerResult(
            activity,
            WidgetFixtures.FAKE_SHORTCUTS.take(3),
            WidgetFixtures.FAKE_LABELS.take(3),
        )
        // Outside change after the last resume: 사진 appended in store.
        SettingsStore(context).saveAppShortcutComponents(
            WidgetFixtures.FAKE_SHORTCUTS.take(2) + WidgetFixtures.FAKE_SHORTCUTS[5],
        )
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()
        // The save must not revert the outside addition.
        assertEquals(
            WidgetFixtures.FAKE_SHORTCUTS.take(3) + WidgetFixtures.FAKE_SHORTCUTS[5],
            SettingsStore(context).load().appShortcutComponents,
        )
    }

    private fun removeShortcutRow(activity: SettingsActivity, index: Int) {
        val list = activity.findViewById<android.view.ViewGroup>(R.id.app_shortcut_list)
        // Rows: icon, label, up, down, remove.
        (list.getChildAt(index) as android.view.ViewGroup).getChildAt(4).performClick()
    }

    private fun saveSettings(activity: SettingsActivity) {
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()
    }

    private fun savedShortcuts(): List<String> =
        SettingsStore(context).load().appShortcutComponents

    @Test
    fun baselineAdvancesOnSaveSoRemovingSavedAppStaysRemoved() {
        // (A) [A,B] -> add C -> save -> remove C -> save: result [A,B].
        WidgetFixtures.seedFakeIcons(40)
        val a = WidgetFixtures.FAKE_SHORTCUTS[0]
        val b = WidgetFixtures.FAKE_SHORTCUTS[1]
        val c = WidgetFixtures.FAKE_SHORTCUTS[2]
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(appShortcutComponents = listOf(a, b)),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        deliverPickerResult(activity, listOf(a, b, c), WidgetFixtures.FAKE_LABELS.take(3))
        saveSettings(activity)
        assertEquals(listOf(a, b, c), savedShortcuts())

        removeShortcutRow(activity, 2)
        assertEquals(listOf("가짜 지도", "가짜 메일"), shortcutRowLabels(activity))
        saveSettings(activity)
        assertEquals(listOf(a, b), savedShortcuts())
        controller.pause().stop().destroy()
    }

    @Test
    fun baselineAdvancesOnSaveSoPickerReaddedAppSurvivesResume() {
        // (B) [A,B] -> remove B -> save -> picker re-adds B -> onResume.
        WidgetFixtures.seedFakeIcons(40)
        val a = WidgetFixtures.FAKE_SHORTCUTS[0]
        val b = WidgetFixtures.FAKE_SHORTCUTS[1]
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(appShortcutComponents = listOf(a, b)),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        removeShortcutRow(activity, 1)
        saveSettings(activity)
        assertEquals(listOf(a), savedShortcuts())

        deliverPickerResult(activity, listOf(a, b), WidgetFixtures.FAKE_LABELS.take(2))
        controller.pause().resume()
        assertEquals(listOf("가짜 지도", "가짜 메일"), shortcutRowLabels(activity))
        controller.pause().stop().destroy()
    }

    @Test
    fun baselineAdvancesOnSaveSoExternalRemovalAfterSaveIsAdopted() {
        // (C) [A,B] -> add C -> save -> external remove C -> onResume.
        WidgetFixtures.seedFakeIcons(40)
        val a = WidgetFixtures.FAKE_SHORTCUTS[0]
        val b = WidgetFixtures.FAKE_SHORTCUTS[1]
        val c = WidgetFixtures.FAKE_SHORTCUTS[2]
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(appShortcutComponents = listOf(a, b)),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        deliverPickerResult(activity, listOf(a, b, c), WidgetFixtures.FAKE_LABELS.take(3))
        saveSettings(activity)
        assertEquals(listOf(a, b, c), savedShortcuts())

        SettingsStore(context).saveAppShortcutComponents(listOf(a, b))
        controller.pause().resume()
        assertEquals(listOf("가짜 지도", "가짜 메일"), shortcutRowLabels(activity))
        saveSettings(activity)
        assertEquals(listOf(a, b), savedShortcuts())
        controller.pause().stop().destroy()
    }

    @Test
    fun baselineAdvancesOnSaveAcrossRecreation() {
        // (D) (A) with recreation after the first save: same result.
        WidgetFixtures.seedFakeIcons(40)
        val a = WidgetFixtures.FAKE_SHORTCUTS[0]
        val b = WidgetFixtures.FAKE_SHORTCUTS[1]
        val c = WidgetFixtures.FAKE_SHORTCUTS[2]
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(appShortcutComponents = listOf(a, b)),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        deliverPickerResult(
            controller.get(),
            listOf(a, b, c),
            WidgetFixtures.FAKE_LABELS.take(3),
        )
        saveSettings(controller.get())
        assertEquals(listOf(a, b, c), savedShortcuts())

        // Remove C, then recreate: the restored screen must still show
        // [A,B] (with a stale baseline the recreate-resume merge would
        // resurrect C from the store).
        removeShortcutRow(controller.get(), 2)
        controller.recreate()
        val recreated = controller.get()
        assertEquals(
            listOf("가짜 지도", "가짜 메일"),
            shortcutRowLabels(recreated),
        )
        saveSettings(recreated)
        assertEquals(listOf(a, b), savedShortcuts())
        controller.pause().stop().destroy()
    }

    private fun allTexts(root: android.view.View): List<String> {
        val out = mutableListOf<String>()
        fun walk(v: android.view.View) {
            (v as? TextView)?.text?.toString()?.let { out += it }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        return out
    }

    @Test
    fun seventhAppCanBeAddedMovedAndRemoved() {
        WidgetFixtures.seedFakeIcons(7, 40)
        SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(
                appShortcutComponents = WidgetFixtures.fakeShortcuts(6),
            ),
        )
        val activity = launch()
        // The unlimited hint is shown.
        assertTrue(
            allTexts(activity.findViewById(android.R.id.content)).any {
                it == "자주 쓰는 앱을 원하는 만큼 추가할 수 있습니다. " +
                    "위젯 오른쪽에 순서대로 표시되고 위아래로 밀어 볼 수 있습니다."
            },
        )
        val addButton = activity.findViewById<android.widget.Button>(R.id.button_app_add)
        assertEquals(true, addButton.isEnabled)
        addButton.performClick()
        val started = shadowOf(activity).nextStartedActivityForResult
        assertNotNull("picker must open past six apps", started)
        // The picker returns all seven in order (multi-select result).
        val data = android.content.Intent().apply {
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_COMPONENTS,
                ArrayList(WidgetFixtures.fakeShortcuts(7)),
            )
            putStringArrayListExtra(
                com.deletehorizon.homewidget.ui.AllAppsActivity.EXTRA_RESULT_LABELS,
                ArrayList((1..6).map { "앱$it" } + "일곱 번째 앱"),
            )
        }
        shadowOf(activity).receiveResult(started.intent, android.app.Activity.RESULT_OK, data)
        val list = activity.findViewById<android.view.ViewGroup>(R.id.app_shortcut_list)
        assertEquals(7, list.childCount)
        assertEquals(true, addButton.isEnabled)
        // Rows: icon, label, up, down, remove. Move first row down, then
        // remove the (new) first row: order changes and deletion work.
        fun rowLabel(row: Int): String =
            (list.getChildAt(row) as android.view.ViewGroup)
                .getChildAt(1).let { (it as TextView).text.toString() }
        val firstLabel = rowLabel(0)
        (list.getChildAt(0) as android.view.ViewGroup).getChildAt(3).performClick()
        assertEquals(false, rowLabel(0) == firstLabel)
        assertEquals(7, list.childCount)
        (list.getChildAt(0) as android.view.ViewGroup).getChildAt(4).performClick()
        assertEquals(6, list.childCount)
        // Saving keeps the remaining seven-then-six selection intact.
        activity.findViewById<EditText>(R.id.input_base_url).setText("")
        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()
        assertEquals(6, SettingsStore(context).load().appShortcutComponents.size)
    }

    @Test
    fun unreadableStoredTokenShowsGuidanceAndEmptyFieldSaveKeepsCiphertext() {
        // A ciphertext is stored but cannot be decrypted (unreadable now).
        val tokenPrefs = context.getSharedPreferences("secure_token", Context.MODE_PRIVATE)
        tokenPrefs.edit().putString("token_ciphertext", "not-a-real-ciphertext").commit()

        val activity = launch()
        assertEquals(
            "저장된 토큰을 읽지 못했어요. 다시 시도해도 같으면 토큰을 다시 입력해 주세요.",
            activity.findViewById<TextView>(R.id.text_token_state).text.toString(),
        )

        // Saving other settings with an empty token field must not clear it.
        activity.findViewById<EditText>(R.id.input_base_url).setText("https://example.com")
        activity.findViewById<EditText>(R.id.input_token).setText("")
        activity.findViewById<RadioButton>(R.id.radio_placement_bottom).performClick()
        activity.findViewById<android.widget.Button>(R.id.button_save).performClick()

        assertEquals(
            "not-a-real-ciphertext",
            tokenPrefs.getString("token_ciphertext", null),
        )
        assertEquals(Placement.BOTTOM, SettingsStore(context).load().placement)
    }
}
