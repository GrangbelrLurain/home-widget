package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.pure.ItineraryItem
import com.deletehorizon.homewidget.pure.MapLinks
import com.deletehorizon.homewidget.pure.MapSearchEntry
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.ui.EventDetailActivity
import com.deletehorizon.homewidget.widget.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class EventDetailMapSearchTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val today: LocalDate = WidgetFixtures.TODAY
    private val baseUrl = "https://home-lab.example.com"

    private fun naverEntry(keyword: String) = MapSearchEntry(
        type = "NAVER_MAP",
        label = "네이버 지도",
        keyword = keyword,
        href = "https://map.naver.com/p/search/${MapLinks.encode(keyword)}",
        appHref = "nmap://search?query=${MapLinks.encode(keyword)}&appname=com.deletehorizon.homewidget",
    )

    private fun googleEntry(keyword: String) = MapSearchEntry(
        type = "GOOGLE_MAP",
        label = "구글 지도",
        keyword = keyword,
        href = "https://www.google.com/maps/search/?api=1&query=${MapLinks.encode(keyword)}",
        appHref = null,
    )

    private fun searches(vararg keywords: String): List<MapSearchEntry> =
        keywords.flatMap { listOf(naverEntry(it), googleEntry(it)) }

    private fun itin(
        id: String,
        title: String,
        place: String? = "가상의 장소",
        dayOffset: Long = 0,
        lat: Double? = null,
        lng: Double? = null,
        mapUrl: String? = null,
        mapSearches: List<MapSearchEntry>? = null,
    ) = ItineraryItem(
        id = id, tripId = "tt", tripTitle = "겨울 여행", title = title,
        date = today.plusDays(dayOffset), startTime = LocalTime.of(15, 0),
        placeName = place,
        url = "https://home-lab.example.com/trips/tt/itinerary/$id",
        address = if (lat != null) "서울시 가상의로 12" else null,
        lat = lat, lng = lng, mapUrl = mapUrl,
        mapSearches = mapSearches,
    )

    private fun annotated(
        itinerary: List<ItineraryItem>,
    ): List<ScheduleLogic.Annotated> = ScheduleLogic.annotate(
        ScheduleLogic.merge(itinerary, emptyList(), today = today),
        WidgetFixtures.NOW,
    )

    private fun openDetail(targetId: String, items: List<ScheduleLogic.Annotated>): EventDetailActivity {
        val target = items.first { it.item.itineraryId == targetId }.item
        val intent = WidgetIntents.eventDetailIntent(context, target)
        val activity = Robolectric.buildActivity(EventDetailActivity::class.java, intent)
            .create().start().resume().get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return activity
    }

    private fun text(activity: EventDetailActivity, id: Int): String =
        activity.findViewById<TextView>(id).text.toString()

    private fun vis(activity: EventDetailActivity, id: Int): Int =
        activity.findViewById<View>(id).visibility

    private fun searchRows(activity: EventDetailActivity): List<ViewGroup> {
        val container = activity.findViewById<LinearLayout>(R.id.container_map_searches)
        return (0 until container.childCount).map { container.getChildAt(it) as ViewGroup }
    }

    private fun rowKeyword(row: ViewGroup): TextView = row.getChildAt(0) as TextView

    private fun rowButtons(row: ViewGroup): List<Button> =
        (1 until row.childCount).map { row.getChildAt(it) as Button }

    private fun layoutDecor(activity: EventDetailActivity, wPx: Int = 720, hPx: Int = 1280) {
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, wPx, hPx)
        activity.updateSheetHeight()
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, wPx, hPx)
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun registerSchemeHandler(scheme: String, pkg: String) {
        val shadowPm = shadowOf(context.packageManager)
        val component = ComponentName(pkg, "$pkg.MapActivity")
        shadowPm.addActivityIfNotPresent(component)
        val filter = IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addCategory(Intent.CATEGORY_BROWSABLE)
            addDataScheme(scheme)
        }
        shadowPm.addIntentFilterForActivity(component, filter)
    }

    // ---- display combinations ----

    @Test
    fun searchesShownGroupedAndNameSearchHiddenWithoutCoords() {
        val item = itin(
            "s1", "산책",
            mapSearches = searches("가상의 산길 공원", "가상의 바닷가 카페"),
        )
        val items = annotated(listOf(item))
        val activity = openDetail("s1", items)

        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_searches))
        assertEquals("지도 검색어", text(activity, R.id.detail_map_searches_title))
        // The plan's own name-search buttons are replaced by the section.
        assertEquals(View.GONE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.GONE, vis(activity, R.id.row_route_buttons))

        val rows = searchRows(activity)
        assertEquals(2, rows.size)
        assertEquals("가상의 산길 공원", rowKeyword(rows[0]).text.toString())
        assertEquals("가상의 바닷가 카페", rowKeyword(rows[1]).text.toString())
        for (row in rows) {
            assertEquals(
                listOf("네이버", "구글"),
                rowButtons(row).map { it.text.toString() },
            )
        }
        assertEquals(
            "네이버 지도에서 가상의 산길 공원 검색",
            rowButtons(rows[0])[0].contentDescription,
        )
        assertEquals(
            "구글 지도에서 가상의 바닷가 카페 검색",
            rowButtons(rows[1])[1].contentDescription,
        )
    }

    @Test
    fun emptyListHidesSearchSectionAndNameSearch() {
        val item = itin("s1", "박물관", mapSearches = emptyList())
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(0, searchRows(activity).size)
        // Even though a place exists, no name-search buttons either.
        assertEquals(View.GONE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.GONE, vis(activity, R.id.row_route_buttons))
    }

    @Test
    fun absentFieldKeepsNameSearchButtons() {
        val item = itin("s1", "박물관", mapSearches = null)
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(
            "네이버에서 검색",
            activity.findViewById<Button>(R.id.button_naver_map).text.toString(),
        )
        assertEquals(
            "구글에서 검색",
            activity.findViewById<Button>(R.id.button_google_map).text.toString(),
        )
    }

    @Test
    fun coordinatesKeepRouteAndMapButtonsAndAddSearches() {
        val item = itin(
            "s1", "호텔 체크인", lat = 37.5665, lng = 126.9780,
            mapSearches = searches("가상의 산길 공원"),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_route_buttons))
        assertEquals(
            "네이버 지도",
            activity.findViewById<Button>(R.id.button_naver_map).text.toString(),
        )
        assertEquals(
            "구글 지도",
            activity.findViewById<Button>(R.id.button_google_map).text.toString(),
        )
        assertEquals(
            "네이버 길찾기",
            activity.findViewById<Button>(R.id.button_naver_route).text.toString(),
        )
        assertEquals(
            "구글 길찾기",
            activity.findViewById<Button>(R.id.button_google_route).text.toString(),
        )
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_searches))
        assertEquals(1, searchRows(activity).size)
    }

    @Test
    fun coordinatesWithEmptyListKeepButtonsWithoutSection() {
        val item = itin(
            "s1", "호텔 체크인", lat = 37.5665, lng = 126.9780,
            mapSearches = emptyList(),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_route_buttons))
    }

    @Test
    fun storedLinkKeepsMapButtonsAndAddsSearches() {
        val item = itin(
            "s1", "호텔 체크인",
            mapUrl = "https://map.naver.com/p/search/x",
            mapSearches = searches("가상의 산길 공원"),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(
            "네이버 지도",
            activity.findViewById<Button>(R.id.button_naver_map).text.toString(),
        )
        assertEquals(View.GONE, vis(activity, R.id.row_route_buttons))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_searches))
    }

    // ---- paging, scrolling, sizing ----

    @Test
    fun pagingRebuildsSearchRowsWithoutLeftovers() {
        val withSearches = itin(
            "s1", "첫 일정",
            mapSearches = searches("가상의 산길 공원", "가상의 바닷가 카페"),
        )
        val without = itin("s2", "둘째 일정", dayOffset = 1, mapSearches = null)
        val items = annotated(listOf(withSearches, without))
        val activity = openDetail("s1", items)
        assertEquals(2, searchRows(activity).size)

        activity.findViewById<Button>(R.id.button_next_detail).performClick()
        assertEquals("둘째 일정", text(activity, R.id.detail_title))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(0, searchRows(activity).size)
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))

        activity.findViewById<Button>(R.id.button_prev_detail).performClick()
        assertEquals("첫 일정", text(activity, R.id.detail_title))
        assertEquals(2, searchRows(activity).size)
        assertEquals("가상의 산길 공원", rowKeyword(searchRows(activity)[0]).text.toString())
    }

    @Test
    fun swipeStartingOnSearchButtonNavigatesWithoutOpeningIt() {
        val withSearches = itin("s1", "첫 일정", mapSearches = searches("가상의 산길 공원"))
        val without = itin("s2", "둘째 일정", dayOffset = 1, mapSearches = emptyList())
        val items = annotated(listOf(withSearches, without))
        val activity = openDetail("s1", items)
        assertEquals(1, searchRows(activity).size)
        layoutDecor(activity)

        // Start the swipe on the search button itself: the sheet must
        // navigate and the button must not also be clicked.
        fun absCenter(v: View): Pair<Float, Float> {
            var x = v.left + v.width / 2
            var y = v.top + v.height / 2
            var p = v.parent as? View
            while (p != null) {
                x += p.left
                y += p.top
                p = p.parent as? View
            }
            return x.toFloat() to y.toFloat()
        }
        val (cx, cy) = absCenter(rowButtons(searchRows(activity)[0])[0])
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, cx, cy, 0)
        val move = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_MOVE, cx - 50f, cy, 0)
        val up = MotionEvent.obtain(downTime, downTime + 100, MotionEvent.ACTION_UP, cx - 100f, cy, 0)
        try {
            activity.dispatchTouchEvent(down)
            activity.dispatchTouchEvent(move)
            activity.dispatchTouchEvent(up)
        } finally {
            down.recycle(); move.recycle(); up.recycle()
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals("둘째 일정", text(activity, R.id.detail_title))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(0, searchRows(activity).size)
        assertEquals(View.GONE, vis(activity, R.id.row_map_buttons))
        assertNull(
            "search button under the swipe must not have been clicked",
            shadowOf(activity).peekNextStartedActivity(),
        )
    }

    @Test
    fun tenEntriesStayScrollableInsideTheSheet() {
        val keywords = (1..5).map { "가상의 검색어 $it" }
        val item = itin("s1", "긴 목록", mapSearches = searches(*keywords.toTypedArray()))
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(5, searchRows(activity).size)
        layoutDecor(activity, 720, 500)
        val scroll = activity.findViewById<android.widget.ScrollView>(R.id.detail_scroll)
        assertTrue(
            "content(${scroll.getChildAt(0).height}) must exceed viewport(${scroll.height})",
            scroll.getChildAt(0).height > scroll.height,
        )
        assertTrue(scroll.canScrollVertically(1))
    }

    @Test
    fun longKeywordIsTwoLinesEllipsizedAndButtonsKeepTouchHeight() {
        val longKeyword = "가".repeat(60)
        val item = itin("s1", "긴 검색어", mapSearches = searches(longKeyword))
        val activity = openDetail("s1", annotated(listOf(item)))
        layoutDecor(activity)
        val row = searchRows(activity).single()
        val keywordView = rowKeyword(row)
        assertEquals(2, keywordView.maxLines)
        assertEquals(android.text.TextUtils.TruncateAt.END, keywordView.ellipsize)
        val density = activity.resources.displayMetrics.density
        val min48 = (48 * density).toInt()
        for (button in rowButtons(row)) {
            assertTrue(
                "button height=${button.height} must be >= 48dp($min48)",
                button.height >= min48,
            )
            assertTrue(button.minimumHeight >= min48)
            assertEquals(1, button.maxLines)
        }
        // The keyword column takes the slack; buttons are not squeezed away.
        assertTrue(rowButtons(row).all { it.width > 0 })
    }

    @Test
    fun storedLinkWithEmptyListKeepsMapButtonsWithoutSection() {
        val item = itin(
            "s1", "호텔 체크인",
            mapUrl = "https://map.naver.com/p/search/x",
            mapSearches = emptyList(),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(
            "네이버 지도",
            activity.findViewById<Button>(R.id.button_naver_map).text.toString(),
        )
    }

    @Test
    fun coordinatesWithAbsentFieldKeepButtonsWithoutSection() {
        val item = itin(
            "s1", "호텔 체크인", lat = 37.5665, lng = 126.9780, mapSearches = null,
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.GONE, vis(activity, R.id.row_map_searches))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_route_buttons))
    }

    @Test
    fun searchesWithoutAnyPlaceStillShowSection() {
        val item = itin(
            "s1", "자유 일정", place = null,
            mapSearches = searches("가상의 공원"),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_searches))
        assertEquals(1, searchRows(activity).size)
        assertEquals(View.GONE, vis(activity, R.id.row_map_buttons))
    }

    @Test
    fun normalWidthKeepsButtonsBesideKeyword() {
        val item = itin("s1", "산책", mapSearches = searches("가상의 공원"))
        val activity = openDetail("s1", annotated(listOf(item)))
        val density = activity.resources.displayMetrics.density
        layoutDecor(activity, (360 * density).toInt(), 1280)
        val row = searchRows(activity).single()
        val keyword = rowKeyword(row)
        assertTrue("keyword width=${keyword.width}", keyword.width > 0)
        val buttons = rowButtons(row)
        // Same line as the keyword, pushed to the row's right edge.
        assertTrue(
            "button top=${buttons[0].top} keyword bottom=${keyword.bottom}",
            buttons[0].top < keyword.bottom,
        )
        assertTrue(
            "last button right=${buttons.last().right} row width=${row.width}",
            buttons.last().right <= row.width && buttons.last().right >= row.width - 2,
        )
    }

    @Test
    fun threeButtonsWrapBelowKeywordOnNarrowSheet() {
        val keyword = "가상의 공원"
        val kakao = MapSearchEntry(
            "KAKAO_MAP", "카카오 지도", keyword, "https://example.com/search?q=x", null,
        )
        val item = itin(
            "s1", "산책",
            mapSearches = listOf(naverEntry(keyword), googleEntry(keyword), kakao),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        val density = activity.resources.displayMetrics.density
        layoutDecor(activity, (300 * density).toInt(), 1280)
        val row = searchRows(activity).single()
        val keywordView = rowKeyword(row)
        assertTrue("keyword width=${keywordView.width}", keywordView.width > 0)
        val buttons = rowButtons(row)
        assertEquals(listOf("네이버", "구글", "카카오"), buttons.map { it.text.toString() })
        assertTrue(
            "first button top=${buttons[0].top} must be below keyword bottom=${keywordView.bottom}",
            buttons[0].top >= keywordView.bottom,
        )
        for (button in buttons) {
            assertTrue(button.left >= 0 && button.right <= row.width)
        }
    }

    @Test
    fun largeFontAt320dpKeepsKeywordVisibleAndButtonsInsideRow() {
        val item = itin(
            "s1", "산책",
            mapSearches = searches("가상의 산길 공원", "가상의 바닷가 카페"),
        )
        val activity = openDetail("s1", annotated(listOf(item)))
        // Scale every inflated text size by 1.5 (as the font-1.5
        // screenshot variant does), then lay out at 320dp wide: the
        // rows must re-flow, never squeeze the keyword to zero or push
        // a button outside the row.
        fun scale(v: View) {
            if (v is TextView) {
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * 1.5f)
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) scale(v.getChildAt(i))
        }
        scale(activity.window.decorView)
        val density = activity.resources.displayMetrics.density
        layoutDecor(activity, (320 * density).toInt(), 1280)
        assertEquals(2, searchRows(activity).size)
        for (row in searchRows(activity)) {
            val keywordView = rowKeyword(row)
            assertTrue("keyword width=${keywordView.width}", keywordView.width > 0)
            assertTrue(keywordView.right <= row.width)
            for (button in rowButtons(row)) {
                assertTrue(
                    "button ${button.left}..${button.right} outside row width=${row.width}",
                    button.left >= 0 && button.right <= row.width,
                )
            }
        }
    }

    @Test
    fun tenDistinctKeywordsScroll() {
        val entries = (1..10).map { naverEntry("가상의 검색어 $it") }
        val item = itin("s1", "긴 목록", mapSearches = entries)
        val activity = openDetail("s1", annotated(listOf(item)))
        assertEquals(10, searchRows(activity).size)
        layoutDecor(activity, 720, 500)
        val scroll = activity.findViewById<android.widget.ScrollView>(R.id.detail_scroll)
        assertTrue(
            "content(${scroll.getChildAt(0).height}) must exceed viewport(${scroll.height})",
            scroll.getChildAt(0).height > scroll.height,
        )
        assertTrue(scroll.canScrollVertically(1))
    }

    // ---- opening ----

    @Test
    fun opensAppHrefWhenItsAppIsInstalled() {
        registerSchemeHandler("nmap", "com.example.nmap")
        registerSchemeHandler("https", "com.example.browser")
        val item = itin("s1", "산책", mapSearches = searches("가상의 산길 공원"))
        val activity = openDetail("s1", annotated(listOf(item)))
        rowButtons(searchRows(activity)[0])[0].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertTrue("started=${started.data}", started.data.toString().startsWith("nmap://search"))
    }

    @Test
    fun fallsBackToHrefWhenStartingAppHrefFails() {
        // No resolveActivity pre-check any more: candidates are started
        // in order and a failed start (no app can handle it) falls
        // through to the href, exactly like the existing map buttons.
        val item = itin("s1", "산책", mapSearches = searches("가상의 산길 공원"))
        val activity = openDetail("s1", annotated(listOf(item)))
        val entry = item.mapSearches!!.first()
        val attempts = mutableListOf<String>()
        activity.openMapSearch(entry) { intent ->
            attempts += intent.data.toString()
            if (intent.data.toString().startsWith("nmap:")) {
                throw android.content.ActivityNotFoundException()
            }
            activity.startActivity(intent)
        }
        assertEquals(
            listOf(
                entry.appHref,
                "https://map.naver.com/p/search/${MapLinks.encode("가상의 산길 공원")}",
            ),
            attempts,
        )
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(
            "https://map.naver.com/p/search/${MapLinks.encode("가상의 산길 공원")}",
            started.data.toString(),
        )
        // The tab order entry (external trip button) still sits below the
        // map buttons and the search section.
        val content = activity.findViewById<ViewGroup>(R.id.detail_content)
        val searchIndex = content.indexOfChild(activity.findViewById<View>(R.id.row_map_searches))
        val externalIndex = content.indexOfChild(activity.findViewById<View>(R.id.button_open_external))
        assertTrue("search=$searchIndex external=$externalIndex", searchIndex in 0 until externalIndex)
    }

    @Test
    fun allStartsFailingShowsToastAndStartsNothing() {
        val item = itin("s1", "산책", mapSearches = searches("가상의 산길 공원"))
        val activity = openDetail("s1", annotated(listOf(item)))
        val entry = item.mapSearches!!.first()
        activity.openMapSearch(entry) {
            throw android.content.ActivityNotFoundException()
        }
        assertNull(shadowOf(activity).peekNextStartedActivity())
        assertEquals(
            "지도 앱을 열 수 없습니다",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast(),
        )
    }

    @Test
    fun googleEntryWithoutAppHrefOpensHref() {
        registerSchemeHandler("https", "com.example.browser")
        val item = itin("s1", "산책", mapSearches = searches("가상의 산길 공원"))
        val activity = openDetail("s1", annotated(listOf(item)))
        rowButtons(searchRows(activity)[0])[1].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertTrue(
            "started=${started.data}",
            started.data.toString().startsWith("https://www.google.com/maps/search/"),
        )
    }

    @Test
    fun disallowedAppHrefSchemeIsRejectedAtOpenTime() {
        // A javascript: handler really is installed, yet the entry must
        // still refuse it and open the https href instead.
        registerSchemeHandler("javascript", "com.example.script")
        registerSchemeHandler("https", "com.example.browser")
        // Hand-built past the parser: open-time checks must still refuse it.
        val badEntry = MapSearchEntry(
            type = "NAVER_MAP", label = "네이버 지도", keyword = "가상의 공원",
            href = "https://map.naver.com/p/search/x",
            appHref = "javascript:alert(1)",
        )
        val item = itin("s1", "산책", mapSearches = listOf(badEntry))
        val activity = openDetail("s1", annotated(listOf(item)))
        rowButtons(searchRows(activity)[0])[0].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals("https://map.naver.com/p/search/x", started.data.toString())
    }

    @Test
    fun intentSchemeAppHrefIsRejectedAtOpenTime() {
        registerSchemeHandler("intent", "com.example.intent")
        registerSchemeHandler("https", "com.example.browser")
        val badEntry = MapSearchEntry(
            type = "NAVER_MAP", label = "네이버 지도", keyword = "가상의 공원",
            href = "https://map.naver.com/p/search/x",
            appHref = "intent://x#Intent;scheme=https;end",
        )
        val item = itin("s1", "산책", mapSearches = listOf(badEntry))
        val activity = openDetail("s1", annotated(listOf(item)))
        rowButtons(searchRows(activity)[0])[0].performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals("https://map.naver.com/p/search/x", started.data.toString())
    }

    @Test
    fun nothingOpenableStartsNoIntent() {
        // tel/javascript/intent handlers really are installed, yet a
        // tel: appHref and an nmap: href (href must be https) are both
        // refused at open time, so nothing starts at all.
        registerSchemeHandler("tel", "com.example.dialer")
        registerSchemeHandler("javascript", "com.example.script")
        registerSchemeHandler("intent", "com.example.intent")
        registerSchemeHandler("nmap", "com.example.nmap")
        val badEntry = MapSearchEntry(
            type = "NAVER_MAP", label = "네이버 지도", keyword = "가상의 공원",
            href = "nmap://search?query=x",
            appHref = "tel:123",
        )
        val item = itin("s1", "산책", mapSearches = listOf(badEntry))
        val activity = openDetail("s1", annotated(listOf(item)))
        rowButtons(searchRows(activity)[0])[0].performClick()
        assertNull(shadowOf(activity).peekNextStartedActivity())
        assertEquals(
            "지도 앱을 열 수 없습니다",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast(),
        )
    }
}
