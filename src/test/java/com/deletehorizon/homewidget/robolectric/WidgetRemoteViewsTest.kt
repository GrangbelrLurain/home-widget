package com.deletehorizon.homewidget.robolectric

import android.app.PendingIntent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import android.content.ContentProvider
import android.content.Intent
import android.content.OperationApplicationException
import android.database.Cursor
import android.net.Uri
import android.provider.CalendarContract
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.CalendarInfo
import com.deletehorizon.homewidget.data.CalendarReadResult
import com.deletehorizon.homewidget.data.DeviceCalendarReader
import com.deletehorizon.homewidget.pure.DeviceEventRaw
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.KST
import com.deletehorizon.homewidget.pure.LayoutKind
import com.deletehorizon.homewidget.pure.LayoutModel
import com.deletehorizon.homewidget.pure.LayoutSpec
import com.deletehorizon.homewidget.pure.Placement
import com.deletehorizon.homewidget.pure.TextSizeSetting
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.widget.BootReceiver
import com.deletehorizon.homewidget.widget.HomeWidgetProvider
import com.deletehorizon.homewidget.widget.WidgetIntents
import com.deletehorizon.homewidget.widget.WidgetRenderer
import com.deletehorizon.homewidget.work.WorkScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WidgetRemoteViewsTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private data class Size(val kind: LayoutKind, val wDp: Int, val hDp: Int)

    private val sizes = listOf(
        Size(LayoutKind.COMPACT, 180, 110),
        Size(LayoutKind.COVER, 380, 420),
        Size(LayoutKind.TALL, 400, 820),
        Size(LayoutKind.UNFOLDED, 740, 800),
    )


    private fun isShadowDuplicate(v: View): Boolean =
        runCatching { context.resources.getResourceEntryName(v.id) }
            .getOrDefault("").endsWith("_shadow")

    private fun applySpec(
        spec: LayoutSpec,
        wDp: Int,
        hDp: Int,
        placement: Placement = Placement.CENTER_EMPTY,
        fontScale: Float = 1f,
        textSize: TextSizeSetting = TextSizeSetting.NORMAL,
        modelOverride: com.deletehorizon.homewidget.widget.RenderModel? = null,
    ): View {
        val dm = context.resources.displayMetrics
        val savedScaled = dm.scaledDensity
        dm.scaledDensity = dm.density * fontScale
        try {
            val model = modelOverride ?: WidgetFixtures.model(placement = placement, textSize = textSize)
            val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
            val view = rv.apply(context, FrameLayout(context))
            val wPx = (wDp * dm.density).toInt()
            val hPx = (hDp * dm.density).toInt()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, wPx, hPx)
            return view
        } finally {
            dm.scaledDensity = savedScaled
        }
    }

    private fun applyAt(kind: LayoutKind, wDp: Int, hDp: Int, placement: Placement = Placement.CENTER_EMPTY): View =
        applySpec(LayoutModel.specFor(kind), wDp, hDp, placement)

    private fun allViews(root: View): List<View> {
        val out = mutableListOf<View>()
        fun walk(v: View) {
            out += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    @Test
    fun everyBackgroundIsTransparentAtAllSizes() {
        for (s in sizes) {
            val view = applyAt(s.kind, s.wDp, s.hDp)
            for (v in allViews(view)) {
                val bg = v.background ?: continue
                val alpha = try {
                    bg.alpha
                } catch (_: Exception) {
                    0
                }
                assertTrue("size=${s.kind} view=$v bg alpha=$alpha", alpha == 0)
            }
        }
        // Every responsive entry at exactly its (minimum) key size.
        for (entry in LayoutModel.entries) {
            val view = applySpec(
                LayoutModel.specForSize(entry.widthDp, entry.heightDp),
                entry.widthDp.toInt(), entry.heightDp.toInt(),
            )
            for (v in allViews(view)) {
                val bg = v.background ?: continue
                val alpha = try { bg.alpha } catch (_: Exception) { 0 }
                assertTrue("entry=$entry view=$v bg alpha=$alpha", alpha == 0)
            }
        }
    }

    private fun absRect(root: View, v: View): android.graphics.Rect {
        var x = v.left
        var y = v.top
        var p = v.parent as? View
        while (p != null && p !== root) {
            x += p.left
            y += p.top
            p = p.parent as? View
        }
        return android.graphics.Rect(x, y, x + v.width, y + v.height)
    }

    /** Every responsive entry rendered at exactly its key size, at font scale 1.0 and 1.3 with large text. */
    @Test
    fun everyEntryFitsAtItsKeySize() {
        for (entry in LayoutModel.entries) {
            for ((fontScale, textSize) in listOf(
                1f to TextSizeSetting.NORMAL,
                1.3f to TextSizeSetting.LARGE,
            )) {
                val view = applySpec(
                    LayoutModel.specForSize(entry.widthDp, entry.heightDp),
                    entry.widthDp.toInt(), entry.heightDp.toInt(),
                    fontScale = fontScale, textSize = textSize,
                )
                assertNothingClippedOrOverlapping(view, "entry=$entry fontScale=$fontScale")
            }
        }
        // Realistic widget sizes picked by the largest-fitting rule, rendered at the real size.
        for ((w, h) in listOf(340 to 400, 360 to 700, 411 to 880, 620 to 500, 750 to 700, 840 to 760)) {
            val entry = LayoutModel.entryForSize(w.toDouble(), h.toDouble())
            val view = applySpec(LayoutModel.specForSize(entry.widthDp, entry.heightDp), w, h)
            assertNothingClippedOrOverlapping(view, "realistic=${w}x${h} entry=$entry")
        }
    }

    private fun assertNothingClippedOrOverlapping(view: View, label: String) {
        val leaves = allViews(view).filter { v ->
            v.visibility == View.VISIBLE && !isShadowDuplicate(v) && (v is TextView || v.javaClass.simpleName.contains("Image"))
        }
        val rects = leaves.map { it to absRect(view, it) }
        for ((v, r) in rects) {
            val name = runCatching { context.resources.getResourceEntryName(v.id) }
                .getOrDefault(v.javaClass.simpleName)
            assertTrue(
                "$label clipped $name l=${r.left} t=${r.top} r=${r.right} b=${r.bottom} w=${view.width} h=${view.height}",
                r.left >= 0 && r.top >= 0 && r.right <= view.width && r.bottom <= view.height,
            )
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val (a, ra) = rects[i]
                val (b, rb) = rects[j]
                val overlapX = minOf(ra.right, rb.right) - maxOf(ra.left, rb.left)
                val overlapY = minOf(ra.bottom, rb.bottom) - maxOf(ra.top, rb.top)
                assertTrue("$label overlapping ids=${a.id},${b.id} rects=$ra,$rb", overlapX <= 0 || overlapY <= 0)
            }
        }
    }

    @Test
    fun nothingOverlapsOrClipsAtAllSizes() {
        for (s in sizes) {
            val view = applyAt(s.kind, s.wDp, s.hDp)
            // Leaf views only: containers legitimately contain their children.
            val leaves = allViews(view).filter { v ->
                v.visibility == View.VISIBLE && !isShadowDuplicate(v) && (v is TextView || v.javaClass.simpleName.contains("Image"))
            }
            val rects = leaves.map { it to absRect(view, it) }
            for ((v, r) in rects) {
                val name = runCatching { context.resources.getResourceEntryName(v.id) }
                    .getOrDefault(v.javaClass.simpleName)
                assertTrue(
                    "size=${s.kind} clipped $name l=${r.left} t=${r.top} r=${r.right} b=${r.bottom} w=${view.width} h=${view.height}",
                    r.left >= 0 && r.top >= 0 && r.right <= view.width && r.bottom <= view.height,
                )
            }
            for (i in rects.indices) {
                for (j in i + 1 until rects.size) {
                    val (a, ra) = rects[i]
                    val (b, rb) = rects[j]
                    val overlapX = minOf(ra.right, rb.right) - maxOf(ra.left, rb.left)
                    val overlapY = minOf(ra.bottom, rb.bottom) - maxOf(ra.top, rb.top)
                    assertTrue(
                        "size=${s.kind} overlapping ids=${a.id},${b.id} rects=$ra,$rb",
                        overlapX <= 0 || overlapY <= 0,
                    )
                }
            }
        }
    }

    @Test
    fun keyTextsExistInCoverLayout() {
        // Realistic cover size (360x700 picks the 300x650 tall entry).
        val view = applySpec(LayoutModel.specForSize(300.0, 650.0), 360, 700)
        val texts = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
            .map { it.text.toString() }
        // Date only (no clock time), weather one line with place, attribution link.
        assertTrue(texts.any { it.trim() == "12월 23일 수요일" })
        assertTrue(texts.none { it.contains("오전 10:00") })
        assertTrue(texts.any { it.contains("12° 비 · 서울") })
        assertTrue(texts.any { it.trim() == "최고 15° 최저 8° · 미세 보통 · 초미세 보통" })
        assertEquals(1, texts.count { it.trim() == "Open-Meteo" })
        assertTrue(texts.none { it.contains("미세먼지") })
        // Grouped schedule fills the height: at 700dp every fixture item fits,
        // so there is no overflow line (previously capped at 3 items + 외 2개).
        assertTrue(texts.any { it.trim() == "오늘" })
        assertTrue(texts.any { it.trim() == "내일" })
        assertTrue(texts.any { it.contains("진행 중") && it.contains("팀 회의") })
        assertTrue(texts.any { it.contains("호텔 체크인") })
        assertTrue(texts.any { it.trim() == "15:00" })
        assertTrue(texts.any { it.contains("박물관 관람") })
        assertTrue(texts.any { it.contains("자유 일정") })
        assertTrue(texts.none { Regex("외 \\d+개").matches(it.trim()) })
        // Agents: two healthy lines, used share and the real report time.
        assertTrue(texts.any { it.contains("집사 작업 중") && it.contains("사서 대기") })
        assertTrue(texts.any { it.contains("Claude 16% 사용") && it.contains("09:55 갱신") })
        assertTrue(texts.none { it.contains("오래됨") })
        assertTrue(texts.none { it.contains("⚠") })
        assertTrue(texts.none { it.contains("분 전") })
        assertTrue(texts.none { it.contains("작업자 0") })
        // The subscribed iCal copy must have been deduped away.
        assertTrue(texts.none { it.contains("구독") })
    }

    private fun visibleScheduleTitles(view: View): List<String> =
        allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
            .map { it.text.toString() }
            .filter { it.contains("채움 일정") || it.contains("진행 회의") || it.contains("아침 마감 확인") }

    private fun overflowCount(view: View): Int? {
        val texts = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
            .map { it.text.toString().trim() }
        val match = texts.firstOrNull { Regex("외 \\d+개").matches(it) } ?: return null
        return match.removePrefix("외 ").removeSuffix("개").toInt()
    }

    @Test
    fun scheduleFillsHeightAtRealisticSizesWithoutClippingOrOverlap() {
        for ((w, h) in listOf(360 to 300, 360 to 500, 360 to 700, 360 to 840, 750 to 700)) {
            val view = applySpec(
                LayoutModel.specForSize(w.toDouble(), h.toDouble()),
                w, h,
                modelOverride = WidgetFixtures.filledModel(marginDp = 20),
            )
            assertNothingClippedOrOverlapping(view, "fill=${w}x${h}")
        }
        // Taller widgets show more of the 21 events; the bottom agents line is
        // never clipped or overlapped by the schedule.
        fun shownAt(h: Int): Pair<Int, Int?> {
            val view = applySpec(
                LayoutModel.specForSize(360.0, h.toDouble()),
                360, h,
                modelOverride = WidgetFixtures.filledModel(marginDp = 20),
            )
            val usage = view.findViewById<TextView>(R.id.text_usage_1)
            assertEquals("h=$h usage visible", View.VISIBLE, usage.visibility)
            val usageRect = absRect(view, usage)
            assertTrue("h=$h usage clipped $usageRect", usageRect.bottom <= view.height)
            return visibleScheduleTitles(view).size to overflowCount(view)
        }
        val (at300, overflow300) = shownAt(300)
        val (at500, _) = shownAt(500)
        val (at840, overflow840) = shownAt(840)
        assertTrue("300dp shows $at300", at300 in 1..6)
        assertTrue("500dp shows $at500 > 300dp $at300", at500 > at300)
        assertTrue("840dp shows $at840", at840 >= 18)
        // 20 unfinished events in total (one finished, dropped first at 300dp):
        // shown unfinished titles + the exact overflow count = 20.
        assertTrue("overflow at 300dp expected", overflow300 != null)
        assertEquals(20, at300 + overflow300!!)
        assertEquals(null, overflow840)
    }

    @Test
    fun scheduleFillRespectsAgentsOffAndLargeText() {
        // Agents off frees its lines for more schedule rows at the same height.
        val base = WidgetFixtures.filledModel(marginDp = 20)
        val withAgents = applySpec(
            LayoutModel.specForSize(360.0, 500.0), 360, 500, modelOverride = base,
        )
        val withoutAgents = applySpec(
            LayoutModel.specForSize(360.0, 500.0), 360, 500,
            modelOverride = base.copy(
                prefs = base.prefs.copy(showAgents = false),
            ),
        )
        assertNothingClippedOrOverlapping(withAgents, "fill-agents-on 360x500")
        assertNothingClippedOrOverlapping(withoutAgents, "fill-agents-off 360x500")
        assertTrue(
            "agents off shows more: on=${visibleScheduleTitles(withAgents).size} " +
                "off=${visibleScheduleTitles(withoutAgents).size}",
            visibleScheduleTitles(withoutAgents).size > visibleScheduleTitles(withAgents).size,
        )
        // Large widget text setting + system font scale 1.3 must still fit.
        val large = base.copy(prefs = base.prefs.copy(textSize = TextSizeSetting.LARGE))
        val view = applySpec(
            LayoutModel.specForSize(360.0, 700.0), 360, 700,
            fontScale = 1.3f, modelOverride = large,
        )
        assertNothingClippedOrOverlapping(view, "fill-large-font 360x700")
    }

    private fun measureAt(view: View, wDp: Int, hDp: Int) {
        val dm = context.resources.displayMetrics
        val wPx = (wDp * dm.density).toInt()
        val hPx = (hDp * dm.density).toInt()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, wPx, hPx)
    }

    private fun idByName(name: String): Int =
        context.resources.getIdentifier(name, "id", context.packageName)

    /**
     * Compares the parts of a reapplied view that must match a freshly applied
     * one: every schedule slot's visibility, texts, text colors and click
     * presence, plus the schedule-empty line, weather detail line (and its
     * shadow) and banner.
     */
    private fun assertSameStateAfterReapply(label: String, fresh: View, reapplied: View) {
        for (i in 1..LayoutModel.MAX_SCHEDULE_SLOTS) {
            val freshSlot = fresh.findViewById<View>(idByName("row_schedule_$i")) ?: continue
            val reaSlot = reapplied.findViewById<View>(idByName("row_schedule_$i")) ?: continue
            assertEquals("$label slot$i visibility", freshSlot.visibility, reaSlot.visibility)
            assertEquals(
                "$label slot$i click",
                freshSlot.hasOnClickListeners(), reaSlot.hasOnClickListeners(),
            )
            if (freshSlot.visibility == View.VISIBLE) {
                fun textView(root: View, name: String): TextView? =
                    root.findViewById<View>(idByName(name)) as? TextView
                // Compare each sub-view only while it is visible in the fresh
                // view (gone sub-views may keep stale text invisibly).
                for (name in listOf(
                    "text_schedule_time_$i", "text_schedule_$i", "text_schedule_${i}_header",
                )) {
                    val freshSub = textView(fresh, name) ?: continue
                    val reaSub = textView(reapplied, name) ?: continue
                    assertEquals(
                        "$label slot$i $name visibility",
                        freshSub.visibility, reaSub.visibility,
                    )
                    if (freshSub.visibility == View.VISIBLE) {
                        assertEquals(
                            "$label slot$i $name text",
                            freshSub.text.toString(), reaSub.text.toString(),
                        )
                        assertEquals(
                            "$label slot$i $name color",
                            freshSub.currentTextColor, reaSub.currentTextColor,
                        )
                    }
                }
            }
        }
        val freshEmpty = fresh.findViewById<TextView>(R.id.text_schedule_empty)
        val reaEmpty = reapplied.findViewById<TextView>(R.id.text_schedule_empty)
        assertEquals("$label empty visibility", freshEmpty.visibility, reaEmpty.visibility)
        if (freshEmpty.visibility == View.VISIBLE) {
            assertEquals("$label empty text", freshEmpty.text.toString(), reaEmpty.text.toString())
        }
        for (id in listOf(R.id.text_weather_detail, R.id.text_weather_detail_shadow)) {
            assertEquals(
                "$label detail id=$id visibility",
                fresh.findViewById<View>(id).visibility,
                reapplied.findViewById<View>(id).visibility,
            )
        }
        val freshDetail = fresh.findViewById<TextView>(R.id.text_weather_detail)
        if (freshDetail.visibility == View.VISIBLE) {
            assertEquals(
                "$label detail text",
                freshDetail.text.toString(),
                reapplied.findViewById<TextView>(R.id.text_weather_detail).text.toString(),
            )
        }
        val freshBanner = fresh.findViewById<TextView>(R.id.text_banner)
        val reaBanner = reapplied.findViewById<TextView>(R.id.text_banner)
        assertEquals("$label banner visibility", freshBanner.visibility, reaBanner.visibility)
        assertEquals(
            "$label banner click",
            freshBanner.hasOnClickListeners(), reaBanner.hasOnClickListeners(),
        )
        if (freshBanner.visibility == View.VISIBLE) {
            assertEquals("$label banner text", freshBanner.text.toString(), reaBanner.text.toString())
        }
    }

    @Test
    fun reapplySameViewMatchesFreshApplyAcrossScheduleChanges() {
        // Same layout (COVER at 360x500) throughout, as in launcher reapply.
        val spec = LayoutModel.specForSize(360.0, 500.0)
        val base = WidgetFixtures.filledModel(marginDp = 20)
        val oneDayEvents = (0..10).map { i ->
            val start = WidgetFixtures.TODAY.atTime(7, 0).plusMinutes(i * 45L)
                .atZone(KST).toInstant()
            DeviceEventRaw(
                300L + i, "하루 일정 %02d".format(i + 1), start, start.plusSeconds(1800),
                false, 7, null, 1, 1, null,
            )
        }
        val model21 = base
        val model11 = base.copy(deviceEvents = oneDayEvents)
        val model2 = base.copy(deviceEvents = WidgetFixtures.manyEvents().take(2))
        val model0 = base.copy(deviceEvents = emptyList())
        val noDetailWeather = base.dashboard?.weather?.copy(
            todayMinC = null, todayMaxC = null, pm10Grade = null, pm25Grade = null,
        )
        val modelNoDetail = base.copy(
            dashboard = base.dashboard?.copy(weather = noDetailWeather),
        )
        val modelUnauthorized = base.copy(status = FetchStatus.UNAUTHORIZED)

        val view = applySpec(spec, 360, 500, modelOverride = model21)
        val steps = listOf(
            "21->11 (overflow slot becomes a normal item)" to model11,
            "11->2 (rows shrink)" to model2,
            "2->0 (schedule empties)" to model0,
            "0->21 (schedule returns)" to model21,
            "21->no-detail (weather detail disappears)" to modelNoDetail,
            "no-detail->21 (detail returns)" to model21,
            "21->unauthorized (banner appears)" to modelUnauthorized,
            "unauthorized->21 (banner disappears)" to model21,
        )
        for ((label, model) in steps) {
            val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
            rv.reapply(context, view)
            measureAt(view, 360, 500)
            val fresh = applySpec(spec, 360, 500, modelOverride = model)
            assertSameStateAfterReapply(label, fresh, view)
        }
    }

    @Test
    fun providerXmlLimits() {
        val xml = context.resources.getXml(R.xml.widget_info)
        val attrs = mutableMapOf<String, String>()
        var intResizeMode = -1
        var event = xml.next()
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG) {
                for (i in 0 until xml.attributeCount) {
                    val name = xml.getAttributeName(i)
                    val value = xml.getAttributeValue(i)
                    attrs[name] = value ?: ""
                    if (name == "resizeMode") intResizeMode = xml.getAttributeIntValue(i, -1)
                }
            }
            event = xml.next()
        }
        fun dim(name: String): Double =
            attrs[name].orEmpty().filter { it.isDigit() || it == '.' }.toDoubleOrNull() ?: -1.0
        assertEquals(80.0, dim("minResizeWidth"), 0.001)
        assertEquals(55.0, dim("minResizeHeight"), 0.001)
        assertEquals(2000.0, dim("maxResizeWidth"), 0.001)
        assertEquals(2000.0, dim("maxResizeHeight"), 0.001)
        // horizontal(1) | vertical(2) == 3; enum flag strings may also surface as text.
        assertTrue(intResizeMode == 3 || attrs["resizeMode"]?.contains("horizontal") == true)
    }

    @Test
    fun mergedPermissionsAndBackupFlag() {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = info.requestedPermissions?.toList().orEmpty()
        assertTrue(perms.contains("android.permission.INTERNET"))
        assertTrue(perms.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertTrue(perms.contains("android.permission.READ_CALENDAR"))
        assertTrue("perms=$perms", perms.none { it.contains("EXACT_ALARM") })
        // Only our permissions (including the two app-update ones added in
        // 1.1.0) plus whatever WorkManager merges are allowed.
        val allowed = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.READ_CALENDAR",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.WAKE_LOCK",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.POST_NOTIFICATIONS",
            "com.deletehorizon.homewidget.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        assertTrue("unexpected permissions: $perms", perms.all { it in allowed })
        val appInfo = context.applicationInfo
        assertEquals(0, appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun pendingIntentTargetsAndImmutability() {
        val model = WidgetFixtures.model()
        val rv = WidgetRenderer.buildRemoteViews(context, LayoutKind.COVER, model, widgetId = 7)
        val pendings = extractPendingIntents(rv)
        assertTrue("expected click pending intents, found ${pendings.size}", pendings.size >= 4)
        for (p in pendings) {
            val flags = readPendingFlags(p)
            assertTrue("PendingIntent must be immutable, flags=$flags", flags and PendingIntent.FLAG_IMMUTABLE != 0)
        }
        val intents = pendings.mapNotNull { p ->
            runCatching {
                val shadow = shadowOf(p)
                val method = shadow.javaClass.methods.firstOrNull { m ->
                    m.name == "getSavedIntent" && m.parameterCount == 0
                } ?: shadow.javaClass.methods.firstOrNull { m ->
                    m.name == "getSavedIntent"
                }
                when {
                    method == null -> null
                    method.parameterCount == 0 -> method.invoke(shadow) as? android.content.Intent
                    else -> method.invoke(null, p) as? android.content.Intent
                }
            }.getOrNull()
        }
        val datas = intents.mapNotNull { it.data?.toString() }
        assertTrue("calendar time intent missing: $datas", datas.any { it.startsWith("content://com.android.calendar/time/") })
        assertTrue("trip intent missing: $datas", datas.any { it == "https://home-lab.example.com/trips/t1/itinerary/it1" })
        assertTrue("open-meteo attribution intent missing: $datas", datas.any { it == "https://open-meteo.com/" })
        assertTrue("device event intent missing: $datas", datas.any { it.startsWith("content://com.android.calendar/events/101") })
        val components = intents.mapNotNull { it.component?.className }
        assertTrue("agent detail intent missing: $components", components.any { it.endsWith("AgentDetailActivity") })
    }

    @Test
    fun customActionsAreNotInAnyIntentFilterButBootReceiverIs() {
        val pm = context.packageManager
        val refreshReceivers = pm.queryBroadcastReceivers(Intent(WidgetIntents.ACTION_REFRESH), 0)
        assertTrue(
            refreshReceivers.none { it.activityInfo.name.contains("HomeWidgetProvider") },
        )
        val alarmReceivers = pm.queryBroadcastReceivers(Intent(WidgetIntents.ACTION_EVENT_ALARM), 0)
        assertTrue(alarmReceivers.none { it.activityInfo.name.contains("HomeWidgetProvider") })
        val bootReceivers = pm.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), 0)
        assertTrue(bootReceivers.any { it.activityInfo.name.contains("BootReceiver") })
        val replacedReceivers = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MY_PACKAGE_REPLACED), 0)
        assertTrue(replacedReceivers.any { it.activityInfo.name.contains("BootReceiver") })
    }

    @Test
    fun weatherFallbackIsNaverPage() {
        // No Samsung Weather packages are installed in this sandbox.
        val intent = WidgetIntents.weatherIntent(context)
        assertEquals("https://weather.naver.com/", intent.data?.toString())
    }

    @Test
    fun calendarTriggerObservesWholeCalendarContentUri() {
        assertEquals(CalendarContract.CONTENT_URI, WorkScheduler.CALENDAR_TRIGGER_URI)
    }

    @Test
    fun defaultCalendarsExcludeServerFeedCalendar() {
        val ids = DeviceCalendarReader.defaultCalendarIds(
            listOf(
                CalendarInfo(1, "여행 일정", "com.google", true),
                CalendarInfo(2, "개인", "com.google", true),
                CalendarInfo(3, "가족", "com.google", true),
                CalendarInfo(4, "숨김", "com.google", false),
            )
        )
        assertEquals(setOf(2L, 3L), ids)
    }

    private class ThrowingCalendarProvider : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = throw IllegalStateException("provider exploded")
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(
            uri: Uri,
            values: android.content.ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0
    }

    @Test
    fun calendarReadFailureIsNotEmptySuccess() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(
            "com.android.calendar",
            ThrowingCalendarProvider(),
        )
        val result = DeviceCalendarReader.readEvents(
            app,
            WidgetPrefs(selectedCalendarIds = setOf(1L), calendarsConfigured = true),
            now = WidgetFixtures.NOW,
        )
        assertEquals(CalendarReadResult.Failure, result)
    }

    @Test
    fun unfoldedCenterUsesTwoEdgeColumns() {
        val view = applySpec(LayoutModel.specForSize(600.0, 700.0), 750, 700)
        val clock = view.findViewById<TextView>(R.id.text_clock)
        val botsLine = view.findViewById<TextView>(R.id.text_agent_1)
        val scheduleTitle = view.findViewById<TextView>(R.id.text_schedule_2)
        val clockRect = absRect(view, clock)
        val botsRect = absRect(view, botsLine)
        val scheduleRect = absRect(view, scheduleTitle)
        // Left column (date/weather/agents) is about 38% wide; agents sit at its bottom.
        // Right column (schedule) starts after the empty centre (~62%).
        assertTrue("clock right=${clockRect.right} width=${view.width}", clockRect.right <= view.width * 0.46)
        // Date is the largest text on the unfolded layout too.
        val density = context.resources.displayMetrics.density
        assertTrue(
            "date textSize px=${clock.textSize} density=$density",
            clock.textSize >= 20f * density,
        )
        assertTrue(clock.textSize > scheduleTitle.textSize)
        assertTrue("bots left=${botsRect.left} width=${view.width}", botsRect.left <= view.width * 0.46)
        assertTrue("bots top=${botsRect.top} height=${view.height}", botsRect.top >= view.height * 0.5)
        assertTrue("schedule left=${scheduleRect.left} width=${view.width}", scheduleRect.left >= view.width * 0.54)
        // Outer-edge alignment (TextView resolves START/END to LEFT/RIGHT).
        val clockGrav = clock.gravity and android.view.Gravity.HORIZONTAL_GRAVITY_MASK
        val scheduleGrav = scheduleTitle.gravity and android.view.Gravity.HORIZONTAL_GRAVITY_MASK
        assertTrue(
            "clock gravity=$clockGrav",
            clockGrav == android.view.Gravity.START || clockGrav == android.view.Gravity.LEFT,
        )
        assertTrue(
            "schedule gravity=$scheduleGrav",
            scheduleGrav == android.view.Gravity.START || scheduleGrav == android.view.Gravity.LEFT,
        )
        // Title sits next to its time column, not pushed to the outer edge.
        val timeRect = absRect(view, view.findViewById<TextView>(R.id.text_schedule_time_2))
        assertTrue(
            "title left=${scheduleRect.left} time right=${timeRect.right}",
            scheduleRect.left - timeRect.right < view.width * 0.05,
        )
        // Centre really empty: no visible leaf text crosses the middle band
        // (the empty middle spacer TextView itself is the centre, so skip it).
        val leaves = allViews(view).filter {
            it is TextView && it.visibility == View.VISIBLE && it.id != R.id.column_middle && !isShadowDuplicate(it)
        }
        for (leaf in leaves) {
            val r = absRect(view, leaf)
            val inLeft = r.right <= view.width * 0.48
            val inRight = r.left >= view.width * 0.52
            assertTrue("leaf id=${leaf.id} crosses centre rect=$r", inLeft || inRight)
        }
    }

    @Test
    fun unconfiguredShowsSingleStatusLineAndPhoneEvents() {
        val base = WidgetFixtures.model()
        // Cached dashboard present but status unconfigured: itinerary must not show.
        val model = base.copy(status = com.deletehorizon.homewidget.pure.FetchStatus.NOT_CONFIGURED)
        val view = applySpec(
            LayoutModel.specForSize(300.0, 650.0), 360, 700, modelOverride = model,
        )
        val banner = view.findViewById<TextView>(R.id.text_banner)
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals("설정에서 서버와 토큰을 입력해 주세요", banner.text.toString())
        assertEquals(View.GONE, view.findViewById<View>(R.id.row_weather).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.section_agents).visibility)
        val texts = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }.map { it.text.toString() }
        assertEquals(1, texts.count { it == "설정에서 서버와 토큰을 입력해 주세요" })
        assertTrue(texts.any { it.contains("팀 회의") }) // phone calendar event still shows
        assertTrue(texts.none { it.contains("호텔 체크인") }) // cached itinerary hidden
        // Status line tap opens settings.
        val rv = WidgetRenderer.buildRemoteViews(
            context, LayoutModel.specForSize(300.0, 650.0), model, widgetId = 5,
        )
        val intents = extractPendingIntents(rv).mapNotNull { p ->
            runCatching {
                val shadow = shadowOf(p)
                val m = shadow.javaClass.methods.firstOrNull { it.name == "getSavedIntent" && it.parameterCount == 0 }
                m?.invoke(shadow) as? Intent
            }.getOrNull()
        }
        assertTrue(intents.any { it.component?.className?.endsWith("SettingsActivity") == true })
    }

    @Test
    fun unconfiguredWithoutPermissionShowsHintInScheduleOnly() {
        val base = WidgetFixtures.model()
        val model = base.copy(
            status = com.deletehorizon.homewidget.pure.FetchStatus.NOT_CONFIGURED,
            dashboard = null,
            deviceEvents = emptyList(),
            calendarNoPermission = true,
        )
        val view = applySpec(
            LayoutModel.specForSize(300.0, 650.0), 360, 700, modelOverride = model,
        )
        assertEquals(
            "캘린더 권한을 허용해 주세요",
            view.findViewById<TextView>(R.id.text_schedule_empty).text.toString(),
        )
        assertEquals(
            "설정에서 서버와 토큰을 입력해 주세요",
            view.findViewById<TextView>(R.id.text_banner).text.toString(),
        )
    }

    @Test
    fun configuredWeatherFailureHasNoIconOrAttribution() {
        val base = WidgetFixtures.model()
        val model = base.copy(dashboard = base.dashboard?.copy(weather = null))
        val view = applySpec(
            LayoutModel.specForSize(300.0, 650.0), 360, 700, modelOverride = model,
        )
        assertEquals(
            "날씨를 불러오지 못했어요",
            view.findViewById<TextView>(R.id.text_weather_main).text.toString(),
        )
        assertEquals(View.GONE, view.findViewById<View>(R.id.image_weather).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.text_attribution).visibility)
    }

    @Test
    fun unauthorizedShowsTokenMessageOnceAndKeepsPhoneEvents() {
        val base = WidgetFixtures.model()
        val model = base.copy(status = com.deletehorizon.homewidget.pure.FetchStatus.UNAUTHORIZED)
        val view = applySpec(
            LayoutModel.specForSize(300.0, 650.0), 360, 700, modelOverride = model,
        )
        val banner = view.findViewById<TextView>(R.id.text_banner)
        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals("토큰 확인 필요", banner.text.toString())
        assertEquals(View.GONE, view.findViewById<View>(R.id.row_weather).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.section_agents).visibility)
        val texts = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
            .map { it.text.toString() }
        assertEquals(1, texts.count { it == "토큰 확인 필요" })
        assertTrue(texts.any { it.contains("팀 회의") }) // phone event kept
        assertTrue(texts.none { it.contains("호텔 체크인") }) // cached itinerary hidden

        // With no events at all, the schedule area must not repeat the token message.
        val emptyModel = model.copy(dashboard = null, deviceEvents = emptyList())
        val emptyView = applySpec(
            LayoutModel.specForSize(300.0, 650.0), 360, 700, modelOverride = emptyModel,
        )
        assertEquals(
            "일정 없음",
            emptyView.findViewById<TextView>(R.id.text_schedule_empty).text.toString(),
        )
    }

    @Test
    fun compactWidthHidesWholeWeatherLineWithAttribution() {
        val view = applySpec(LayoutModel.specForSize(180.0, 110.0), 180, 110)
        assertEquals(View.GONE, view.findViewById<View>(R.id.row_weather).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.text_weather_detail).visibility)
    }

    @Test
    fun weatherDetailLinePresentInCoverTallAndUnfoldedWithShadow() {
        val cases = listOf(
            Triple(LayoutKind.COVER, 380, 420),
            Triple(LayoutKind.TALL, 400, 820),
            Triple(LayoutKind.UNFOLDED, 740, 800),
        )
        for ((kind, w, h) in cases) {
            val view = applyAt(kind, w, h)
            val detail = view.findViewById<TextView>(R.id.text_weather_detail)
            val shadow = view.findViewById<TextView>(R.id.text_weather_detail_shadow)
            assertEquals("kind=$kind", View.VISIBLE, detail.visibility)
            assertEquals(
                "kind=$kind",
                "최고 15° 최저 8° · 미세 보통 · 초미세 보통",
                detail.text.toString(),
            )
            assertEquals("kind=$kind shadow text", detail.text.toString(), shadow.text.toString())
            assertEquals("kind=$kind shadow visibility", View.VISIBLE, shadow.visibility)
            assertEquals(
                "kind=$kind main",
                View.VISIBLE,
                view.findViewById<View>(R.id.text_weather_main).visibility,
            )
        }
    }

    @Test
    fun weatherDetailLineHiddenWhenUnconfiguredUnauthorizedOrTooShort() {
        val base = WidgetFixtures.model()
        // Unconfigured / unauthorized: the whole weather row is gone.
        for (status in listOf(
            com.deletehorizon.homewidget.pure.FetchStatus.NOT_CONFIGURED,
            com.deletehorizon.homewidget.pure.FetchStatus.UNAUTHORIZED,
        )) {
            val view = applySpec(
                LayoutModel.specForSize(300.0, 650.0), 360, 700,
                modelOverride = base.copy(status = status),
            )
            assertEquals("status=$status", View.GONE, view.findViewById<View>(R.id.row_weather).visibility)
            assertEquals(
                "status=$status",
                View.GONE,
                view.findViewById<View>(R.id.text_weather_detail).visibility,
            )
            assertEquals(
                "status=$status shadow",
                View.GONE,
                view.findViewById<View>(R.id.text_weather_detail_shadow).visibility,
            )
        }
        // Too short to hold it: weather row stays, detail line goes.
        val shortView = applySpec(LayoutModel.specForSize(300.0, 200.0), 300, 200)
        assertEquals(
            View.VISIBLE,
            shortView.findViewById<View>(R.id.text_weather_main).visibility,
        )
        assertEquals(
            View.GONE,
            shortView.findViewById<View>(R.id.text_weather_detail).visibility,
        )
        assertEquals(
            View.GONE,
            shortView.findViewById<View>(R.id.text_weather_detail_shadow).visibility,
        )
    }

    @Test
    fun weatherDetailLineHiddenWhenNoDetailData() {
        val base = WidgetFixtures.model()
        val bareWeather = base.dashboard?.weather?.copy(
            todayMinC = null, todayMaxC = null, pm10Grade = null, pm25Grade = null,
        )
        val model = base.copy(dashboard = base.dashboard?.copy(weather = bareWeather))
        val view = applySpec(
            LayoutModel.specForSize(300.0, 650.0), 360, 700, modelOverride = model,
        )
        assertEquals(
            View.VISIBLE,
            view.findViewById<View>(R.id.text_weather_main).visibility,
        )
        assertEquals(
            View.GONE,
            view.findViewById<View>(R.id.text_weather_detail).visibility,
        )
    }

    @Test
    fun dayHeaderAtLeftEdgeAndTimeColumnBold() {
        val view = applySpec(LayoutModel.specForSize(300.0, 650.0), 360, 700)
        val density = context.resources.displayMetrics.density
        val header = view.findViewById<TextView>(R.id.text_schedule_1_header)
        val time = view.findViewById<TextView>(R.id.text_schedule_time_2)
        val headerRect = absRect(view, header)
        val timeRect = absRect(view, time)
        assertTrue(
            "header left=${headerRect.left} time left=${timeRect.left}",
            headerRect.left <= timeRect.left + 4 * density,
        )
        assertTrue(
            "time column must be bold (fakeBold=${time.paint.isFakeBoldText}, bold=${time.typeface?.isBold})",
            time.paint.isFakeBoldText || time.typeface?.isBold == true,
        )
        assertTrue(
            "day header must be bold (fakeBold=${header.paint.isFakeBoldText}, bold=${header.typeface?.isBold})",
            header.paint.isFakeBoldText || header.typeface?.isBold == true,
        )
    }

    @Test
    fun nextItemTitleUsesUniformScheduleTextSize() {
        val view = applySpec(LayoutModel.specForSize(300.0, 650.0), 360, 700)
        val titles = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
        fun titleSize(fragment: String): Float =
            titles.first { it.text.toString().contains(fragment) }.textSize
        val nextSize = titleSize("호텔 체크인")
        val otherSize = titleSize("병원 약속")
        assertEquals(nextSize, otherSize, 0.01f)
    }

    @Test
    fun dateUsesDateOnlyTextClockInSeoulTime() {
        val view = applySpec(LayoutModel.specForSize(300.0, 650.0), 360, 700)
        val clock = view.findViewById<android.widget.TextClock>(R.id.text_clock)
        assertEquals("M월 d일 E요일", clock.format12Hour.toString())
        assertEquals("Asia/Seoul", clock.timeZone.toString())
        val shadow = view.findViewById<android.widget.TextClock>(R.id.text_clock_shadow)
        assertEquals("M월 d일 E요일", shadow.format12Hour.toString())
        assertEquals("Asia/Seoul", shadow.timeZone.toString())
    }

    @Test
    fun bootReceiverRestoresWithoutWidgets() {
        // Mirror on-device startup, where AndroidX Startup initializes WorkManager.
        runCatching {
            androidx.work.WorkManager.initialize(
                context,
                androidx.work.Configuration.Builder().build(),
            )
        }
        // No widgets are registered in this sandbox; restoring must be a safe no-op.
        BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        BootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
    }

    @Test
    fun responsiveRemoteViewsApply() {
        val model = WidgetFixtures.model()
        val rv = WidgetRenderer.responsiveRemoteViews(context, model, widgetId = 3)
        val view = rv.apply(context, FrameLayout(context))
        assertNotNull(view)
    }

    private fun parcelSize(rv: RemoteViews): Int {
        val parcel = android.os.Parcel.obtain()
        return try {
            rv.writeToParcel(parcel, 0)
            parcel.marshall().size
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun responsiveRemoteViewsParcelSizeIsBounded() {
        // Fallback path: the 13 minimum-size entries.
        val rv = WidgetRenderer.responsiveRemoteViews(
            context, WidgetFixtures.filledModel(marginDp = 20), widgetId = 3,
        )
        val size = parcelSize(rv)
        println("responsive parcel bytes (13 fallback entries): $size")
        assertTrue("parcel size=$size", size > 0)
        assertTrue("parcel size=$size", size < 500_000)
    }

    @Test
    fun responsiveRemoteViewsUsesReportedActualSizesWhenPresent() {
        val manager = android.appwidget.AppWidgetManager.getInstance(context)
        @Suppress("DEPRECATION")
        val options = android.os.Bundle().apply {
            putParcelableArrayList(
                android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(
                    android.util.SizeF(360f, 840f),
                    android.util.SizeF(750f, 700f),
                    android.util.SizeF(360f, 840f), // duplicate: reused once
                ),
            )
        }
        // The shadow only keeps options for a bound widget id.
        shadowOf(manager).bindAppWidgetId(
            9,
            android.content.ComponentName(
                context.packageName,
                com.deletehorizon.homewidget.widget.HomeWidgetProvider::class.java.name,
            ),
        )
        manager.updateAppWidgetOptions(9, options)
        val rv = WidgetRenderer.responsiveRemoteViews(
            context, WidgetFixtures.filledModel(marginDp = 20), widgetId = 9,
        )
        // Responsive RemoteViews keeps one sized entry per size (mIdealSize).
        fun fieldValue(target: Any, name: String): Any? {
            var cls: Class<*>? = target.javaClass
            while (cls != null) {
                val field = cls.declaredFields.firstOrNull { it.name == name }
                if (field != null) {
                    field.isAccessible = true
                    return field.get(target)
                }
                cls = cls.superclass
            }
            return null
        }
        @Suppress("UNCHECKED_CAST")
        val sized = fieldValue(rv, "mSizedRemoteViews") as? List<RemoteViews>
        assertNotNull(sized)
        val idealSizes = sized!!.map { fieldValue(it, "mIdealSize") as android.util.SizeF }.toSet()
        assertEquals(
            setOf(android.util.SizeF(360f, 840f), android.util.SizeF(750f, 700f)),
            idealSizes,
        )
        val size = parcelSize(rv)
        println("responsive parcel bytes (2 actual sizes): $size")
        assertTrue("parcel size=$size", size > 0 && size < 500_000)
    }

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

    private fun readPendingFlags(pending: PendingIntent): Int {
        // ShadowPendingIntent models flags in Robolectric; fall back to the platform field.
        val shadowFlags = runCatching {
            val shadow = shadowOf(pending)
            val method = shadow.javaClass.methods.firstOrNull { it.name == "getFlags" && it.parameterCount == 0 }
            (method?.invoke(shadow) as? Int) ?: -1
        }.getOrDefault(-1)
        if (shadowFlags >= 0) return shadowFlags
        var cls: Class<*>? = pending.javaClass
        while (cls != null) {
            val field = cls.declaredFields.firstOrNull { it.name == "mFlags" || it.name.lowercase().contains("flags") }
            if (field != null) {
                field.isAccessible = true
                return field.getInt(pending)
            }
            cls = cls.superclass
        }
        fail("could not read PendingIntent flags")
        return -1
    }
}
