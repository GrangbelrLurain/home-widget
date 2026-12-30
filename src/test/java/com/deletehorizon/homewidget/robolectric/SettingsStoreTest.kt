package com.deletehorizon.homewidget.robolectric

import android.content.Context
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.WidgetPrefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class SettingsStoreTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun savedMargin12MigratesTo20OnceAndLaterChoiceIsKept() {
        val prefs = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        // Simulate a phone that saved settings in 1.0.2 with the old default 12.
        prefs.edit().putInt("margin_dp", 12).commit()

        val store = SettingsStore(context)
        assertEquals(20, store.load().marginDp)

        // A value the user chooses later is never migrated again.
        store.save(store.load().copy(marginDp = 12))
        assertEquals(12, store.load().marginDp)
        store.save(store.load().copy(marginDp = 24))
        assertEquals(24, store.load().marginDp)
    }

    @Test
    fun sixShortcutSelectionFrom17IsKeptVerbatimAndRoundTrips() {
        // A 1.7.x install saved six shortcuts newline-joined under
        // app_shortcut_components with the other keys alongside. The
        // unlimited column (1.8.0) must keep that selection and order.
        val prefs = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val six = WidgetFixtures.FAKE_SHORTCUTS
        prefs.edit()
            .putString("app_shortcut_components", six.joinToString("\n"))
            .putBoolean("show_app_shortcuts", true)
            .commit()
        val store = SettingsStore(context)
        assertEquals(six, store.load().appShortcutComponents)
        // Load/save round-trip (as every settings save does) keeps all six.
        store.save(store.load())
        assertEquals(six, store.load().appShortcutComponents)
        // And a seventh can now be appended without dropping any.
        val seven = six + "com.example.fakeapp7/com.example.fakeapp7.Activity7"
        store.save(store.load().copy(appShortcutComponents = seven))
        assertEquals(seven, store.load().appShortcutComponents)
    }

    @Test
    fun freshInstallDefaultsToEmptyBaseUrl() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        assertEquals("", WidgetPrefs.DEFAULT_BASE_URL)
        assertEquals("", SettingsStore(context).load().baseUrl)
    }

    @Test
    fun savedBaseUrlIsKeptAsStored() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val store = SettingsStore(context)
        store.save(store.load().copy(baseUrl = "https://home-lab.example.com"))
        assertEquals("https://home-lab.example.com", store.load().baseUrl)
        // An explicitly saved empty address (calendar-only use) stays empty.
        store.save(store.load().copy(baseUrl = ""))
        assertEquals("", store.load().baseUrl)
    }

    @Test
    fun settingsWrittenBy13ArePreservedWithShortcutDefaults() {
        // Exactly what 1.3.0 wrote, including its since-removed agents keys.
        val prefs = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        prefs.edit()
            .putString("base_url", "https://example.com")
            .putBoolean("show_date_weather", false)
            .putBoolean("show_schedule", true)
            .putBoolean("show_agents", false)
            .putString("placement", "BOTTOM")
            .putString("alignment", "RIGHT")
            .putString("text_size", "SMALL")
            .putInt("margin_dp", 16)
            .putBoolean("margin_migrated_to_20", true)
            .putFloat("lat", 35.1796f)
            .putFloat("lon", 129.0756f)
            .putString("location_label", "부산")
            .putStringSet("calendar_ids", setOf("7", "9"))
            .putBoolean("calendars_configured", true)
            .putString("agent_tap_type", "APP")
            .putString("agent_tap_value", "com.example.something")
            .commit()

        val loaded = SettingsStore(context).load()
        assertEquals("https://example.com", loaded.baseUrl)
        assertEquals(false, loaded.showDateWeather)
        assertEquals(true, loaded.showSchedule)
        assertEquals(com.deletehorizon.homewidget.pure.Placement.BOTTOM, loaded.placement)
        assertEquals(
            com.deletehorizon.homewidget.pure.TextAlignmentSetting.RIGHT,
            loaded.alignment,
        )
        assertEquals(com.deletehorizon.homewidget.pure.TextSizeSetting.SMALL, loaded.textSize)
        assertEquals(16, loaded.marginDp)
        assertEquals(35.1796, loaded.latitude, 0.001)
        assertEquals(129.0756, loaded.longitude, 0.001)
        assertEquals("부산", loaded.locationLabel)
        assertEquals(setOf(7L, 9L), loaded.selectedCalendarIds)
        assertEquals(true, loaded.calendarsConfigured)
        // New shortcut settings default on first load after the update.
        assertEquals(true, loaded.showAppShortcuts)
        assertEquals(emptyList<String>(), loaded.appShortcutComponents)
    }

    @Test
    fun shortcutSelectionRoundTripsInOrder() {
        val prefs = context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = SettingsStore(context)
        val components = listOf("com.example.b/.B", "com.example.a/.A")
        store.save(store.load().copy(appShortcutComponents = components, showAppShortcuts = false))
        val loaded = SettingsStore(context).load()
        assertEquals(components, loaded.appShortcutComponents)
        assertEquals(false, loaded.showAppShortcuts)
    }

    @Test
    fun saveAppShortcutComponentsWritesOnlyTheShortcutKey() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val store = SettingsStore(context)
        val configured = store.load().copy(
            baseUrl = "https://example.com",
            showDateWeather = false,
            marginDp = 24,
            locationLabel = "부산",
            appShortcutComponents = listOf("com.example.b/.B"),
        )
        store.save(configured)

        store.saveAppShortcutComponents(listOf("com.example.a/.A", "com.example.b/.B"))

        val loaded = store.load()
        assertEquals(
            listOf("com.example.a/.A", "com.example.b/.B"),
            loaded.appShortcutComponents,
        )
        // Every other setting is exactly as configured before.
        assertEquals(configured.copy(appShortcutComponents = loaded.appShortcutComponents), loaded)
    }

    @Test
    fun freshInstallDefaultsToMargin20() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        assertEquals(20, SettingsStore(context).load().marginDp)
    }
}
