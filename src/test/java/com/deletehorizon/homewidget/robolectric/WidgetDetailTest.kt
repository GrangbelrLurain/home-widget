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
import com.deletehorizon.homewidget.work.WorkScheduler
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

    private fun slotView(root: View, slot: Int): View =
        root.findViewById<View>(
            context.resources.getIdentifier("row_schedule_$slot", "id", context.packageName),
        )

    private fun newResolveInfo() = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = "com.example.calendar"
            name = "com.example.calendar.InsertActivity"
        }
    }

    @Test
    fun mainDateOpensCalendarAndDayHeadersInsertPerDate() {
        // No insert handler registered: the main date line still opens the
        // calendar (1.5.0 behaviour), but the day headers have no tap.
        val noHandlerRv = WidgetRenderer.buildRemoteViews(
            context, LayoutModel.specForSize(360.0, 700.0), WidgetFixtures.model(), widgetId = 7,
        )
        val noHandlerIntents = extractPendingIntents(noHandlerRv).mapNotNull { savedIntentOf(it) }
        assertTrue(
            "calendar time intent missing: ${noHandlerIntents.map { it.data }}",
            noHandlerIntents.any { it.data.toString().startsWith("content://com.android.calendar/time/") },
        )
        assertTrue(
            "insert intents must be absent without a handler",
            noHandlerIntents.none { it.action == Intent.ACTION_INSERT },
        )
        val noHandlerView = applyModel(WidgetFixtures.model())
        assertTrue(noHandlerView.findViewById<View>(R.id.text_clock).hasOnClickListeners())
        assertFalse(slotView(noHandlerView, 1).hasOnClickListeners())

        // Register insert handlers per date, then each day header carries
        // an insert intent for its own date (distinct data URIs, so their
        // PendingIntents cannot be mixed up by extras alone).
        for (date in listOf(
            WidgetFixtures.TODAY,
            WidgetFixtures.TODAY.plusDays(1),
            WidgetFixtures.TODAY.plusDays(3),
        )) {
            shadowOf(context.packageManager).addResolveInfoForIntent(
                WidgetIntents.addEventIntent(date, WidgetFixtures.NOW),
                newResolveInfo(),
            )
        }
        val rv = WidgetRenderer.buildRemoteViews(
            context, LayoutModel.specForSize(360.0, 700.0), WidgetFixtures.model(), widgetId = 7,
        )
        val intents = extractPendingIntents(rv).mapNotNull { savedIntentOf(it) }
        val inserts = intents.filter { it.action == Intent.ACTION_INSERT }
        assertEquals("insert intents: $inserts", 3, inserts.size)
        // Data stays the exact standard events URI for every date; dates
        // are distinguished by the intent identifier (part of
        // PendingIntent identity), not by extras or the URI.
        assertTrue(inserts.all { it.data == CalendarContract.Events.CONTENT_URI })
        assertEquals(3, inserts.map { it.identifier }.distinct().size)
        fun beginFor(date: LocalDate): Long {
            val intent = inserts.firstOrNull { it.identifier == "insert-$date" }
                ?: error("no insert intent for $date in ${inserts.map { it.identifier }}")
            assertEquals("vnd.android.cursor.dir/event", intent.type)
            val begin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1L)
            val end = intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1L)
            assertEquals(begin + 3600_000L, end)
            return begin
        }
        // Today (NOW is 10:00 KST): next hour. Other days: 09:00.
        assertEquals(
            WidgetFixtures.TODAY.atTime(11, 0).atZone(com.deletehorizon.homewidget.pure.KST)
                .toInstant().toEpochMilli(),
            beginFor(WidgetFixtures.TODAY),
        )
        assertEquals(
            WidgetFixtures.TODAY.plusDays(1).atTime(9, 0)
                .atZone(com.deletehorizon.homewidget.pure.KST).toInstant().toEpochMilli(),
            beginFor(WidgetFixtures.TODAY.plusDays(1)),
        )
        assertEquals(
            WidgetFixtures.TODAY.plusDays(3).atTime(9, 0)
                .atZone(com.deletehorizon.homewidget.pure.KST).toInstant().toEpochMilli(),
            beginFor(WidgetFixtures.TODAY.plusDays(3)),
        )

        val view = applyModel(WidgetFixtures.model())
        assertTrue(slotView(view, 1).hasOnClickListeners()) // 오늘 header
        assertTrue(slotView(view, 5).hasOnClickListeners()) // tomorrow header
        assertTrue(slotView(view, 8).hasOnClickListeners()) // +3 days header
    }

    @Test
    fun refreshingKeepsRefreshTapAndReapplyRestores() {
        val base = WidgetFixtures.model()
        fun refreshButton(root: View) = root.findViewById<android.widget.ImageView>(R.id.button_refresh)

        // While refreshing, the same button stays visible and tappable in
        // the same spot (the provider dedupes the tap), showing the
        // progress arc and describing itself as refreshing.
        val refreshing = base.copy(refreshStartedAt = WidgetFixtures.NOW)
        val view = applyModel(refreshing)
        assertEquals(View.VISIBLE, refreshButton(view).visibility)
        assertTrue(refreshButton(view).hasOnClickListeners())
        assertEquals("새로고침 중", refreshButton(view).contentDescription)
        val refreshingDrawable = refreshButton(view).drawable

        // Expired marker (>=30s old): the plain refresh icon is back.
        val expired = base.copy(refreshStartedAt = WidgetFixtures.NOW.minusSeconds(31))
        val expiredView = applyModel(expired)
        assertEquals(View.VISIBLE, refreshButton(expiredView).visibility)
        assertTrue(refreshButton(expiredView).hasOnClickListeners())
        assertEquals("새로고침", refreshButton(expiredView).contentDescription)
        assertTrue(
            "expired drawable must differ from the progress arc",
            refreshButton(expiredView).drawable?.constantState != refreshingDrawable?.constantState,
        )

        // Reapplying a normal render onto the refreshing view restores the
        // icon, and reapplying refresh again brings the progress arc back.
        val spec = LayoutModel.specForSize(360.0, 700.0)
        WidgetRenderer.buildRemoteViews(context, spec, expired, widgetId = 7).reapply(context, view)
        assertEquals(View.VISIBLE, refreshButton(view).visibility)
        assertTrue(refreshButton(view).hasOnClickListeners())
        assertEquals("새로고침", refreshButton(view).contentDescription)
        assertTrue(
            refreshButton(view).drawable?.constantState != refreshingDrawable?.constantState,
        )
        WidgetRenderer.buildRemoteViews(context, spec, refreshing, widgetId = 7).reapply(context, view)
        assertEquals(View.VISIBLE, refreshButton(view).visibility)
        assertTrue(refreshButton(view).hasOnClickListeners())
        assertEquals("새로고침 중", refreshButton(view).contentDescription)
        assertEquals(
            refreshingDrawable?.constantState,
            refreshButton(view).drawable?.constantState,
        )
    }

    @Test
    fun manifestDeclaresInsertAndCalendarQueries() {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".")
        var manifest: java.io.File? = null
        while (dir != null && manifest == null) {
            val candidate = java.io.File(dir, "src/main/AndroidManifest.xml")
            if (candidate.isFile) manifest = candidate
            dir = dir.parentFile
        }
        assertTrue("manifest not found", manifest != null)
        val text = manifest!!.readText()
        // INSERT handler visibility for resolveActivity on device.
        assertTrue(text.contains("android.intent.action.INSERT"))
        assertTrue(text.contains("vnd.android.cursor.dir/event"))
        // calendarIntent VIEW + launch-package fallbacks visibility.
        assertTrue(text.contains("com.android.calendar"))
        assertTrue(text.contains("com.google.android.calendar"))
        assertTrue(text.contains("com.samsung.android.calendar"))
    }

    @Test
    fun manualRefreshSchedulesExpiryAlarmAndDedupesSecondTap() {
        runCatching {
            androidx.work.WorkManager.initialize(
                context, androidx.work.Configuration.Builder().build(),
            )
        }
        val cache = com.deletehorizon.homewidget.data.CacheStore(context)
        cache.refreshStartedAt = null
        cache.refreshRunId = null
        val alarmManager = context.getSystemService(android.app.AlarmManager::class.java)
        val alarmShadow = shadowOf(alarmManager)
        alarmShadow.scheduledAlarms.clear()

        val before = java.time.Instant.now()
        val provider = com.deletehorizon.homewidget.widget.HomeWidgetProvider()
        provider.onReceive(context, WidgetIntents.refreshIntent(context, 7))
        val after = java.time.Instant.now()

        val startedAt = cache.refreshStartedAt
        assertTrue("marker must be set, was $startedAt", startedAt != null)
        assertTrue(
            "marker ${startedAt} outside [$before,$after]",
            // Stored at millisecond precision, so allow 1ms truncation.
            !startedAt!!.isBefore(before.minusMillis(1)) && !startedAt.isAfter(after),
        )
        val expiryAlarms = alarmShadow.scheduledAlarms.filter {
            savedIntentOf(it.operation)?.action == WidgetIntents.ACTION_REFRESH_EXPIRY
        }
        assertEquals("expiry alarms=$expiryAlarms", 1, expiryAlarms.size)
        val trigger = java.time.Instant.ofEpochMilli(expiryAlarms.single().triggerAtMs)
        assertTrue(
            "expiry trigger $trigger not ~30s after start $startedAt",
            !trigger.isBefore(startedAt.plusSeconds(28)) && !trigger.isAfter(startedAt.plusSeconds(32)),
        )

        // A second tap while the marker is fresh changes nothing.
        provider.onReceive(context, WidgetIntents.refreshIntent(context, 7))
        assertEquals(startedAt, cache.refreshStartedAt)
    }

    @Test
    fun enqueueWithoutRunIdInheritsActiveManualRunId() {
        val cache = com.deletehorizon.homewidget.data.CacheStore(context)
        cache.saveRefreshMarker(java.time.Instant.now(), "manual-inherit")
        val now = cache.refreshStartedAt!!
        // Simulates onUpdate/onEnabled/settings calling enqueueImmediate
        // with no run id while a manual refresh is still pending: the
        // REPLACE run must inherit the manual run id, so the run that
        // actually executes is the marker owner and clears it when done
        // (instead of the marker lingering until the 30s expiry render).
        // (The worker-side clearing itself is covered by the owner tests
        // in RefreshWorkerTokenTest.)
        assertEquals("manual-inherit", WorkScheduler.effectiveRunId(context, null, now))
        assertEquals("manual-inherit", WorkScheduler.effectiveRunId(context, null, now.plusSeconds(29)))
        // An explicitly supplied run id always wins.
        assertEquals("explicit", WorkScheduler.effectiveRunId(context, "explicit", now))
    }

    @Test
    fun enqueueWithoutRunIdIgnoresExpiredMarker() {
        val cache = com.deletehorizon.homewidget.data.CacheStore(context)
        cache.saveRefreshMarker(java.time.Instant.now().minusSeconds(31), "manual-old")
        val oldStart = cache.refreshStartedAt!!
        // An expired marker is not inherited: a new ownerless run must
        // not become owner of a stale marker.
        assertEquals(null, WorkScheduler.effectiveRunId(context, null, oldStart.plusSeconds(31)))
        assertEquals(null, WorkScheduler.effectiveRunId(context, null, java.time.Instant.now()))
    }

    private fun savedIntentOf(pending: PendingIntent?): Intent? = runCatching {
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
