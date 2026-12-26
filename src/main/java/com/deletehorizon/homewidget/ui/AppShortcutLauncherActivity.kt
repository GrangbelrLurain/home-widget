package com.deletehorizon.homewidget.ui

import android.app.Activity
import android.content.ComponentName
import android.os.Bundle
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.widget.WidgetIntents

/**
 * Invisible trampoline for app-column taps.
 *
 * Collection items cannot carry one PendingIntent per app reliably, so the
 * column ListView uses a single mutable template PendingIntent plus a
 * per-item fill-in intent naming the tapped app. This activity (Theme.
 * NoDisplay, own taskAffinity, noHistory, excludeFromRecents, not exported)
 * receives the merged intent, verifies the named component is one of the
 * user's saved shortcuts, launches it, and finishes immediately in
 * onCreate — it never becomes visible and the settings screen is never
 * brought forward. An unregistered or malformed component launches
 * nothing. A plain Activity (not AppCompat) is used so the NoDisplay
 * theme needs no appcompat handling.
 */
class AppShortcutLauncherActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val flat = intent?.getStringExtra(EXTRA_COMPONENT)
        val component = flat?.let { ComponentName.unflattenFromString(it) }
        if (component != null &&
            SettingsStore(this).load().appShortcutComponents.any { saved ->
                ComponentName.unflattenFromString(saved) == component
            }
        ) {
            runCatching { startActivity(WidgetIntents.appIntent(component)) }
        }
        finish()
    }

    companion object {
        const val EXTRA_COMPONENT = "app_shortcut_component"
        const val EXTRA_LABEL = "app_shortcut_label"
    }
}
