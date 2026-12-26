package com.deletehorizon.homewidget.robolectric

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.provider.CalendarContract
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.pure.LayoutModel
import com.deletehorizon.homewidget.widget.WidgetIntents
import com.deletehorizon.homewidget.widget.WidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WidgetDetailTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun applyModel(
        model: com.deletehorizon.homewidget.widget.RenderModel,
        wDp: Int = 360,
        hDp: Int = 700,
    ): View {
        val spec = LayoutModel.specForSize(wDp.toDouble(), hDp.toDouble())
        val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
        val view = rv.apply(context, FrameLayout(context))
        val density = context.resources.displayMetrics.density
        view.measure(
            View.MeasureSpec.makeMeasureSpec((wDp * density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((hDp * density).toInt(), View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, (wDp * density).toInt(), (hDp * density).toInt())
        return view
    }

    @Test
    fun scheduleRowsOpenDetailSheetWithStableKeysOnly() {
        val model = WidgetFixtures.model()
        val rv = WidgetRenderer.buildRemoteViews(
            context, LayoutModel.specForSize(360.0, 700.0), model, widgetId = 7,
        )
        val intents = extractPendingIntents(rv).mapNotNull { savedIntentOf(it) }
        val detailIntents = intents.filter {
            it.component?.className?.endsWith("EventDetailActivity") == true &&
                it.data.toString().startsWith("homewidget://event-detail/")
        }
        assertTrue("detail intents missing: $intents", detailIntents.isNotEmpty())
        // Itinerary and device rows both open the sheet.
        assertTrue(detailIntents.any { it.data.toString().contains("itinerary") })
        assertTrue(detailIntents.any { it.data.toString().contains("device") })
        // No direct trip/device-calendar links any more.
        val datas = intents.mapNotNull { it.data?.toString() }
        assertTrue(datas.none { it == "https://home-lab.example.com/trips/t1/itinerary/it1" })
        assertTrue(datas.none { it.startsWith("content://com.android.calendar/events/") })
        // Extras carry only the stable key: never address/place/URL/map data.
        for (intent in detailIntents) {
            val extras = intent.extras
            val keys = extras?.keySet().orEmpty()
            assertTrue(
                "leaky extras keys=$keys intent=$intent",
                keys.none { key ->
                    val lower = key.lowercase()
                    lower.contains("address") || lower.contains("url") ||
                        lower.contains("place") || lower.contains("map")
                },
            )
            val values = keys.mapNotNull { extras?.get(it)?.toString() }
            assertTrue(
                "extra values leak data: $values",
                values.none { it.contains("home-lab") || it.contains("서울 호텔") || it.contains("회의실") },
            )
        }
        // Per-item data URIs keep PendingIntents from overwriting each other.
        assertEquals(detailIntents.size, detailIntents.map { it.dataString }.distinct().size)
    }

    @Test
    fun overflowOpensListMode() {
        val model = WidgetFixtures.filledModel(marginDp = 20)
        val rv = WidgetRenderer.buildRemoteViews(
            context, LayoutModel.specForSize(360.0, 500.0), model, widgetId = 7,
        )
        val intents = extractPendingIntents(rv).mapNotNull { savedIntentOf(it) }
        val listIntents = intents.filter {
            it.data.toString().startsWith("homewidget://schedule-list/")
        }
        assertTrue("list intent missing from $intents", listIntents.isNotEmpty())
        assertEquals(1, listIntents.size)
    }

    @Test
    fun dateTapInsertsEventWhenHandlerExists() {
        // No handler registered in this sandbox: no tap at all.
        val noHandler = applyModel(WidgetFixtures.model())
        assertFalse(noHandler.findViewById<View>(R.id.text_clock).hasOnClickListeners())

        // Register an insert handler, then the date line (and only its
        // intent timestamps) carries the prefilled range.
        val insertIntent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.calendar"
                name = "com.example.calendar.InsertActivity"
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(insertIntent, resolveInfo)
        val withHandler = applyModel(WidgetFixtures.model())
        assertTrue(withHandler.findViewById<View>(R.id.text_clock).hasOnClickListeners())

        val intent = WidgetIntents.addEventIntent(LocalDate.of(2026, 12, 23), WidgetFixtures.NOW)
        assertEquals(Intent.ACTION_INSERT, intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
        // NOW is 10:00 KST, so the insert starts at the next hour (11:00 KST).
        val begin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1L)
        val end = intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1L)
        assertEquals(
            WidgetFixtures.TODAY.atTime(11, 0).atZone(com.deletehorizon.homewidget.pure.KST)
                .toInstant().toEpochMilli(),
            begin,
        )
        assertEquals(begin + 3600_000L, end)
    }

    @Test
    fun refreshingShowsProgressInIconPlaceAndReapplyRestores() {
        val base = WidgetFixtures.model()
        val refreshing = base.copy(refreshStartedAt = WidgetFixtures.NOW)
        val view = applyModel(refreshing)
        assertEquals(View.GONE, view.findViewById<View>(R.id.button_refresh).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.progress_refresh).visibility)
        assertFalse(view.findViewById<View>(R.id.button_refresh).hasOnClickListeners())

        // Expired marker (>=30s old): icon and its tap are back.
        val expired = base.copy(refreshStartedAt = WidgetFixtures.NOW.minusSeconds(31))
        val expiredView = applyModel(expired)
        assertEquals(View.VISIBLE, expiredView.findViewById<View>(R.id.button_refresh).visibility)
        assertEquals(View.GONE, expiredView.findViewById<View>(R.id.progress_refresh).visibility)
        assertTrue(expiredView.findViewById<View>(R.id.button_refresh).hasOnClickListeners())

        // Reapplying a normal render onto the refreshing view restores the
        // icon, and reapplying refresh again brings the progress back.
        val spec = LayoutModel.specForSize(360.0, 700.0)
        WidgetRenderer.buildRemoteViews(context, spec, expired, widgetId = 7).reapply(context, view)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.button_refresh).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.progress_refresh).visibility)
        WidgetRenderer.buildRemoteViews(context, spec, refreshing, widgetId = 7).reapply(context, view)
        assertEquals(View.GONE, view.findViewById<View>(R.id.button_refresh).visibility)
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.progress_refresh).visibility)
    }

    private fun savedIntentOf(pending: PendingIntent): Intent? = runCatching {
        val shadow = shadowOf(pending)
        val method = shadow.javaClass.methods.firstOrNull { m ->
            m.name == "getSavedIntent" && m.parameterCount == 0
        } ?: shadow.javaClass.methods.firstOrNull { m -> m.name == "getSavedIntent" }
        when {
            method == null -> null
            method.parameterCount == 0 -> method.invoke(shadow) as? Intent
            else -> method.invoke(null, pending) as? Intent
        }
    }.getOrNull()

    private fun extractPendingIntents(rv: RemoteViews): List<PendingIntent> {
        val out = mutableListOf<PendingIntent>()
        val actionsField = runCatching {
            var cls: Class<*>? = rv.javaClass
            var found: java.lang.reflect.Field? = null
            while (cls != null && found == null) {
                found = cls.declaredFields.firstOrNull { it.name == "mActions" }
                cls = cls.superclass
            }
            found?.apply { isAccessible = true }
        }.getOrNull() ?: throw AssertionError("RemoteViews.mActions not found")
        @Suppress("UNCHECKED_CAST")
        val actions = (actionsField!!.get(rv) as? List<*>) ?: return out
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        fun collect(value: Any?, depth: Int) {
            if (value == null || depth > 4) return
            if (value is PendingIntent) {
                out += value
                return
            }
            if (value is String || value is Number || value is Boolean || value.javaClass.isEnum) return
            if (!visited.add(value)) return
            var cls: Class<*>? = value.javaClass
            while (cls != null && cls != Any::class.java) {
                for (field in cls.declaredFields) {
                    try {
                        field.isAccessible = true
                        collect(field.get(value), depth + 1)
                    } catch (_: Exception) {
                        // skip inaccessible/android-internal fields
                    }
                }
                cls = cls.superclass
            }
        }
        for (action in actions) collect(action, 0)
        return out.distinct()
    }
}
