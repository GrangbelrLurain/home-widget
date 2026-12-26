package com.deletehorizon.homewidget.ui

import android.app.Activity
import android.content.ComponentName
import android.os.Build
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
        if (intent?.action == WidgetIntents.ACTION_LAUNCH_APP_SHORTCUT &&
            component != null &&
            SettingsStore(this).load().appShortcutComponents.any { saved ->
                ComponentName.unflattenFromString(saved) == component
            }
        ) {
            runCatching { startActivity(WidgetIntents.appIntent(component)) }
        }
        // No transition animation for this invisible hop.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        finish()
    }

    companion object {
        const val EXTRA_COMPONENT = "app_shortcut_component"
    }
}
