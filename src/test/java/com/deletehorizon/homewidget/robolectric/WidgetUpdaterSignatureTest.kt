package com.deletehorizon.homewidget.robolectric

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.deletehorizon.homewidget.data.AppColumnStateStore
import com.deletehorizon.homewidget.widget.BootReceiver
import com.deletehorizon.homewidget.widget.HomeWidgetProvider
import com.deletehorizon.homewidget.widget.WidgetRenderer
import com.deletehorizon.homewidget.widget.WidgetUpdater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WidgetUpdaterSignatureTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val store get() = AppColumnStateStore(context)
    private val key = AppColumnStateStore.key(31, 360.0, 840.0)

    @Before
    fun setUp() {
        context.getSharedPreferences("widget_app_column_state", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val iconPx = (40 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        WidgetFixtures.seedFakeIcons(iconPx)
        runCatching {
            androidx.work.WorkManager.initialize(
                context,
                androidx.work.Configuration.Builder().build(),
            )
        }
        // Bind widget 31 at exactly 360x840 so its signature key is the one
        // the renderer computes for the reported size.
        val manager = AppWidgetManager.getInstance(context)
        shadowOf(manager).bindAppWidgetId(
            31,
            ComponentName(context.packageName, HomeWidgetProvider::class.java.name),
        )
        manager.updateAppWidgetOptions(
            31,
            android.os.Bundle().apply {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(android.util.SizeF(360f, 840f)),
                )
            },
        )
    }

    private fun model() = WidgetFixtures.withFakeShortcuts(WidgetFixtures.filledModel(marginDp = 20))

    @Test
    fun renderingAloneNeverPersistsSignatures() {
        WidgetRenderer.responsiveRemoteViews(context, model(), widgetId = 31)
        assertNull(store.lastSignature(key))
    }

    @Test
    fun successfulUpdateCommitsSignatures() {
        val manager = AppWidgetManager.getInstance(context)
        val rv = WidgetRenderer.responsiveRemoteViews(context, model(), widgetId = 31)
        assertNull("still uncommitted before the update is applied", store.lastSignature(key))
        WidgetUpdater.applyBuiltUpdate(context, 31, rv) { views ->
            manager.updateAppWidget(31, views)
        }
        assertNotNull(store.lastSignature(key))
    }

    @Test
    fun failedUpdateLeavesSignaturesUnpersisted() {
        val rv = WidgetRenderer.responsiveRemoteViews(context, model(), widgetId = 31)
        var threw = false
        try {
            WidgetUpdater.applyBuiltUpdate(context, 31, rv) {
                throw RuntimeException("simulated Binder failure")
            }
        } catch (_: RuntimeException) {
            threw = true
        }
        assertTrue(threw)
        assertNull(store.lastSignature(key))
        // A later successful apply of the same built views still commits.
        WidgetUpdater.applyBuiltUpdate(context, 31, rv) { }
        assertNotNull(store.lastSignature(key))
    }

    @Test
    fun bootAndPackageReplacedClearSignatures() {
        store.saveSignature(key, "sig")
        assertNotNull(store.lastSignature(key))
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(store.lastSignature(key))
        store.saveSignature(key, "sig")
        BootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertNull(store.lastSignature(key))
    }

    @Test
    fun hidingColumnOrRemovingAllAppsDeletesSignatureAfterSuccess() {
        val manager = AppWidgetManager.getInstance(context)
        WidgetUpdater.applyBuiltUpdate(
            context, 31, WidgetRenderer.responsiveRemoteViews(context, model(), widgetId = 31),
        ) { manager.updateAppWidget(31, it) }
        assertNotNull(store.lastSignature(key))
        // Toggle the column off: a successful update deletes the signature.
        val off = model().copy(prefs = model().prefs.copy(showAppShortcuts = false))
        WidgetUpdater.applyBuiltUpdate(
            context, 31, WidgetRenderer.responsiveRemoteViews(context, off, widgetId = 31),
        ) { manager.updateAppWidget(31, it) }
        assertNull(store.lastSignature(key))
        // Back on: signature is saved again.
        WidgetUpdater.applyBuiltUpdate(
            context, 31, WidgetRenderer.responsiveRemoteViews(context, model(), widgetId = 31),
        ) { manager.updateAppWidget(31, it) }
        assertNotNull(store.lastSignature(key))
        // Zero apps: signature deleted again.
        val none = model().copy(prefs = model().prefs.copy(appShortcutComponents = emptyList()))
        WidgetUpdater.applyBuiltUpdate(
            context, 31, WidgetRenderer.responsiveRemoteViews(context, none, widgetId = 31),
        ) { manager.updateAppWidget(31, it) }
        assertNull(store.lastSignature(key))
    }

    @Test
    fun oneWidgetFailureDoesNotBlockOthers() {
        val ran = mutableListOf<Int>()
        WidgetUpdater.runWidgetUpdates(intArrayOf(1, 2, 3)) { id ->
            ran += id
            if (id == 2) throw RuntimeException("simulated failure")
        }
        assertEquals(listOf(1, 2, 3), ran)
    }

    @Test
    fun commitDoesNotTouchOtherWidgets() {
        WidgetRenderer.responsiveRemoteViews(context, model(), widgetId = 31)
        WidgetRenderer.commitColumnSignatures(context, 32)
        assertNull(store.lastSignature(key))
        WidgetRenderer.commitColumnSignatures(context, 31)
        assertNotNull(store.lastSignature(key))
    }
}
