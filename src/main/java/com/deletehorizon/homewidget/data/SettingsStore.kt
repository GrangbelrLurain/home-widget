package com.deletehorizon.homewidget.data

import android.content.Context
import com.deletehorizon.homewidget.pure.Placement
import com.deletehorizon.homewidget.pure.TextAlignmentSetting
import com.deletehorizon.homewidget.pure.TextSizeSetting
import com.deletehorizon.homewidget.pure.WidgetPrefs

class SettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(): WidgetPrefs {
        migrateOldDefaultMarginOnce()
        val ids = prefs.getStringSet(KEY_CALENDAR_IDS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
        return WidgetPrefs(
            baseUrl = prefs.getString(KEY_BASE_URL, WidgetPrefs.DEFAULT_BASE_URL) ?: WidgetPrefs.DEFAULT_BASE_URL,
            showDateWeather = prefs.getBoolean(KEY_SHOW_DATE, true),
            showSchedule = prefs.getBoolean(KEY_SHOW_SCHEDULE, true),
            showAppShortcuts = prefs.getBoolean(KEY_SHOW_APP_SHORTCUTS, true),
            appShortcutComponents = prefs.getString(KEY_APP_SHORTCUTS, "")
                ?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
            placement = enumOf(Placement.CENTER_EMPTY, prefs.getString(KEY_PLACEMENT, null)),
            alignment = enumOf(TextAlignmentSetting.LEFT, prefs.getString(KEY_ALIGNMENT, null)),
            textSize = enumOf(TextSizeSetting.NORMAL, prefs.getString(KEY_TEXT_SIZE, null)),
            marginDp = prefs.getInt(KEY_MARGIN, 20),
            latitude = prefs.getFloat(KEY_LAT, 37.5665f).toDouble(),
            longitude = prefs.getFloat(KEY_LON, 126.9780f).toDouble(),
            locationLabel = prefs.getString(KEY_LOCATION_LABEL, "서울") ?: "서울",
            selectedCalendarIds = ids,
            calendarsConfigured = prefs.getBoolean(KEY_CALENDARS_CONFIGURED, false),
            // Keys from removed features (show_agents, agent_tap_*) stay in the
            // file untouched and are simply no longer read; every other saved
            // value above is preserved across the update.
        )
    }

    fun save(prefsData: WidgetPrefs) {
        prefs.edit()
            .putString(KEY_BASE_URL, prefsData.baseUrl)
            .putBoolean(KEY_SHOW_DATE, prefsData.showDateWeather)
            .putBoolean(KEY_SHOW_SCHEDULE, prefsData.showSchedule)
            .putBoolean(KEY_SHOW_APP_SHORTCUTS, prefsData.showAppShortcuts)
            .putString(KEY_APP_SHORTCUTS, prefsData.appShortcutComponents.joinToString("\n"))
            .putString(KEY_PLACEMENT, prefsData.placement.name)
            .putString(KEY_ALIGNMENT, prefsData.alignment.name)
            .putString(KEY_TEXT_SIZE, prefsData.textSize.name)
            .putInt(KEY_MARGIN, prefsData.marginDp)
            .putFloat(KEY_LAT, prefsData.latitude.toFloat())
            .putFloat(KEY_LON, prefsData.longitude.toFloat())
            .putString(KEY_LOCATION_LABEL, prefsData.locationLabel)
            .putStringSet(KEY_CALENDAR_IDS, prefsData.selectedCalendarIds.map { it.toString() }.toSet())
            .putBoolean(KEY_CALENDARS_CONFIGURED, prefsData.calendarsConfigured)
            .apply()
    }

    /**
     * Writes only the app-shortcut key, leaving every other saved setting
     * untouched. Used when a favorite is added/removed outside the
     * settings screen (the all-apps long-press), so the rest of the
     * preferences cannot be clobbered by a stale in-memory copy.
     */
    fun saveAppShortcutComponents(components: List<String>) {
        prefs.edit()
            .putString(KEY_APP_SHORTCUTS, components.joinToString("\n"))
            .apply()
    }

    /** Alias of [saveAppShortcutComponents]. */
    fun setAppShortcutComponents(components: List<String>) =
        saveAppShortcutComponents(components)

    /**
     * Phones that saved settings before the margin default grew keep 12dp;
     * migrate that exact old default to 20dp exactly once. Any value the user
     * picks afterwards (including 12 again) is left untouched.
     */
    private fun migrateOldDefaultMarginOnce() {
        if (prefs.getBoolean(KEY_MARGIN_MIGRATED, false)) return
        val editor = prefs.edit().putBoolean(KEY_MARGIN_MIGRATED, true)
        if (prefs.getInt(KEY_MARGIN, -1) == 12) {
            editor.putInt(KEY_MARGIN, 20)
        }
        editor.apply()
    }

    private inline fun <reified T : Enum<T>> enumOf(default: T, name: String?): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    companion object {
        private const val FILE = "widget_settings"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_SHOW_DATE = "show_date_weather"
        private const val KEY_SHOW_SCHEDULE = "show_schedule"
        private const val KEY_SHOW_APP_SHORTCUTS = "show_app_shortcuts"
        private const val KEY_APP_SHORTCUTS = "app_shortcut_components"
        private const val KEY_PLACEMENT = "placement"
        private const val KEY_ALIGNMENT = "alignment"
        private const val KEY_TEXT_SIZE = "text_size"
        private const val KEY_MARGIN = "margin_dp"
        private const val KEY_MARGIN_MIGRATED = "margin_migrated_to_20"
        private const val KEY_LAT = "lat"
        private const val KEY_LON = "lon"
        private const val KEY_LOCATION_LABEL = "location_label"
        private const val KEY_CALENDAR_IDS = "calendar_ids"
        private const val KEY_CALENDARS_CONFIGURED = "calendars_configured"
    }
}
