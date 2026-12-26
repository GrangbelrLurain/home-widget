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
 *
 * Every load first checks that the app is still installed and enabled, so a
 * deleted or disabled app disappears even if its icon was drawn before in
 * this process. The widget cache is keyed by package lastUpdateTime (an app
 * update therefore gets fresh icons) and bounded by both entry count
 * ([MAX_WIDGET_CACHE]) and total bytes ([MAX_WIDGET_CACHE_BYTES]) with LRU
 * eviction, so a long shortcut list stays cached across renders without
 * growing memory without bound; the all-apps screen loads through
 * [loadUncached] instead, so its many icons never enter the widget cache
 * and are released when that screen closes.
 */
object AppIcons {

    /**
     * Entry bound for the widget icon cache. The vertical app column can
     * hold far more than the old six shortcuts, and a 24-entry cache would
     * evict still-needed icons on every render with such a list.
     */
    const val MAX_WIDGET_CACHE = 160

    /** Byte bound kept alongside the entry bound so memory stays capped. */
    const val MAX_WIDGET_CACHE_BYTES = 8_000_000

    // Access-ordered LRU; evictLocked() enforces both bounds after each put.
    private val widgetCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            false
    }

    // Running byte total of widgetCache, maintained incrementally on put/evict.
    private var widgetCacheBytes: Long = 0

    @Synchronized
    private fun putCacheLocked(key: String, bitmap: Bitmap) {
        widgetCache.put(key, bitmap)?.let { widgetCacheBytes -= it.byteCount }
        widgetCacheBytes += bitmap.byteCount
        evictLocked()
    }

    @Synchronized
    private fun evictLocked() {
        while (widgetCache.isNotEmpty() &&
            (widgetCache.size > MAX_WIDGET_CACHE ||
                widgetCacheBytes > MAX_WIDGET_CACHE_BYTES)
        ) {
            val eldest = widgetCache.keys.first()
            widgetCache.remove(eldest)?.let { widgetCacheBytes -= it.byteCount }
        }
    }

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
     * True when [component] is currently installed and enabled. When it is
     * not, any cached widget icon for it is evicted as well.
     */
    @Synchronized
    private fun installedLastUpdateTime(context: Context, component: ComponentName): Long? {
        val pm = context.packageManager
        val lastUpdate = try {
            pm.getPackageInfo(component.packageName, 0).lastUpdateTime
        } catch (_: Exception) {
            evictLocked(component.flattenToString())
            return null
        }
        val enabled = try {
            pm.getActivityInfo(component, 0).enabled
        } catch (_: Exception) {
            evictLocked(component.flattenToString())
            return null
        }
        if (!enabled) {
            evictLocked(component.flattenToString())
            return null
        }
        return lastUpdate
    }

    private fun evictLocked(flatComponent: String) {
        val prefix = "$flatComponent@"
        widgetCache.keys.filter { it.startsWith(prefix) }.forEach { key ->
            widgetCache.remove(key)?.let { widgetCacheBytes -= it.byteCount }
        }
    }

    private fun cacheKey(component: ComponentName, lastUpdateTime: Long, sizePx: Int): String =
        component.flattenToString() + "@" + lastUpdateTime + "@" + sizePx

    private fun loadBitmap(context: Context, component: ComponentName, sizePx: Int): Bitmap? = try {
        val drawable = context.packageManager.getActivityIcon(component)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, sizePx, sizePx)
        drawable.draw(canvas)
        bitmap
    } catch (_: Exception) {
        null
    }

    /**
     * The app's icon scaled to [sizePx] x [sizePx] from the bounded widget
     * cache. Null when the app is missing, disabled, or its icon cannot be
     * loaded.
     */
    @Synchronized
    fun bitmap(context: Context, component: ComponentName, sizePx: Int): Bitmap? {
        val lastUpdate = installedLastUpdateTime(context, component) ?: return null
        val key = cacheKey(component, lastUpdate, sizePx)
        widgetCache[key]?.let { return it }
        val loaded = loadBitmap(context, component, sizePx) ?: return null
        putCacheLocked(key, loaded)
        return loaded
    }

    /** One resolved shortcut for a single widget render (see [resolveIcon]). */
    data class ResolvedIcon(
        val component: ComponentName,
        val label: String,
        /** Icon drawn once at the full column size; smaller sizes are scaled from this in memory. */
        val bitmap: Bitmap,
    )

    /**
     * Resolves one shortcut for one widget render: one small
     * getPackageInfo(pkg, 0) for lastUpdateTime plus one
     * getActivityInfo(component, 0) for enabled/label (never
     * GET_ACTIVITIES, which hauls every activity of large packages over
     * Binder). The icon is loaded (or cache-hit) at [iconPx] exactly
     * once; callers scale it in memory for smaller sizes.
     *
     * Only NameNotFoundException means "deleted": it evicts the cache
     * and returns null. Any other (transient) failure keeps the app
     * visible through its cached icon when one exists, and only hides
     * it for this render when nothing is cached.
     */
    @Synchronized
    fun resolveIcon(context: Context, component: ComponentName, iconPx: Int): ResolvedIcon? {
        val pm = context.packageManager
        val flat = component.flattenToString()
        fun cachedFallback(): ResolvedIcon? =
            cachedBitmapLocked(component, iconPx, null)
                ?.let { ResolvedIcon(component, fallbackLabel(component), it) }
        val lastUpdate: Long? = try {
            pm.getPackageInfo(component.packageName, 0).lastUpdateTime
        } catch (_: PackageManager.NameNotFoundException) {
            evictLocked(flat)
            return null
        } catch (_: Exception) {
            null
        }
        val activity = try {
            pm.getActivityInfo(component, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            evictLocked(flat)
            return null
        } catch (_: Exception) {
            null
        }
        if (activity == null) {
            return cachedFallback()
        }
        // isEnabled() covers both the activity and the whole application.
        if (!activity.isEnabled()) {
            evictLocked(flat)
            return null
        }
        val label = runCatching { activity.loadLabel(pm).toString() }
            .getOrDefault("").ifBlank { fallbackLabel(component) }
        val bitmap = cachedBitmapLocked(component, iconPx, lastUpdate) ?: run {
            val loaded = loadBitmap(context, component, iconPx) ?: return cachedFallback()
            // Cache under the known lastUpdateTime, or 0 when that query
            // failed transiently (a later exact key supersedes it).
            putCacheLocked(cacheKey(component, lastUpdate ?: 0L, iconPx), loaded)
            loaded
        }
        return ResolvedIcon(component, label, bitmap)
    }

    @Synchronized
    private fun cachedBitmapLocked(
        component: ComponentName,
        iconPx: Int,
        lastUpdateTime: Long?,
    ): Bitmap? {
        if (lastUpdateTime != null) {
            widgetCache[cacheKey(component, lastUpdateTime, iconPx)]?.let { return it }
        }
        val prefix = component.flattenToString() + "@"
        val suffix = "@$iconPx"
        return widgetCache.entries
            .firstOrNull { it.key.startsWith(prefix) && it.key.endsWith(suffix) }
            ?.value
    }

    /**
     * True when [component] is currently installed and enabled (the same
     * check [bitmap] performs before its cache). Used to resolve the
     * widget's shortcut list before any icon bitmaps are loaded.
     */
    @Synchronized
    fun isInstalledAndEnabled(context: Context, component: ComponentName): Boolean =
        installedLastUpdateTime(context, component) != null

    /**
     * Same installed/enabled checks and downscaling as [bitmap], but never
     * reads or writes the widget cache. Used by the all-apps screen, whose
     * icons are released when the screen closes.
     */
    fun loadUncached(context: Context, component: ComponentName, sizePx: Int): Bitmap? {
        installedLastUpdateTime(context, component) ?: return null
        return loadBitmap(context, component, sizePx)
    }

    /** Seeds the widget cache (screenshot/test fakes); production entries come from [bitmap]. */
    @Synchronized
    internal fun seed(component: String, sizePx: Int, bitmap: Bitmap, lastUpdateTime: Long) {
        putCacheLocked("$component@$lastUpdateTime@$sizePx", bitmap)
    }

    @Synchronized
    internal fun clearCache() {
        widgetCache.clear()
        widgetCacheBytes = 0
    }

    @Synchronized
    internal fun cacheSize(): Int = widgetCache.size
}
