package com.deletehorizon.homewidget.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import com.deletehorizon.homewidget.pure.AppChoice
import com.deletehorizon.homewidget.pure.AppShortcutLogic

/**
 * Installed-app enumeration and downscaled icon loading for the shortcut
 * column, the settings picker and the all-apps screen.
 *
 * Apps come only from the manifest-declared MAIN/LAUNCHER queries intent.
 * The list and selections never leave the device and are never logged.
 * Icons are converted once to the display size and cached, so every
 * responsive RemoteViews entry shares the same Bitmap instance per app.
 * A deleted, disabled or unreadable app yields null here and is skipped at
 * render time; it is never removed from the saved selection automatically.
 */
object AppIcons {

    private val cache = mutableMapOf<String, Bitmap>()

    /** All launchable apps with labels, sorted by label. Call off the main thread. */
    fun resolveLaunchableApps(context: Context): List<AppChoice> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(intent, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val byComponent = LinkedHashMap<String, AppChoice>()
        for (info in resolved) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            if (pkg.isEmpty()) continue
            val component = ComponentName(pkg, activityInfo.name)
            val key = component.flattenToString()
            if (key in byComponent) continue
            val label = info.loadLabel(pm).toString().ifBlank { pkg }
            byComponent[key] = AppChoice(key, label)
        }
        return AppShortcutLogic.sortedByLabel(byComponent.values.toList())
    }

    /** Display label for a saved component, falling back to its class name. */
    fun labelFor(context: Context, component: ComponentName): String {
        val pm = context.packageManager
        return try {
            val info = pm.getActivityInfo(component, 0)
            info.loadLabel(pm).toString().ifBlank { fallbackLabel(component) }
        } catch (_: Exception) {
            fallbackLabel(component)
        }
    }

    private fun fallbackLabel(component: ComponentName): String =
        component.className.substringAfterLast('.').ifBlank { component.packageName }

    /**
     * The app's icon scaled to [sizePx] x [sizePx], shared from the cache.
     * Null when the app is missing, disabled, or its icon cannot be loaded.
     */
    @Synchronized
    fun bitmap(context: Context, component: ComponentName, sizePx: Int): Bitmap? {
        val key = component.flattenToString() + "@" + sizePx
        cache[key]?.let { return it }
        val loaded = try {
            val pm = context.packageManager
            val info = pm.getActivityInfo(component, 0)
            if (!info.enabled) {
                null
            } else {
                val drawable = pm.getActivityIcon(component)
                val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, sizePx, sizePx)
                drawable.draw(canvas)
                bitmap
            }
        } catch (_: Exception) {
            null
        }
        if (loaded != null) cache[key] = loaded
        return loaded
    }

    /** Seeds the cache (screenshot/test fakes); production entries come from [bitmap]. */
    @Synchronized
    internal fun seed(component: String, sizePx: Int, bitmap: Bitmap) {
        cache[component + "@" + sizePx] = bitmap
    }

    @Synchronized
    internal fun clearCache() {
        cache.clear()
    }
}
