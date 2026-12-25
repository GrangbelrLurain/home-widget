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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
