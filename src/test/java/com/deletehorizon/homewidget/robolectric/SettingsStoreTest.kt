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
    fun freshInstallDefaultsToMargin20() {
        context.getSharedPreferences("widget_settings", Context.MODE_PRIVATE)
            .edit().clear().commit()
        assertEquals(20, SettingsStore(context).load().marginDp)
    }
}
