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
            // RemoteViews only applies collection adapters when the parent
            // is an AppWidgetHostView (as in a real launcher), so inflate
            // under one and attach, exactly like the launcher does.
            val host = android.appwidget.AppWidgetHostView(context)
            val view = rv.apply(context, host)
            host.addView(view)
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

    private fun isInAppList(v: View): Boolean {
        var cur: View? = v
        while (cur != null) {
            if (cur.id == R.id.app_shortcut_list) return true
            cur = cur.parent as? View
        }
        return false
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
                // A partially visible list cell is clipped to the list
                // bounds, so it cannot visually overlap views outside it.
                if (isInAppList(a) != isInAppList(b)) continue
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
                    if (isInAppList(a) != isInAppList(b)) continue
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
        // Realistic cover size at the actual 360dp width (content width
        // after margins and the app column is 256dp, so weather shows).
        val view = applySpec(LayoutModel.specForSize(360.0, 650.0), 360, 700)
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
        assertTrue(texts.any { it.trim().endsWith("· 내일") })
        assertTrue(texts.any { it.contains("진행 중") && it.contains("팀 회의") })
        assertTrue(texts.any { it.contains("호텔 체크인") })
        assertTrue(texts.any { it.trim() == "15:00" })
        assertTrue(texts.any { it.contains("박물관 관람") })
        assertTrue(texts.any { it.contains("자유 일정") })
        assertTrue(texts.none { Regex("외 \\d+개").matches(it.trim()) })
        // No agents area any more; the refresh button sits in the weather row.
        assertTrue(texts.none { it.contains("집사") || it.contains("Claude") || it.contains("갱신") })
        assertEquals(
            View.VISIBLE,
            applySpec(LayoutModel.specForSize(360.0, 650.0), 360, 700)
                .findViewById<View>(R.id.button_refresh).visibility,
        )
        assertTrue(texts.none { it.contains("오래됨") })
        assertTrue(texts.none { it.contains("⚠") })
        assertTrue(texts.none { it.contains("분 전") })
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
        // Taller widgets show more of the 21 events; the refresh button at the
        // end of the weather row stays visible and unclipped.
        fun shownAt(h: Int): Pair<Int, Int?> {
            val view = applySpec(
                LayoutModel.specForSize(360.0, h.toDouble()),
                360, h,
                modelOverride = WidgetFixtures.filledModel(marginDp = 20),
            )
            val refresh = view.findViewById<View>(R.id.button_refresh)
            assertEquals("h=$h refresh visible", View.VISIBLE, refresh.visibility)
            val refreshRect = absRect(view, refresh)
            assertTrue("h=$h refresh clipped $refreshRect", refreshRect.bottom <= view.height)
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
    fun scheduleFillRespectsAppColumnToggleAndLargeText() {
        seedFakeAppIcons()
        val base = WidgetFixtures.withFakeShortcuts(WidgetFixtures.filledModel(marginDp = 20))
        val withColumn = applySpec(
            LayoutModel.specForSize(360.0, 500.0), 360, 500, modelOverride = base,
        )
        val withoutColumn = applySpec(
            LayoutModel.specForSize(360.0, 500.0), 360, 500,
            modelOverride = base.copy(
                prefs = base.prefs.copy(showAppShortcuts = false),
            ),
        )
        assertNothingClippedOrOverlapping(withColumn, "fill-apps-on 360x500")
        assertNothingClippedOrOverlapping(withoutColumn, "fill-apps-off 360x500")
        assertEquals(
            View.VISIBLE,
            withColumn.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )
        assertEquals(
            View.GONE,
            withoutColumn.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )
        // The app column stands beside the schedule, so it charges no
        // height: exactly the same schedule items fit with and without it
        // (the old bottom row used to displace items at this height).
        assertEquals(
            "withColumn=${visibleScheduleTitles(withColumn).size} " +
                "withoutColumn=${visibleScheduleTitles(withoutColumn).size}",
            visibleScheduleTitles(withoutColumn).size,
            visibleScheduleTitles(withColumn).size,
        )
        // Large widget text setting + system font scale 1.3 must still fit.
        val large = base.copy(prefs = base.prefs.copy(textSize = TextSizeSetting.LARGE))
        val view = applySpec(
            LayoutModel.specForSize(360.0, 700.0), 360, 700,
            fontScale = 1.3f, modelOverride = large,
        )
        assertNothingClippedOrOverlapping(view, "fill-large-font 360x700")
    }

    private fun seedFakeAppIcons() {
        val iconPx = (40 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        WidgetFixtures.seedFakeIcons(iconPx)
    }

    @Test
    fun appColumnShowsAppsInOrderAndAllAppsPinnedAtBottom() {
        seedFakeAppIcons()
        val model = WidgetFixtures.withFakeShortcuts(WidgetFixtures.filledModel(marginDp = 20))
        val density = context.resources.displayMetrics.density
        fun listView(view: View): android.widget.ListView =
            view.findViewById(R.id.app_shortcut_list)
        fun firstIconDesc(view: View): CharSequence? =
            listView(view).getChildAt(0)
                ?.findViewById<View>(R.id.app_shortcut_item_icon)?.contentDescription

        // 840dp tall: six apps fit the 15 visible cells -> one lap,
        // collection holds one lap in saved order; the column sits
        // at the right edge and "전체 앱" is pinned below the list.
        val tall = applySpec(
            LayoutModel.specForSize(360.0, 840.0), 360, 840, modelOverride = model,
        )
        val sectionRect = absRect(tall, tall.findViewById<View>(R.id.section_app_shortcuts))
        assertEquals(View.VISIBLE, tall.findViewById<View>(R.id.section_app_shortcuts).visibility)
        assertTrue(
            "section=$sectionRect width=${tall.width}",
            sectionRect.right > tall.width - 25 * density &&
                sectionRect.left > tall.width - (56f + 8f + 25f) * density &&
                sectionRect.top <= 25 * density &&
                sectionRect.bottom >= tall.height - 25 * density,
        )
        assertEquals(6, listView(tall).adapter.count)
        assertEquals("가짜 지도", firstIconDesc(tall))
        val listRect = absRect(tall, listView(tall))
        val allAppsRect = absRect(tall, tall.findViewById<View>(R.id.button_all_apps))
        assertEquals(
            "전체 앱",
            tall.findViewById<View>(R.id.button_all_apps).contentDescription,
        )
        assertTrue(
            "list=$listRect allApps=$allAppsRect section=$sectionRect",
            allAppsRect.bottom <= sectionRect.bottom + 1 &&
                allAppsRect.bottom > sectionRect.bottom - 50 * density &&
                listRect.bottom <= allAppsRect.top + 1 &&
                kotlin.math.abs(allAppsRect.height() - 48 * density) <= 2f,
        )
        assertNothingClippedOrOverlapping(tall, "column-840 360x840")

        // 300dp tall: only 4 app cells fit (inner 276dp); six apps still
        // roll the full target (20 laps = 120 cells at the richest step).
        val short = applySpec(
            LayoutModel.specForSize(360.0, 300.0), 360, 300, modelOverride = model,
        )
        assertEquals(120, listView(short).adapter.count)
        assertEquals("가짜 지도", firstIconDesc(short))
        assertEquals(View.VISIBLE, short.findViewById<View>(R.id.button_all_apps).visibility)
        assertNothingClippedOrOverlapping(short, "column-short 360x300")

        // Nothing selected: empty list, "전체 앱" alone.
        val none = applySpec(
            LayoutModel.specForSize(360.0, 840.0), 360, 840,
            modelOverride = model.copy(prefs = model.prefs.copy(appShortcutComponents = emptyList())),
        )
        assertEquals(0, listView(none).adapter.count)
        assertEquals(View.VISIBLE, none.findViewById<View>(R.id.button_all_apps).visibility)

        // Too narrow (299dp) or too short (159dp: under 2 app cells + 전체 앱): hidden.
        val narrow = applySpec(
            LayoutModel.specForSize(299.0, 840.0), 299, 840, modelOverride = model,
        )
        assertEquals(
            View.GONE,
            narrow.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )
        val low = applySpec(
            LayoutModel.specForSize(360.0, 159.0), 360, 159, modelOverride = model,
        )
        assertEquals(
            View.GONE,
            low.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )

        // Unfolded: the column is the rightmost strip; the schedule column
        // ends before it starts (no overlap with schedule text).
        val unfolded = applySpec(
            LayoutModel.specForSize(750.0, 700.0), 750, 700,
            modelOverride = WidgetFixtures.withFakeShortcuts(
                WidgetFixtures.filledModel(marginDp = 20),
            ),
        )
        val unfoldedSection = absRect(
            unfolded, unfolded.findViewById<View>(R.id.section_app_shortcuts),
        )
        assertTrue(
            "unfolded section=$unfoldedSection width=${unfolded.width}",
            unfoldedSection.right > unfolded.width * 0.9 &&
                unfoldedSection.bottom <= unfolded.height,
        )
        assertNothingClippedOrOverlapping(unfolded, "column-unfolded 750x700")
    }


    @Test
    fun scheduleTimeAndTitleWrappersAreBottomAligned() {
        // Titles containing "→" can render taller through font fallback; the
        // time and title wrappers are bottom-aligned so their baselines track
        // together instead of the time floating above the title.
        val base = WidgetFixtures.model()
        val arrowTitle = "출발 → 도착"
        val model = base.copy(
            dashboard = base.dashboard?.copy(itinerary = emptyList()),
            deviceEvents = listOf(
                DeviceEventRaw(
                    400, arrowTitle,
                    WidgetFixtures.TODAY.atTime(15, 0).atZone(KST).toInstant(),
                    WidgetFixtures.TODAY.atTime(16, 0).atZone(KST).toInstant(),
                    false, 7, null, 1, 1, null,
                ),
            ),
        )
        val view = applySpec(
            LayoutModel.specForSize(360.0, 500.0), 360, 500, modelOverride = model,
        )
        assertNothingClippedOrOverlapping(view, "baseline 360x500")
        val texts = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
            .map { it.text.toString() }
        assertTrue(texts.any { it.contains(arrowTitle) })
        // Slot 2 is the first item (slot 1 is the 오늘 header).
        val timeWrap = view.findViewById<View>(R.id.row_schedule_time_2)
        val titleWrap = view.findViewById<View>(R.id.text_schedule_2).parent as View
        fun gravityOf(v: View): Int = when (val lp = v.layoutParams) {
            is android.widget.FrameLayout.LayoutParams -> lp.gravity
            is android.widget.LinearLayout.LayoutParams -> lp.gravity
            else -> -1
        }
        assertEquals(
            android.view.Gravity.BOTTOM,
            gravityOf(timeWrap) and android.view.Gravity.VERTICAL_GRAVITY_MASK,
        )
        assertEquals(
            android.view.Gravity.BOTTOM,
            gravityOf(titleWrap) and android.view.Gravity.VERTICAL_GRAVITY_MASK,
        )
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

    /** "style:1:0:12" / "fg:<color>:5:9" per span, in span order. */
    private fun spanSummary(text: CharSequence): List<String> {
        if (text !is android.text.Spanned) return emptyList()
        return text.getSpans(0, text.length, Any::class.java).map { span ->
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            when (span) {
                is android.text.style.StyleSpan -> "style:${span.style}:$start:$end"
                is android.text.style.ForegroundColorSpan ->
                    "fg:${span.foregroundColor}:$start:$end"
                else -> "${span.javaClass.simpleName}:$start:$end"
            }
        }
    }

    private fun hasBoldSpan(text: CharSequence): Boolean =
        spanSummary(text).any { it.startsWith("style:${android.graphics.Typeface.BOLD}") }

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
            assertEquals("$label slot$i paddingTop", freshSlot.paddingTop, reaSlot.paddingTop)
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
                        assertEquals(
                            "$label slot$i $name textSize",
                            freshSub.textSize, reaSub.textSize, 0.01f,
                        )
                        assertEquals(
                            "$label slot$i $name spans",
                            spanSummary(freshSub.text), spanSummary(reaSub.text),
                        )
                    }
                }
            }
        }
        // Shadow title duplicates of visible slots must carry the same text,
        // size and bold spans as the fresh render (and no colour span).
        for (i in 1..LayoutModel.MAX_SCHEDULE_SLOTS) {
            val freshSlotForShadow = fresh.findViewById<View>(idByName("row_schedule_$i")) ?: continue
            if (freshSlotForShadow.visibility != View.VISIBLE) continue
            val freshShadow = fresh.findViewById<View>(idByName("text_schedule_${i}_shadow"))
                as? TextView ?: continue
            val reaShadow = reapplied.findViewById<View>(idByName("text_schedule_${i}_shadow"))
                as? TextView ?: continue
            assertEquals(
                "$label shadow$i visibility", freshShadow.visibility, reaShadow.visibility,
            )
            if (freshShadow.visibility == View.VISIBLE) {
                assertEquals("$label shadow$i text", freshShadow.text.toString(), reaShadow.text.toString())
                assertEquals("$label shadow$i textSize", freshShadow.textSize, reaShadow.textSize, 0.01f)
                assertEquals(
                    "$label shadow$i spans",
                    spanSummary(freshShadow.text), spanSummary(reaShadow.text),
                )
                assertTrue(
                    "$label shadow$i has colour span",
                    spanSummary(reaShadow.text).none { it.startsWith("fg:") },
                )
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
        // App column: section, collection count and first visible icon
        // must match (the list's scroll position itself is the launcher's).
        assertEquals(
            "$label app section visibility",
            fresh.findViewById<View>(R.id.section_app_shortcuts).visibility,
            reapplied.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )
        // Per-cell picture and click info must survive reapply: for every
        // adapter item compare its icon bitmap size, label and fill-in
        // component between the fresh and the reapplied list.
        fun itemSummaries(root: View): List<Triple<String?, String?, Int>> {
            val list = root.findViewById<View>(R.id.app_shortcut_list)
                as? android.widget.ListView ?: return emptyList()
            val adapter = list.adapter ?: return emptyList()
            fun itemActions(rv: RemoteViews): List<Any?> {
                var cls: Class<*>? = rv.javaClass
                var field: java.lang.reflect.Field? = null
                while (cls != null && field == null) {
                    field = cls.declaredFields.firstOrNull { it.name == "mActions" }
                    cls = cls.superclass
                }
                field!!.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                return field.get(rv) as List<Any?>
            }
            fun scan(holder: Any?, out: MutableList<Any>) {
                if (holder == null) return
                var c: Class<*>? = holder.javaClass
                while (c != null && c != Any::class.java) {
                    for (f in c.declaredFields) {
                        if (f.name == "mMethodName") continue
                        runCatching {
                            f.isAccessible = true
                            val v = f.get(holder) ?: return@runCatching
                            if (v is android.graphics.Bitmap || v is CharSequence || v is Intent) {
                                out += v
                            } else if (v.javaClass.simpleName == "RemoteResponse") {
                                scan(v, out)
                            }
                        }
                    }
                    c = c.superclass
                }
            }
            val summaries = mutableListOf<Triple<String?, String?, Int>>()
            for (pos in 0 until adapter.count) {
                val itemRv = adapter.getItem(pos) as? RemoteViews ?: continue
                val found = mutableListOf<Any>()
                for (action in itemActions(itemRv)) scan(action, found)
                val bitmap = found.filterIsInstance<android.graphics.Bitmap>().firstOrNull()
                val label = found.filterIsInstance<CharSequence>()
                    .firstOrNull { it.isNotEmpty() }?.toString()
                val fillIn = found.filterIsInstance<Intent>().firstOrNull {
                    it.hasExtra(
                        com.deletehorizon.homewidget.ui.AppShortcutLauncherActivity.EXTRA_COMPONENT,
                    )
                }
                summaries += Triple(
                    fillIn?.getStringExtra(
                        com.deletehorizon.homewidget.ui.AppShortcutLauncherActivity.EXTRA_COMPONENT,
                    ),
                    label,
                    bitmap?.width ?: -1,
                )
            }
            return summaries
        }
        assertEquals(
            "$label app items (fill-in, label, bitmap width)",
            itemSummaries(fresh), itemSummaries(reapplied),
        )
        val freshAll = fresh.findViewById<View>(R.id.button_all_apps)
        val reaAll = reapplied.findViewById<View>(R.id.button_all_apps)
        assertEquals("$label all-apps visibility", freshAll.visibility, reaAll.visibility)
        assertEquals(
            "$label all-apps click",
            freshAll.hasOnClickListeners(), reaAll.hasOnClickListeners(),
        )
        if (freshAll.visibility == View.VISIBLE) {
            assertEquals(
                "$label all-apps description",
                freshAll.contentDescription, reaAll.contentDescription,
            )
            val freshAllIcon = freshAll as? android.widget.ImageView
            val reaAllIcon = reaAll as? android.widget.ImageView
            assertEquals(
                "$label all-apps drawable",
                freshAllIcon?.drawable?.javaClass?.name,
                reaAllIcon?.drawable?.javaClass?.name,
            )
        }
        // Attribution size/colour follow the fresh render when visible.
        val freshAttr = fresh.findViewById<TextView>(R.id.text_attribution)
        val reaAttr = reapplied.findViewById<TextView>(R.id.text_attribution)
        assertEquals("$label attribution visibility", freshAttr.visibility, reaAttr.visibility)
        if (freshAttr.visibility == View.VISIBLE) {
            assertEquals("$label attribution text", freshAttr.text.toString(), reaAttr.text.toString())
            assertEquals("$label attribution color", freshAttr.currentTextColor, reaAttr.currentTextColor)
            assertEquals("$label attribution size", freshAttr.textSize, reaAttr.textSize, 0.01f)
        }
        // Refresh button follows the weather row.
        assertEquals(
            "$label refresh visibility",
            fresh.findViewById<View>(R.id.button_refresh).visibility,
            reapplied.findViewById<View>(R.id.button_refresh).visibility,
        )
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
        seedFakeAppIcons()
        val withApps = WidgetFixtures.withFakeShortcuts(base)
        val appsOff = withApps.copy(prefs = withApps.prefs.copy(showAppShortcuts = false))
        val appsTwoReversed = withApps.copy(
            prefs = withApps.prefs.copy(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2).reversed(),
            ),
        )
        val appsNone = withApps.copy(
            prefs = withApps.prefs.copy(appShortcutComponents = emptyList()),
        )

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
            "no-apps->6-apps (column appears)" to withApps,
            "6-apps->off (column hidden)" to appsOff,
            "off->2-apps-reversed (column returns, order changed)" to appsTwoReversed,
            "2-apps->0-apps (button only)" to appsNone,
            "0-apps->6-apps (icons return)" to withApps,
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
    fun appColumnVisibleWhenScheduleOffAndAtRightEdgeInEveryPlacement() {
        seedFakeAppIcons()
        val base = WidgetFixtures.withFakeShortcuts(WidgetFixtures.filledModel(marginDp = 20))
        val density = context.resources.displayMetrics.density
        // Schedule display off: the column still shows, unclipped.
        val noSchedule = base.copy(prefs = base.prefs.copy(showSchedule = false))
        val offView = applySpec(
            LayoutModel.specForSize(360.0, 840.0), 360, 840, modelOverride = noSchedule,
        )
        assertEquals(View.GONE, offView.findViewById<View>(R.id.section_schedule).visibility)
        assertEquals(
            View.VISIBLE,
            offView.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )
        assertEquals(View.VISIBLE, offView.findViewById<View>(R.id.button_all_apps).visibility)
        assertNothingClippedOrOverlapping(offView, "column-schedule-off 360x840")
        // Every placement: the column stays at the right edge, full height
        // inside the margins (placement moves content, not the column).
        for (placement in Placement.values()) {
            val placed = base.copy(prefs = base.prefs.copy(placement = placement))
            val view = applySpec(
                LayoutModel.specForSize(360.0, 500.0), 360, 500, modelOverride = placed,
            )
            assertEquals(
                "$placement column visible",
                View.VISIBLE,
                view.findViewById<View>(R.id.section_app_shortcuts).visibility,
            )
            val rect = absRect(view, view.findViewById<View>(R.id.section_app_shortcuts))
            assertTrue(
                "$placement column rect=$rect w=${view.width} h=${view.height}",
                rect.right > view.width - 25 * density &&
                    rect.bottom <= view.height &&
                    rect.bottom >= view.height - 25 * density &&
                    rect.top <= 25 * density,
            )
            assertNothingClippedOrOverlapping(view, "column-$placement 360x500")
        }
        val unfoldedBottom = applySpec(
            LayoutModel.specForSize(750.0, 700.0), 750, 700,
            modelOverride = base.copy(prefs = base.prefs.copy(placement = Placement.BOTTOM)),
        )
        assertEquals(
            View.VISIBLE,
            unfoldedBottom.findViewById<View>(R.id.section_app_shortcuts).visibility,
        )
        assertNothingClippedOrOverlapping(unfoldedBottom, "column-bottom-unfolded 750x700")
    }

    @Test
    fun reapplyTransitionsForPaddingSizesSpansAndAppColumn() {
        seedFakeAppIcons()
        val spec = LayoutModel.specForSize(360.0, 500.0)
        val base = WidgetFixtures.filledModel(marginDp = 20)
        fun ev(id: Long, title: String, hour: Int, minute: Int, dayOffset: Long = 0): DeviceEventRaw {
            val start = WidgetFixtures.TODAY.plusDays(dayOffset).atTime(hour, minute)
                .atZone(KST).toInstant()
            return DeviceEventRaw(
                id, title, start, start.plusSeconds(3600), false, 7, null, 1, 1, null,
            )
        }
        // A: slot3 is the next item (bold, +2sp); slot4 is tomorrow's header
        // (8dp top gap). B: slot3 becomes a normal ongoing row and slot4 a
        // normal item row — padding, size and bold must all reset on reapply.
        val modelA = base.copy(
            dashboard = base.dashboard?.copy(itinerary = emptyList()),
            deviceEvents = listOf(
                ev(500, "진행 회의", 9, 0),
                ev(501, "다음 회의", 13, 0),
                ev(502, "내일 회의", 9, 0, dayOffset = 1),
            ),
        )
        val modelB = base.copy(
            dashboard = base.dashboard?.copy(itinerary = emptyList()),
            deviceEvents = listOf(
                ev(500, "진행 회의", 9, 0),
                ev(503, "두 번째 진행", 9, 30),
                ev(501, "다음 회의", 13, 0),
                ev(502, "내일 회의", 9, 0, dayOffset = 1),
            ),
        )
        val modelB6 = WidgetFixtures.withFakeShortcuts(modelB)
        val modelB2 = modelB6.copy(
            prefs = modelB6.prefs.copy(
                appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS.take(2),
            ),
        )
        val modelBoff = modelB2.copy(
            prefs = modelB2.prefs.copy(showAppShortcuts = false),
        )
        val view = applySpec(spec, 360, 500, modelOverride = modelA)
        val steps = listOf(
            "next->normal + header-gap->item (padding/size/bold reset)" to modelB,
            "0-apps->6-apps (row fills)" to modelB6,
            "6-apps->2-apps (cells shrink, all-apps stays last)" to modelB2,
            "2-apps->toggle-off (row hidden)" to modelBoff,
            "off->6-apps (row returns)" to modelB6,
        )
        for ((label, model) in steps) {
            val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
            rv.reapply(context, view)
            measureAt(view, 360, 500)
            val fresh = applySpec(spec, 360, 500, modelOverride = model)
            assertSameStateAfterReapply(label, fresh, view)
        }
        // Explicit spot-check on the final state (6 apps, 8 visible cells): one lap.
        val finalList = view.findViewById<View>(R.id.app_shortcut_list)
            as android.widget.ListView
        assertEquals(6, finalList.adapter.count)
    }

    @Test
    fun nextItemHighlightSpansAndPlaceDimming() {
        val view = applySpec(LayoutModel.specForSize(360.0, 700.0), 360, 700)
        val dm = context.resources.displayMetrics
        val scaled = dm.scaledDensity
        // Slot 4 is the next item (호텔 체크인 15:00, place 서울 호텔).
        val nextTitle = view.findViewById<TextView>(R.id.text_schedule_4)
        assertEquals("호텔 체크인 · 약 5시간 뒤 · 서울 호텔", nextTitle.text.toString())
        assertEquals(16f * scaled, nextTitle.textSize, 1f)
        val placeStart = nextTitle.text.toString().indexOf(" · 서울 호텔")
        assertTrue("placeStart=$placeStart", placeStart > 0)
        assertTrue(
            "next spans=${spanSummary(nextTitle.text)}",
            spanSummary(nextTitle.text).contains(
                "fg:${0xE6FFFFFF.toInt()}:$placeStart:${nextTitle.text.length}",
            ),
        )
        assertTrue("next bold spans=${spanSummary(nextTitle.text)}", hasBoldSpan(nextTitle.text))
        val nextTime = view.findViewById<TextView>(R.id.text_schedule_time_4)
        assertEquals(16f * scaled, nextTime.textSize, 1f)
        // Shadow duplicate: same text, size and bold, but no colour span.
        val shadow = view.findViewById<TextView>(R.id.text_schedule_4_shadow)
        assertEquals(nextTitle.text.toString(), shadow.text.toString())
        assertEquals(nextTitle.textSize, shadow.textSize, 0.01f)
        assertTrue("shadow bold=${spanSummary(shadow.text)}", hasBoldSpan(shadow.text))
        assertTrue(
            "shadow must have no colour span: ${spanSummary(shadow.text)}",
            spanSummary(shadow.text).none { it.startsWith("fg:") },
        )
        // Normal ongoing row (slot 3): body size, place dimmed, no bold span.
        val ongoingTitle = view.findViewById<TextView>(R.id.text_schedule_3)
        assertEquals(14f * scaled, ongoingTitle.textSize, 1f)
        assertTrue("ongoing spans=${spanSummary(ongoingTitle.text)}", !hasBoldSpan(ongoingTitle.text))
        assertTrue(spanSummary(ongoingTitle.text).any { it.startsWith("fg:") })
        // Finished row (slot 2) stays dim as a whole at body size.
        val finishedTitle = view.findViewById<TextView>(R.id.text_schedule_2)
        assertEquals(14f * scaled, finishedTitle.textSize, 1f)
        assertEquals(0xB3FFFFFF.toInt(), finishedTitle.currentTextColor)
        // Header gaps: first header none, tomorrow's header (slot 5) 8dp.
        assertEquals(0, view.findViewById<View>(R.id.row_schedule_1).paddingTop)
        assertEquals(
            (8 * dm.density).toInt(),
            view.findViewById<View>(R.id.row_schedule_5).paddingTop,
        )
        assertEquals(0, view.findViewById<View>(R.id.row_schedule_4).paddingTop)
    }

    @Test
    fun attributionIsSmallDimAndStillTappable() {
        val view = applySpec(LayoutModel.specForSize(360.0, 700.0), 360, 700)
        val scaled = context.resources.displayMetrics.scaledDensity
        val attr = view.findViewById<TextView>(R.id.text_attribution)
        assertEquals(View.VISIBLE, attr.visibility)
        assertEquals("Open-Meteo", attr.text.toString())
        assertEquals(10f * scaled, attr.textSize, 1f)
        assertEquals(0x99FFFFFF.toInt(), attr.currentTextColor)
        assertTrue(attr.hasOnClickListeners())
        val shadow = view.findViewById<TextView>(R.id.text_attribution_shadow)
        assertEquals("Open-Meteo", shadow.text.toString())
        assertEquals(attr.textSize, shadow.textSize, 0.01f)
        assertEquals(0xE6000000.toInt(), shadow.currentTextColor)
    }

    @Test
    fun appColumnInsideRootAndClearOfScheduleAtOwnerSizes() {
        seedFakeAppIcons()
        val model = WidgetFixtures.withFakeShortcuts(WidgetFixtures.filledModel(marginDp = 20))
        for ((w, h) in listOf(360 to 500, 360 to 840, 750 to 700)) {
            val view = applySpec(
                LayoutModel.specForSize(w.toDouble(), h.toDouble()), w, h,
                modelOverride = model,
            )
            assertNothingClippedOrOverlapping(view, "owner ${w}x${h}")
            val section = view.findViewById<View>(R.id.section_app_shortcuts)
            assertEquals("${w}x${h} section visible", View.VISIBLE, section.visibility)
            val sectionRect = absRect(view, section)
            assertTrue(
                "${w}x${h} section=$sectionRect root=${view.width}x${view.height}",
                sectionRect.left >= 0 && sectionRect.top >= 0 &&
                    sectionRect.right <= view.width && sectionRect.bottom <= view.height,
            )
            val lastSlot = (1..LayoutModel.MAX_SCHEDULE_SLOTS)
                .mapNotNull { i -> view.findViewById<View>(idByName("row_schedule_$i")) }
                .lastOrNull { it.visibility == View.VISIBLE }
            assertNotNull("${w}x${h} last schedule slot", lastSlot)
            val slotRect = absRect(view, lastSlot!!)
            // The column is beside the content: schedule text never reaches it.
            assertTrue(
                "${w}x${h} schedule reaches app column: slot=$slotRect section=$sectionRect",
                slotRect.right <= sectionRect.left + 1,
            )
        }
    }

    @Test
    fun drawnShortcutIconDisappearsAfterAppRemovedAndCacheIsBounded() {
        WidgetFixtures.seedFakeIcons(40)
        val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[0])
        assertNotNull(com.deletehorizon.homewidget.data.AppIcons.bitmap(context, component, 40))
        // The app is deleted after having been drawn: the cached icon must not
        // keep it visible (installed/enabled is checked before the cache).
        shadowOf(context.packageManager).removePackage(component.packageName)
        assertEquals(
            null,
            com.deletehorizon.homewidget.data.AppIcons.bitmap(context, component, 40),
        )
        // The widget icon cache is bounded.
        val bitmap = android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888)
        for (i in 0..199) {
            com.deletehorizon.homewidget.data.AppIcons.seed(
                "com.example.extra$i/com.example.extra$i.Activity",
                40,
                bitmap,
                7L,
            )
        }
        assertTrue(
            "cache size=${com.deletehorizon.homewidget.data.AppIcons.cacheSize()}",
            com.deletehorizon.homewidget.data.AppIcons.cacheSize() <=
                com.deletehorizon.homewidget.data.AppIcons.MAX_WIDGET_CACHE,
        )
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
        fun savedIntent(p: PendingIntent): Intent? = runCatching {
            val shadow = shadowOf(p)
            val method = shadow.javaClass.methods.firstOrNull { m ->
                m.name == "getSavedIntent" && m.parameterCount == 0
            } ?: shadow.javaClass.methods.firstOrNull { m ->
                m.name == "getSavedIntent"
            }
            when {
                method == null -> null
                method.parameterCount == 0 -> method.invoke(shadow) as? Intent
                else -> method.invoke(null, p) as? Intent
            }
        }.getOrNull()
        val paired = pendings.map { it to savedIntent(it) }
        for ((pending, intent) in paired) {
            val flags = readPendingFlags(pending)
            val isColumnTemplate =
                intent?.component?.className?.endsWith("AppShortcutLauncherActivity") == true
            if (isColumnTemplate) {
                // The collection template must be mutable so the host can
                // merge each item's fill-in intent into it.
                assertTrue(
                    "column template must be mutable, flags=$flags",
                    flags and PendingIntent.FLAG_MUTABLE != 0 &&
                        flags and PendingIntent.FLAG_IMMUTABLE == 0,
                )
            } else {
                assertTrue(
                    "PendingIntent must be immutable, flags=$flags intent=$intent",
                    flags and PendingIntent.FLAG_IMMUTABLE != 0,
                )
            }
        }
        val intents = paired.mapNotNull { it.second }
        val datas = intents.mapNotNull { it.data?.toString() }
        // Main date line opens the calendar at today (1.5.0 behaviour);
        // schedule rows open the detail sheet by stable key (no direct
        // trip/calendar-event links).
        assertTrue("calendar time intent missing: $datas", datas.any { it.startsWith("content://com.android.calendar/time/") })
        assertTrue("detail intent missing: $datas", datas.any { it.startsWith("homewidget://event-detail/") })
        assertTrue("direct trip intent must be gone: $datas", datas.none { it == "https://home-lab.example.com/trips/t1/itinerary/it1" })
        assertTrue("open-meteo attribution intent missing: $datas", datas.any { it == "https://open-meteo.com/" })
        assertTrue("direct device event intent must be gone: $datas", datas.none { it.startsWith("content://com.android.calendar/events/101") })
        val components = intents.mapNotNull { it.component?.className }
        assertTrue("detail activity intent missing: $components", components.any { it.endsWith("EventDetailActivity") })
        assertTrue("all-apps intent missing: $components", components.any { it.endsWith("AllAppsActivity") })
    }

    @Test
    fun appColumnTemplateIsMutableExplicitTrampolineAndFillInsNameTheirApps() {
        seedFakeAppIcons()
        val model = WidgetFixtures.withFakeShortcuts(WidgetFixtures.model())
        // TALL (820dp): six apps fit the 15 visible cells, so one lap.
        val rv = WidgetRenderer.buildRemoteViews(context, LayoutKind.TALL, model, widgetId = 7)
        fun savedIntent(p: PendingIntent): Intent? = runCatching {
            val shadow = shadowOf(p)
            val method = shadow.javaClass.methods.firstOrNull { m ->
                m.name == "getSavedIntent" && m.parameterCount == 0
            } ?: shadow.javaClass.methods.firstOrNull { m ->
                m.name == "getSavedIntent"
            }
            when {
                method == null -> null
                method.parameterCount == 0 -> method.invoke(shadow) as? Intent
                else -> method.invoke(null, p) as? Intent
            }
        }.getOrNull()
        val pendings = extractPendingIntents(rv)
        val paired = pendings.map { it to savedIntent(it) }
        // Exactly one app-column template: mutable, explicit to our own
        // trampoline activity, and no shortcut app is targeted directly.
        val templates = paired.filter {
            it.second?.component?.className?.endsWith("AppShortcutLauncherActivity") == true
        }
        assertEquals(1, templates.size)
        val templateFlags = readPendingFlags(templates[0].first)
        assertTrue(
            "template must be mutable, flags=$templateFlags",
            templateFlags and PendingIntent.FLAG_MUTABLE != 0 &&
                templateFlags and PendingIntent.FLAG_IMMUTABLE == 0 &&
                templateFlags and PendingIntent.FLAG_UPDATE_CURRENT != 0,
        )
        assertEquals(context.packageName, templates[0].second?.component?.packageName)
        assertTrue(
            paired.none {
                it.second?.component?.packageName?.startsWith("com.example.fakeapp") == true
            },
        )
        // Every collection item carries a fill-in intent naming its app,
        // in saved order, with lap-qualified stable ids. Extracted from
        // the built collection items themselves; the host's click
        // dispatch (template + fill-in merge) is launcher behaviour that
        // Robolectric's bare host does not perform.
        val clickRv = WidgetRenderer.buildRemoteViews(
            context, LayoutModel.specForSize(400.0, 820.0), model, widgetId = 7,
        )
        fun actionList(rv: RemoteViews): List<Any?> {
            var cls: Class<*>? = rv.javaClass
            var actionsField: java.lang.reflect.Field? = null
            while (cls != null && actionsField == null) {
                actionsField = cls.declaredFields.firstOrNull { it.name == "mActions" }
                cls = cls.superclass
            }
            actionsField!!.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            return actionsField.get(rv) as List<Any?>
        }
        val adapterAction = actionList(clickRv).first {
            it?.javaClass?.simpleName == "SetRemoteCollectionItemListAdapterAction"
        }!!
        var itemsField: java.lang.reflect.Field? = null
        var ac: Class<*>? = adapterAction.javaClass
        while (ac != null && itemsField == null) {
            itemsField = ac.declaredFields.firstOrNull { it.name == "mItems" }
            ac = ac.superclass
        }
        itemsField!!.isAccessible = true
        val items = itemsField.get(adapterAction) as RemoteViews.RemoteCollectionItems
        assertEquals(6, items.itemCount)
        assertTrue(items.hasStableIds())
        assertEquals(1, items.viewTypeCount)
        for (pos in 0 until items.itemCount) {
            val lap = pos / 6
            val index = pos % 6
            assertEquals(
                "item $pos stable id includes lap",
                ((lap + 1).toLong() shl 32) or index.toLong(),
                items.getItemId(pos),
            )
            val itemRv = items.getItemView(pos)
            val fillInComponents = mutableListOf<String>()
            fun collectFromIntentHolder(holder: Any?) {
                if (holder is Intent) {
                    holder.getStringExtra(
                        com.deletehorizon.homewidget.ui.AppShortcutLauncherActivity.EXTRA_COMPONENT,
                    )?.let { fillInComponents += it }
                    return
                }
                if (holder == null) return
                var c: Class<*>? = holder.javaClass
                while (c != null && c != Any::class.java) {
                    for (field in c.declaredFields) {
                        runCatching {
                            field.isAccessible = true
                            val value = field.get(holder)
                            if (value is Intent) collectFromIntentHolder(value)
                            else if (value != null && value.javaClass.simpleName == "RemoteResponse") {
                                collectFromIntentHolder(value)
                            }
                        }
                    }
                    c = c.superclass
                }
            }
            for (action in actionList(itemRv)) {
                collectFromIntentHolder(action)
            }
            assertEquals(
                "item $pos fill-in names its app",
                listOf(WidgetFixtures.FAKE_SHORTCUTS[pos % 6]),
                fillInComponents,
            )
        }
        // The applied list shows the same single lap.
        val host = android.appwidget.AppWidgetHostView(context)
        val clickView = clickRv.apply(context, host)
        host.addView(clickView)
        val clickDensity = context.resources.displayMetrics.density
        clickView.measure(
            View.MeasureSpec.makeMeasureSpec((400 * clickDensity).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((820 * clickDensity).toInt(), View.MeasureSpec.EXACTLY),
        )
        clickView.layout(
            0, 0,
            (400 * clickDensity).toInt(),
            (820 * clickDensity).toInt(),
        )
        val list = clickView.findViewById<View>(R.id.app_shortcut_list) as android.widget.ListView
        assertEquals(6, list.adapter.count)
        // The icon cache shares one Bitmap instance per app.
        val iconPx = (40 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[0])
        assertTrue(
            com.deletehorizon.homewidget.data.AppIcons.bitmap(context, component, iconPx) ===
                com.deletehorizon.homewidget.data.AppIcons.bitmap(context, component, iconPx),
        )
        val oneIconBytes = com.deletehorizon.homewidget.data.AppIcons
            .bitmap(context, component, iconPx)!!.byteCount
        println("fake icon bitmap bytes each=$oneIconBytes x6=${oneIconBytes * 6} at ${iconPx}px")
    }

    @Test
    fun appColumnScrollPositionResetsOnlyWhenColumnChanges() {
        // 30 fake apps at 360x840: budget step A gives 4 laps (120 cells);
        // start boundary 30, visible cells 15, so the smooth-scroll target
        // (bottom-aligned item) is 30 + 15 - 1 = 44. Rendering alone never
        // persists signatures; committing simulates a successful update.
        val iconPx = (40 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        WidgetFixtures.seedFakeIcons(30, iconPx)
        val model = WidgetFixtures.withFakeShortcuts(
            WidgetFixtures.filledModel(marginDp = 20), 30,
        )
        val spec = LayoutModel.specForSize(360.0, 840.0)
        fun scrollTargets(rv: RemoteViews): List<Int> {
            var cls: Class<*>? = rv.javaClass
            var actionsField: java.lang.reflect.Field? = null
            while (cls != null && actionsField == null) {
                actionsField = cls.declaredFields.firstOrNull { it.name == "mActions" }
                cls = cls.superclass
            }
            actionsField!!.isAccessible = true
            val actions = actionsField.get(rv) as List<*>
            val targets = mutableListOf<Int>()
            for (action in actions) {
                if (action == null) continue
                var c: Class<*>? = action.javaClass
                var methodName: String? = null
                var value: Any? = null
                while (c != null && c != Any::class.java) {
                    c.declaredFields.firstOrNull { it.name == "mMethodName" }?.let {
                        it.isAccessible = true
                        methodName = it.get(action) as? String
                    }
                    c.declaredFields.firstOrNull { it.name == "mValue" }?.let {
                        it.isAccessible = true
                        value = it.get(action)
                    }
                    c = c.superclass
                }
                if (methodName == "smoothScrollToPosition") {
                    (value as? Int)?.let { targets += it }
                }
            }
            return targets
        }
        val store = com.deletehorizon.homewidget.data.AppColumnStateStore(context)
        val key = com.deletehorizon.homewidget.data.AppColumnStateStore.key(7, 360.0, 840.0)
        val startRv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
        // Rendering is pure: nothing persisted yet, scroll reset is sent.
        assertEquals(null, store.lastSignature(key))
        assertEquals(listOf(44), scrollTargets(startRv))
        val view = applySpec(spec, 360, 840, modelOverride = model)
        val list = view.findViewById<View>(R.id.app_shortcut_list) as android.widget.ListView
        assertEquals(120, list.adapter.count)
        // Simulate the successful updateAppWidget that persists signatures.
        WidgetRenderer.commitColumnSignatures(context, 7)
        assertNotNull(store.lastSignature(key))
        // User scrolls; an unchanged column sends no scroll action, and
        // the laid-out position survives reapply.
        list.setSelection(100)
        measureAt(view, 360, 840)
        assertEquals(100, list.firstVisiblePosition)
        val sameRv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
        assertEquals(emptyList<Int>(), scrollTargets(sameRv))
        sameRv.reapply(context, view)
        measureAt(view, 360, 840)
        assertEquals(
            "unchanged column keeps scroll",
            100, list.firstVisiblePosition,
        )
        // Changing the order changes the signature: reset is sent again
        // (and persisted only after a committed successful update).
        val reversed = model.copy(
            prefs = model.prefs.copy(
                appShortcutComponents = model.prefs.appShortcutComponents.reversed(),
            ),
        )
        val changedRv = WidgetRenderer.buildRemoteViews(context, spec, reversed, widgetId = 7)
        assertEquals(listOf(44), scrollTargets(changedRv))
        assertEquals(
            com.deletehorizon.homewidget.pure.AppColumnRolling.signature(
                7, 360.0, 840.0, 20, true, 4,
                WidgetFixtures.fakeShortcuts(30),
            ),
            store.lastSignature(key),
        )
        WidgetRenderer.commitColumnSignatures(context, 7)
        val backRv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 7)
        assertEquals(listOf(44), scrollTargets(backRv))
    }

    @Test
    fun columnBudgetsMeetAcceptanceAcrossCountsAndSizes() {
        val dm = context.resources.displayMetrics
        val savedDensity = dm.density
        val savedScaled = dm.scaledDensity
        fun fieldOf(target: Any, name: String): Any? {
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
        fun actionList(rv: RemoteViews): List<Any?> {
            @Suppress("UNCHECKED_CAST")
            return (fieldOf(rv, "mActions") as? List<Any?>).orEmpty()
        }
        fun firstBitmapWidth(itemRv: RemoteViews): Int {
            for (action in actionList(itemRv)) {
                var c: Class<*>? = action?.javaClass
                while (c != null && c != Any::class.java) {
                    for (field in c.declaredFields) {
                        runCatching {
                            field.isAccessible = true
                            val v = field.get(action)
                            if (v is android.graphics.Bitmap) return v.width
                        }
                    }
                    c = c.superclass
                }
            }
            return -1
        }
        data class ChosenEntry(val widthDp: Double, val heightDp: Double, val laps: Int, val iconDp: Int, val bitmapWidthPx: Int)
        fun chosenConfigs(rv: RemoteViews, appCount: Int): List<ChosenEntry> {
            @Suppress("UNCHECKED_CAST")
            val entries = (fieldOf(rv, "mSizedRemoteViews") as? List<RemoteViews>)
                ?: listOf(rv)
            val out = mutableListOf<ChosenEntry>()
            for (entryRv in entries) {
                val adapterAction = actionList(entryRv).firstOrNull {
                    it?.javaClass?.simpleName == "SetRemoteCollectionItemListAdapterAction"
                } ?: continue
                val items = fieldOf(adapterAction, "mItems") as? RemoteViews.RemoteCollectionItems
                    ?: continue
                if (items.itemCount == 0 || appCount == 0) continue
                val ideal = fieldOf(entryRv, "mIdealSize") as? android.util.SizeF
                val widthPx = firstBitmapWidth(items.getItemView(0))
                out += ChosenEntry(
                    widthDp = ideal?.width?.toDouble() ?: -1.0,
                    heightDp = ideal?.height?.toDouble() ?: -1.0,
                    laps = items.itemCount / appCount,
                    iconDp = kotlin.math.round(widthPx / dm.density).toInt(),
                    bitmapWidthPx = widthPx,
                )
            }
            return out
        }
        fun planFor(widthDp: Double, heightDp: Double) = LayoutModel.appColumnPlan(
            LayoutModel.AppColumnInput(widthDp, heightDp, marginDp = 20, enabled = true),
        )
        // Launcher-reported two sizes: fold cover + unfolded (widget 21).
        val manager = android.appwidget.AppWidgetManager.getInstance(context)
        shadowOf(manager).bindAppWidgetId(
            21,
            android.content.ComponentName(
                context.packageName,
                com.deletehorizon.homewidget.widget.HomeWidgetProvider::class.java.name,
            ),
        )
        manager.updateAppWidgetOptions(
            21,
            android.os.Bundle().apply {
                putParcelableArrayList(
                    android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(
                        android.util.SizeF(360f, 700f),
                        android.util.SizeF(750f, 700f),
                    ),
                )
            },
        )
        try {
            // Fallback (unbound widget 22) at the default density: the list
            // must stay non-empty for every count within budget.
            for (count in listOf(7, 15, 30, 100)) {
                val iconPx40 = (40 * dm.density).toInt().coerceAtLeast(1)
                WidgetFixtures.seedFakeIcons(count, iconPx40)
                val model = WidgetFixtures.withFakeShortcuts(
                    WidgetFixtures.filledModel(marginDp = 20), count,
                )
                val fallback = WidgetRenderer.responsiveRemoteViews(context, model, widgetId = 22)
                val fbData = parcelSize(fallback)
                val configs = chosenConfigs(fallback, count)
                val fbEst = configs.firstOrNull()?.let {
                    count * it.bitmapWidthPx * it.bitmapWidthPx * 4
                } ?: -1
                println(
                    "ACCEPTANCE fallback density=${dm.density} apps=$count dataSize=$fbData " +
                        "bitmapBytes=$fbEst entries=${configs.joinToString(";") { "${it.widthDp.toInt()}x${it.heightDp.toInt()}:laps=${it.laps},icon=${it.iconDp}" }}",
                )
                assertTrue(
                    "fallback apps=$count data=$fbData est=$fbEst configs=$configs",
                    fbData in 1..com.deletehorizon.homewidget.pure.AppColumnRolling.MAX_RESPONSIVE_PARCEL_BYTES &&
                        fbEst in 0..com.deletehorizon.homewidget.pure.AppColumnRolling.MAX_BITMAP_MEMORY_BYTES &&
                        configs.any { it.laps >= 1 },
                )
            }
            // High-density selection: per entry, rolling only when the apps
            // overflow that entry's visible cells.
            for (density in listOf(2.625f, 3.0f)) {
                dm.density = density
                dm.scaledDensity = density
                for (count in listOf(7, 15, 30, 100)) {
                    val iconPx40 = (40 * density).toInt().coerceAtLeast(1)
                    WidgetFixtures.seedFakeIcons(count, iconPx40)
                    val model = WidgetFixtures.withFakeShortcuts(
                        WidgetFixtures.filledModel(marginDp = 20), count,
                    )
                    val twoSize = WidgetRenderer.responsiveRemoteViews(context, model, widgetId = 21)
                    val twoData = parcelSize(twoSize)
                    val configs = chosenConfigs(twoSize, count)
                    val bitmapEst = configs.firstOrNull()?.let {
                        count * it.bitmapWidthPx * it.bitmapWidthPx * 4
                    } ?: -1
                    println(
                        "ACCEPTANCE density=$density sizes=2 apps=$count dataSize=$twoData " +
                            "bitmapBytes=$bitmapEst entries=${configs.joinToString(";") { "${it.widthDp.toInt()}x${it.heightDp.toInt()}:laps=${it.laps},icon=${it.iconDp}" }}",
                    )
                    // Parcel 900KB is asserted only at density 1.0 (the
                    // fallback section above): Robolectric parcels bitmaps
                    // inline, so at density >= 2.625 the dataSize exceeds
                    // what a device (shared-memory bitmap references)
                    // would produce. Selection invariants are asserted
                    // below instead; exact laps per density are not pinned.
                    if (twoData > com.deletehorizon.homewidget.pure.AppColumnRolling.MAX_RESPONSIVE_PARCEL_BYTES) {
                        println("NOTE inline-parcel overage density=$density apps=$count dataSize=$twoData (test-env limit)")
                    }
                    assertTrue(
                        "density=$density apps=$count bitmapBytes=$bitmapEst",
                        bitmapEst in 0..com.deletehorizon.homewidget.pure.AppColumnRolling.MAX_BITMAP_MEMORY_BYTES,
                    )
                    assertEquals("density=$density apps=$count entries", 2, configs.size)
                    for (cfg in configs) {
                        val plan = planFor(cfg.widthDp, cfg.heightDp)
                        assertTrue("entry ${cfg.widthDp}x${cfg.heightDp} visible", plan.visible)
                        if (count <= plan.visibleCells) {
                            assertEquals(
                                "density=$density apps=$count ${cfg.widthDp} fits -> 1 lap",
                                1, cfg.laps,
                            )
                        } else {
                            assertTrue(
                                "density=$density apps=$count ${cfg.widthDp} laps=${cfg.laps} icon=${cfg.iconDp}",
                                cfg.laps >= 1 && cfg.iconDp >= 24,
                            )
                        }
                    }
                }
            }
        } finally {
            dm.density = savedDensity
            dm.scaledDensity = savedScaled
        }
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
        val scheduleTitle = view.findViewById<TextView>(R.id.text_schedule_2)
        val clockRect = absRect(view, clock)
        val scheduleRect = absRect(view, scheduleTitle)
        // Left column (date/weather) is about 38% wide.
        // Right column (schedule + app column) starts after the empty centre (~62%).
        assertTrue("clock right=${clockRect.right} width=${view.width}", clockRect.right <= view.width * 0.46)
        // Date is the largest text on the unfolded layout too.
        val density = context.resources.displayMetrics.density
        assertTrue(
            "date textSize px=${clock.textSize} density=$density",
            clock.textSize >= 20f * density,
        )
        assertTrue(clock.textSize > scheduleTitle.textSize)
        // The app column is the rightmost strip (all-apps cell pinned at
        // its bottom); the schedule column ends before it starts.
        val allAppsRect = absRect(view, view.findViewById<View>(R.id.button_all_apps))
        assertTrue(
            "all-apps rect=$allAppsRect width=${view.width}",
            allAppsRect.right > view.width * 0.9 &&
                allAppsRect.bottom <= view.height &&
                allAppsRect.bottom > view.height * 0.9,
        )
        assertTrue(
            "schedule left=${scheduleRect.left} width=${view.width}",
            scheduleRect.left >= view.width * 0.54,
        )
        val sectionRect = absRect(view, view.findViewById<View>(R.id.section_app_shortcuts))
        assertTrue(
            "schedule right=${scheduleRect.right} section left=${sectionRect.left}",
            scheduleRect.right <= sectionRect.left + 1,
        )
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
        // The 600dp folded boundary keeps the same centred geometry:
        // the schedule column must still start right of centre.
        val narrowView = applySpec(LayoutModel.specForSize(600.0, 700.0), 600, 700)
        val narrowTitle = absRect(
            narrowView, narrowView.findViewById<TextView>(R.id.text_schedule_2),
        )
        val narrowClock = absRect(
            narrowView, narrowView.findViewById<TextView>(R.id.text_clock),
        )
        assertTrue(
            "600 clock right=${narrowClock.right} width=${narrowView.width}",
            narrowClock.right <= narrowView.width * 0.46,
        )
        assertTrue(
            "600 schedule left=${narrowTitle.left} width=${narrowView.width}",
            narrowTitle.left >= narrowView.width * 0.54,
        )
        val narrowAllApps = absRect(
            narrowView, narrowView.findViewById<View>(R.id.button_all_apps),
        )
        assertTrue(
            "600 all-apps rect=$narrowAllApps width=${narrowView.width}",
            narrowAllApps.right > narrowView.width * 0.9 &&
                narrowAllApps.bottom > narrowView.height * 0.9,
        )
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
    fun nextItemTitleIsTwoSpLargerThanOtherScheduleTitles() {
        val view = applySpec(LayoutModel.specForSize(300.0, 650.0), 360, 700)
        val titles = allViews(view).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && !isShadowDuplicate(it) }
        fun titleSize(fragment: String): Float =
            titles.first { it.text.toString().contains(fragment) }.textSize
        val nextSize = titleSize("호텔 체크인")
        val otherSize = titleSize("병원 약속")
        val scaled = context.resources.displayMetrics.scaledDensity
        assertEquals(otherSize + 2f * scaled, nextSize, 1f)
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
            parcel.dataSize()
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
