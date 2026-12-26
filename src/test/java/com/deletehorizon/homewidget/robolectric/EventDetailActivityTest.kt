package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.pure.DeviceEventRaw
import com.deletehorizon.homewidget.pure.ItineraryItem
import com.deletehorizon.homewidget.pure.KST
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.ui.EventDetailActivity
import com.deletehorizon.homewidget.widget.WidgetIntents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
class EventDetailActivityTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val today: LocalDate = WidgetFixtures.TODAY
    private val baseUrl = "https://home-lab.example.com"

    private fun coordsItin() = ItineraryItem(
        id = "d1", tripId = "tt", tripTitle = "겨울 여행", title = "호텔 체크인",
        date = today, startTime = LocalTime.of(15, 0), placeName = "서울 호텔",
        url = "https://home-lab.example.com/trips/tt/itinerary/d1",
        address = "서울시 가상의로 12", lat = 37.5665, lng = 126.9780, mapUrl = null,
    )

    private fun nameOnlyItin() = ItineraryItem(
        id = "d2", tripId = "tt", tripTitle = "겨울 여행", title = "박물관 관람",
        date = today.plusDays(1), startTime = LocalTime.of(11, 0), placeName = "국립박물관",
        url = "https://home-lab.example.com/trips/tt/itinerary/d2",
    )

    private fun deviceEvent(
        id: Long = 401,
        title: String = "팀 회의",
        dayOffset: Long = 0,
        hour: Int = 13,
        location: String? = "회의실",
    ) = DeviceEventRaw(
        id, title,
        today.plusDays(dayOffset).atTime(hour, 0).atZone(KST).toInstant(),
        today.plusDays(dayOffset).atTime(hour + 1, 0).atZone(KST).toInstant(),
        false, 7, null, 1, 1, location,
    )

    private fun annotated(
        itinerary: List<ItineraryItem>,
        devices: List<DeviceEventRaw>,
    ): List<ScheduleLogic.Annotated> = ScheduleLogic.annotate(
        ScheduleLogic.merge(itinerary, devices, today = today),
        WidgetFixtures.NOW,
    )

    private fun openDetail(
        target: com.deletehorizon.homewidget.pure.UnifiedScheduleItem,
        items: List<ScheduleLogic.Annotated>,
    ): EventDetailActivity {
        val intent = WidgetIntents.eventDetailIntent(context, target)
        val activity = Robolectric.buildActivity(EventDetailActivity::class.java, intent)
            .create().start().resume().get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        return activity
    }

    private fun text(activity: EventDetailActivity, id: Int): String =
        activity.findViewById<TextView>(id).text.toString()

    private fun buttonText(activity: EventDetailActivity, id: Int): String =
        activity.findViewById<Button>(id).text.toString()

    private fun vis(activity: EventDetailActivity, id: Int): Int =
        activity.findViewById<View>(id).visibility

    @Test
    fun manifestFlagsAndTransparentTheme() {
        val info = context.packageManager.getActivityInfo(
            ComponentName(context.packageName, EventDetailActivity::class.java.name),
            0,
        )
        assertTrue(info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertEquals(false, info.exported)
        val activity = openDetail(
            ScheduleLogic.toUnified(coordsItin()),
            annotated(listOf(coordsItin()), emptyList()),
        )
        val bg = activity.window.decorView.background
        // Translucent theme: the window itself paints nothing opaque.
        assertTrue("window bg=$bg", bg == null || bg.alpha == 0)
    }

    @Test
    fun coordsDetailShowsAllFieldsAndMapButtons() {
        val activity = openDetail(
            ScheduleLogic.toUnified(coordsItin()),
            annotated(listOf(coordsItin()), emptyList()),
        )
        assertEquals("오늘", text(activity, R.id.detail_date))
        assertEquals("15:00 - 16:00", text(activity, R.id.detail_time))
        assertEquals("호텔 체크인", text(activity, R.id.detail_title))
        assertEquals("겨울 여행", text(activity, R.id.detail_trip))
        assertEquals("서울 호텔", text(activity, R.id.detail_place))
        assertEquals("서울시 가상의로 12", text(activity, R.id.detail_address))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_detail_trip))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_detail_address))
        assertEquals("1 / 1", text(activity, R.id.detail_position))
        assertEquals("네이버 지도", buttonText(activity, R.id.button_naver_map))
        assertEquals("구글 지도", buttonText(activity, R.id.button_google_map))
        assertEquals("네이버 길찾기", buttonText(activity, R.id.button_naver_route))
        assertEquals("구글 길찾기", buttonText(activity, R.id.button_google_route))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.VISIBLE, vis(activity, R.id.row_route_buttons))
        assertEquals("여행 일정 열기", buttonText(activity, R.id.button_open_external))

        activity.findViewById<Button>(R.id.button_google_map).performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertTrue(
            "google intent=${started.data}",
            started.data.toString().startsWith("https://www.google.com/maps/search/"),
        )
    }

    @Test
    fun nameOnlyDetailUsesSearchButtons() {
        val activity = openDetail(
            ScheduleLogic.toUnified(nameOnlyItin()),
            annotated(listOf(nameOnlyItin()), emptyList()),
        )
        assertEquals("네이버에서 검색", buttonText(activity, R.id.button_naver_map))
        assertEquals("구글에서 검색", buttonText(activity, R.id.button_google_map))
        assertEquals(View.GONE, vis(activity, R.id.row_route_buttons))
        assertEquals(View.GONE, vis(activity, R.id.row_detail_address))
        assertEquals("국립박물관", text(activity, R.id.detail_place))
    }

    @Test
    fun phoneEventDetailUsesSearchAndCalendarOpen() {
        val device = deviceEvent()
        val items = annotated(emptyList(), listOf(device))
        val activity = openDetail(ScheduleLogic.toUnified(device), items)
        assertEquals("팀 회의", text(activity, R.id.detail_title))
        assertEquals("회의실", text(activity, R.id.detail_place))
        assertEquals("네이버에서 검색", buttonText(activity, R.id.button_naver_map))
        assertEquals("캘린더에서 열기", buttonText(activity, R.id.button_open_external))

        activity.findViewById<Button>(R.id.button_open_external).performClick()
        val started = shadowOf(activity).nextStartedActivity
        assertEquals("content://com.android.calendar/events/401", started.data.toString())
    }

    @Test
    fun phoneEventWithUrlLocationHasNoMapButtons() {
        val device = deviceEvent(location = "https://meet.example.com/abc-defg")
        val items = annotated(emptyList(), listOf(device))
        val activity = openDetail(ScheduleLogic.toUnified(device), items)
        assertEquals(View.GONE, vis(activity, R.id.row_map_buttons))
        // The location text itself is still shown as the place.
        assertEquals(View.VISIBLE, vis(activity, R.id.row_detail_place))
        assertEquals("https://meet.example.com/abc-defg", text(activity, R.id.detail_place))
        assertEquals("캘린더에서 열기", buttonText(activity, R.id.button_open_external))
    }

    @Test
    fun mixedUrlPlaceIsShownWithoutMapButtons() {
        val device = deviceEvent(location = "회의실 https://meet.example.com/abc")
        val items = annotated(emptyList(), listOf(device))
        val activity = openDetail(ScheduleLogic.toUnified(device), items)
        assertEquals(View.VISIBLE, vis(activity, R.id.row_detail_place))
        assertEquals("회의실 https://meet.example.com/abc", text(activity, R.id.detail_place))
        assertEquals(View.GONE, vis(activity, R.id.row_map_buttons))
        assertEquals(View.GONE, vis(activity, R.id.row_route_buttons))
    }

    @Test
    fun missingItemShowsNotFoundWithClose() {
        val missing = ScheduleLogic.toUnified(coordsItin())
        val items = annotated(listOf(nameOnlyItin()), emptyList())
        val activity = openDetail(missing, items)
        assertEquals(View.VISIBLE, vis(activity, R.id.detail_not_found))
        assertEquals(View.GONE, vis(activity, R.id.detail_scroll))
        val texts = mutableListOf<String>()
        fun walk(v: View) {
            if (v is TextView) texts += v.text.toString()
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(activity.window.decorView)
        assertTrue(texts.any { it == "일정을 찾을 수 없어요" })
        // Only the header close remains (no body/bottom close buttons).
        assertEquals(0, context.resources.getIdentifier("button_close_detail_bottom", "id", context.packageName))
        activity.findViewById<Button>(R.id.button_close_detail).performClick()
        assertTrue(activity.isFinishing)
    }

    private fun threeItems(): List<ScheduleLogic.Annotated> {
        fun item(id: String, title: String, hour: Int) = ItineraryItem(
            id = id, tripId = "tt", tripTitle = "여행", title = title,
            date = today, startTime = LocalTime.of(hour, 0), placeName = null,
            url = "https://home-lab.example.com/trips/tt/itinerary/$id",
        )
        return annotated(listOf(item("a1", "첫 일정", 13), item("a2", "둘째 일정", 15), item("a3", "셋째 일정", 17)), emptyList())
    }

    @Test
    fun prevNextButtonsNavigateAndClampAtEnds() {
        val items = threeItems()
        val activity = openDetail(items[1].item, items)
        assertEquals("둘째 일정", text(activity, R.id.detail_title))
        assertEquals("2 / 3", text(activity, R.id.detail_position))

        activity.findViewById<Button>(R.id.button_next_detail).performClick()
        assertEquals("셋째 일정", text(activity, R.id.detail_title))
        assertEquals("3 / 3", text(activity, R.id.detail_position))
        assertFalse(activity.findViewById<Button>(R.id.button_next_detail).isEnabled)
        activity.findViewById<Button>(R.id.button_next_detail).performClick()
        assertEquals("셋째 일정", text(activity, R.id.detail_title))

        activity.findViewById<Button>(R.id.button_prev_detail).performClick()
        activity.findViewById<Button>(R.id.button_prev_detail).performClick()
        assertEquals("첫 일정", text(activity, R.id.detail_title))
        assertEquals("1 / 3", text(activity, R.id.detail_position))
        assertFalse(activity.findViewById<Button>(R.id.button_prev_detail).isEnabled)
        activity.findViewById<Button>(R.id.button_prev_detail).performClick()
        assertEquals("첫 일정", text(activity, R.id.detail_title))
        assertEquals("이전 일정", activity.findViewById<Button>(R.id.button_prev_detail).contentDescription)
        assertEquals("다음 일정", activity.findViewById<Button>(R.id.button_next_detail).contentDescription)
        assertEquals("닫기", activity.findViewById<Button>(R.id.button_close_detail).contentDescription)
        assertEquals("✕", buttonText(activity, R.id.button_close_detail))
        assertEquals(0, context.resources.getIdentifier("button_close_detail_bottom", "id", context.packageName))
    }

    @Test
    fun onNewIntentSwitchesToTappedItem() {
        val items = threeItems()
        val activity = openDetail(items[0].item, items)
        assertEquals("첫 일정", text(activity, R.id.detail_title))
        val intent = WidgetIntents.eventDetailIntent(context, items[2].item)
        val method = EventDetailActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java)
        method.isAccessible = true
        method.invoke(activity, intent)
        assertEquals("셋째 일정", text(activity, R.id.detail_title))
        assertEquals("3 / 3", text(activity, R.id.detail_position))
    }

    @Test
    fun listModeShowsGroupedItemsAndTapOpensDetail() {
        val items = threeItems()
        val intent = WidgetIntents.scheduleListIntent(context)
        val activity = Robolectric.buildActivity(EventDetailActivity::class.java, intent)
            .create().start().resume().get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("전체 일정", text(activity, R.id.detail_position))
        assertEquals(View.VISIBLE, vis(activity, R.id.list_schedule))
        assertEquals(View.GONE, vis(activity, R.id.detail_scroll))
        val list = activity.findViewById<ListView>(R.id.list_schedule)
        // One day header plus three items.
        assertEquals(4, list.adapter.count)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 720, 1280)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val child = list.getChildAt(2)
        assertTrue("list child missing", child != null)
        list.performItemClick(child, 2, 2)
        assertEquals("둘째 일정", text(activity, R.id.detail_title))
        assertEquals(View.VISIBLE, vis(activity, R.id.detail_scroll))
        assertEquals(View.GONE, vis(activity, R.id.list_schedule))
    }

    @Test
    fun savedStateRestoresViewedItemAfterRecreation() {
        val items = threeItems()
        val firstIntent = WidgetIntents.eventDetailIntent(context, items[0].item)
        val controller = Robolectric.buildActivity(EventDetailActivity::class.java, firstIntent)
            .create().start().resume()
        val first = controller.get()
        first.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        first.findViewById<Button>(R.id.button_next_detail).performClick()
        assertEquals("둘째 일정", text(first, R.id.detail_title))
        val outState = Bundle()
        controller.saveInstanceState(outState).pause().stop().destroy()

        val recreated = Robolectric.buildActivity(EventDetailActivity::class.java, firstIntent)
            .create(outState).start().resume().get()
        recreated.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("둘째 일정", text(recreated, R.id.detail_title))
        assertEquals("2 / 3", text(recreated, R.id.detail_position))
    }

    private fun dispatchSwipe(
        activity: EventDetailActivity,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
    ) {
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, fromX, fromY, 0)
        val move = MotionEvent.obtain(
            downTime, downTime + 50, MotionEvent.ACTION_MOVE,
            (fromX + toX) / 2, (fromY + toY) / 2, 0,
        )
        val up = MotionEvent.obtain(downTime, downTime + 100, MotionEvent.ACTION_UP, toX, toY, 0)
        try {
            activity.dispatchTouchEvent(down)
            activity.dispatchTouchEvent(move)
            activity.dispatchTouchEvent(up)
        } finally {
            down.recycle(); move.recycle(); up.recycle()
        }
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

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

    private fun absCenter(v: View): Pair<Float, Float> {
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

    private fun sendNewIntent(activity: EventDetailActivity, intent: Intent) {
        val method = EventDetailActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java)
        method.isAccessible = true
        method.invoke(activity, intent)
    }

    @Test
    fun horizontalSwipeNavigates() {
        val items = threeItems()
        val activity = openDetail(items[1].item, items)
        // Swipe left: next item.
        dispatchSwipe(activity, 500f, 300f, 100f, 300f)
        assertEquals("셋째 일정", text(activity, R.id.detail_title))
        // Swipe right: previous item.
        dispatchSwipe(activity, 100f, 300f, 500f, 300f)
        assertEquals("둘째 일정", text(activity, R.id.detail_title))
    }

    @Test
    fun swipeStartingOnButtonDoesNotClickIt() {
        val items = annotated(listOf(coordsItin(), nameOnlyItin()), emptyList())
        val activity = openDetail(items[0].item, items)
        layoutDecor(activity)
        val googleButton = activity.findViewById<Button>(R.id.button_google_map)
        val (cx, cy) = absCenter(googleButton)
        // Short fast swipe that starts and ends on the map button: the
        // sheet must navigate and the button must not also be clicked.
        dispatchSwipe(activity, cx, cy, cx - 100f, cy)
        assertEquals("박물관 관람", text(activity, R.id.detail_title))
        assertNull(
            "button under the swipe must not have been clicked",
            shadowOf(activity).peekNextStartedActivity(),
        )
    }

    @Test
    fun downSwipeClosesOnlyWhenFingerStartedAtTop() {
        val items = annotated(listOf(coordsItin()), emptyList())
        val activity = openDetail(items[0].item, items)
        layoutDecor(activity, 720, 500)
        val scroll = activity.findViewById<android.widget.ScrollView>(R.id.detail_scroll)
        val maxScroll = scroll.getChildAt(0).height - scroll.height
        assertTrue("content must be scrollable in this setup, max=$maxScroll", maxScroll > 20)
        scroll.scrollTo(0, maxScroll / 2)
        assertTrue(scroll.canScrollVertically(-1))

        // Finger goes down mid-scroll, drifts back to the very top, then
        // flings down: this is a scroll gesture, not a dismiss.
        val downTime = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 360f, 200f, 0)
        val move = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_MOVE, 360f, 300f, 0)
        val up = MotionEvent.obtain(downTime, downTime + 100, MotionEvent.ACTION_UP, 360f, 450f, 0)
        try {
            activity.dispatchTouchEvent(down)
            scroll.scrollTo(0, 0)
            activity.dispatchTouchEvent(move)
            activity.dispatchTouchEvent(up)
        } finally {
            down.recycle(); move.recycle(); up.recycle()
        }
        assertFalse("scroll back to top must not close the sheet", activity.isFinishing)

        // Finger goes down at the top and flings down: closes.
        dispatchSwipe(activity, 360f, 200f, 360f, 450f)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun downSwipeClosesListMode() {
        val items = threeItems()
        val activity = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create().start().resume().get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(activity)
        dispatchSwipe(activity, 360f, 200f, 360f, 700f)
        assertTrue(activity.isFinishing)
    }

    @Test
    fun downSwipeClosesNotFound() {
        val items = annotated(listOf(nameOnlyItin()), emptyList())
        val activity = openDetail(ScheduleLogic.toUnified(coordsItin()), items)
        assertEquals(View.VISIBLE, vis(activity, R.id.detail_not_found))
        layoutDecor(activity)
        dispatchSwipe(activity, 360f, 900f, 360f, 1200f)
        assertTrue(activity.isFinishing)
    }

    private fun manyItems(count: Int = 30): List<ScheduleLogic.Annotated> {
        val itinerary = (0 until count).map { i ->
            ItineraryItem(
                id = "m$i", tripId = "tt", tripTitle = "여행", title = "목록 일정 %02d".format(i + 1),
                date = today.plusDays((i / 24).toLong()), startTime = LocalTime.of(i % 24, 0),
                placeName = null,
                url = "https://home-lab.example.com/trips/tt/itinerary/m$i",
            )
        }
        return annotated(itinerary, emptyList())
    }

    @Test
    fun backFromListOpenedDetailReturnsToListKeepingScroll() {
        val items = manyItems()
        val activity = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create().start().resume().get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(activity, 720, 700)
        val list = activity.findViewById<ListView>(R.id.list_schedule)
        list.setSelectionFromTop(3, 0)
        layoutDecor(activity, 720, 700)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(3, list.firstVisiblePosition)

        val position = list.firstVisiblePosition + 1
        val child = list.getChildAt(1)
        assertTrue(child != null)
        list.performItemClick(child, position, position.toLong())
        assertEquals(items[position - 1].item.title, text(activity, R.id.detail_title))

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(activity, 720, 700)
        assertEquals(View.VISIBLE, vis(activity, R.id.list_schedule))
        assertEquals(View.GONE, vis(activity, R.id.detail_scroll))
        assertEquals(3, list.firstVisiblePosition)
    }

    @Test
    fun backFromWidgetOpenedDetailCloses() {
        val items = threeItems()
        val activity = openDetail(items[1].item, items)
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun recreationRestoresListModeAndConfigChangesExcludeUiModeFontScale() {
        val info = context.packageManager.getActivityInfo(
            ComponentName(context.packageName, EventDetailActivity::class.java.name),
            0,
        )
        assertEquals(0, info.configChanges and ActivityInfo.CONFIG_UI_MODE)
        assertEquals(0, info.configChanges and ActivityInfo.CONFIG_FONT_SCALE)
        assertTrue(info.configChanges and ActivityInfo.CONFIG_ORIENTATION != 0)

        val items = threeItems()
        val controller = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create().start().resume()
        controller.get().showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val outState = Bundle()
        controller.saveInstanceState(outState).pause().stop().destroy()

        val recreated = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.eventDetailIntent(context, items[0].item),
        ).create(outState).start().resume().get()
        recreated.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("전체 일정", text(recreated, R.id.detail_position))
        assertEquals(View.VISIBLE, vis(recreated, R.id.list_schedule))
    }

    @Test
    fun buttonOrderIsRouteThenMapThenExternal() {
        val items = annotated(listOf(coordsItin()), emptyList())
        val activity = openDetail(items[0].item, items)
        val content = activity.findViewById<android.view.ViewGroup>(R.id.detail_content)
        val routeIndex = content.indexOfChild(activity.findViewById<View>(R.id.row_route_buttons))
        val mapIndex = content.indexOfChild(activity.findViewById<View>(R.id.row_map_buttons))
        val externalIndex = content.indexOfChild(activity.findViewById<View>(R.id.button_open_external))
        assertTrue("order=$routeIndex,$mapIndex,$externalIndex", routeIndex in 0 until mapIndex && mapIndex < externalIndex)
        val routeButton = activity.findViewById<Button>(R.id.button_naver_route)
        val mapButton = activity.findViewById<Button>(R.id.button_naver_map)
        val externalButton = activity.findViewById<Button>(R.id.button_open_external)
        assertTrue(routeButton.background != null)
        assertTrue(mapButton.background != null)
        assertTrue(externalButton.background != null)
        assertEquals(0xFFFFFFFF.toInt(), routeButton.currentTextColor)
        assertTrue(mapButton.currentTextColor != routeButton.currentTextColor)
        assertTrue(externalButton.currentTextColor != mapButton.currentTextColor)
    }

    @Test
    fun listHeaderDisabledAlignedAndRowsRecycled() {
        val items = threeItems()
        val activity = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create().start().resume().get()
        activity.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(activity)
        val list = activity.findViewById<ListView>(R.id.list_schedule)
        assertNull(list.divider)
        val header = list.getChildAt(0) as TextView
        assertFalse(header.isEnabled)
        assertEquals(0, header.paddingLeft)
        assertFalse(list.adapter.isEnabled(0))
        assertTrue(list.adapter.isEnabled(1))

        val firstRow = list.adapter.getView(1, null, list) as android.widget.LinearLayout
        assertEquals(0, firstRow.paddingLeft)
        val secondRow = list.adapter.getView(2, firstRow, list)
        assertSame(firstRow, secondRow)
        val titleView = (secondRow as android.widget.LinearLayout).getChildAt(1) as TextView
        assertEquals(com.deletehorizon.homewidget.pure.Format.scheduleTitleText(items[1], WidgetFixtures.NOW), titleView.text.toString())
    }

    @Test
    fun onNewIntentReloadsCache() {
        val todayReal = java.time.LocalDate.now(KST)
        fun itin(id: String, title: String, hour: Int) = ItineraryItem(
            id = id, tripId = "tt", tripTitle = "여행", title = title,
            date = todayReal, startTime = LocalTime.of(hour, 0), placeName = null,
            url = "https://home-lab.example.com/trips/tt/itinerary/$id",
        )
        fun seed(secondTitle: String) {
            val json = """{"itinerary":[""" +
                """{"id":"a1","tripId":"tt","tripTitle":"여행","title":"첫 일정 캐시","date":"$todayReal","startTime":"15:00","url":"https://home-lab.example.com/trips/tt/itinerary/a1"},""" +
                """{"id":"b1","tripId":"tt","tripTitle":"여행","title":"$secondTitle","date":"$todayReal","startTime":"17:00","url":"https://home-lab.example.com/trips/tt/itinerary/b1"}""" +
                """]}"""
            com.deletehorizon.homewidget.data.CacheStore(context)
                .saveGoodDashboard(json, java.time.Instant.now())
        }
        context.getSharedPreferences("widget_settings", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences("widget_cache", android.content.Context.MODE_PRIVATE)
            .edit().clear().commit()
        com.deletehorizon.homewidget.data.SettingsStore(context).save(
            com.deletehorizon.homewidget.pure.WidgetPrefs(baseUrl = baseUrl),
        )
        seed("둘째 일정 캐시1")
        val itemA = itin("a1", "첫 일정 캐시", 15)
        val itemB = itin("b1", "둘째 일정 캐시1", 17)
        val activity = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.eventDetailIntent(
                context, ScheduleLogic.toUnified(itemA),
            ),
        ).create().start().resume().get()

        fun waitForTitle(expected: String) {
            repeat(60) {
                shadowOf(android.os.Looper.getMainLooper()).idle()
                if (text(activity, R.id.detail_title) == expected) return
                Thread.sleep(50)
            }
            assertEquals(expected, text(activity, R.id.detail_title))
        }

        waitForTitle("첫 일정 캐시")
        seed("둘째 일정 캐시2")
        sendNewIntent(activity, WidgetIntents.eventDetailIntent(context, ScheduleLogic.toUnified(itemB)))
        waitForTitle("둘째 일정 캐시2")

        // A second intent while a reload may still be in flight: the final
        // result must be the newest cache, never a stale earlier load.
        seed("둘째 일정 캐시3")
        sendNewIntent(activity, WidgetIntents.eventDetailIntent(context, ScheduleLogic.toUnified(itemB)))
        sendNewIntent(activity, WidgetIntents.eventDetailIntent(context, ScheduleLogic.toUnified(itemB)))
        waitForTitle("둘째 일정 캐시3")
    }

    @Test
    fun newIntentMissingFromOldListShowsLoadingNotNotFound() {
        val items = threeItems()
        val activity = openDetail(items[0].item, items)
        val missing = ScheduleLogic.toUnified(coordsItin())
        sendNewIntent(activity, WidgetIntents.eventDetailIntent(context, missing))
        // The item is absent from the currently loaded list: the sheet
        // must wait in its loading state for the reload instead of
        // immediately declaring it not found.
        assertEquals(View.GONE, vis(activity, R.id.detail_not_found))
        assertEquals(View.GONE, vis(activity, R.id.detail_scroll))
        assertEquals("", text(activity, R.id.detail_position))
    }

    @Test
    fun staleLoadFinishingLaterDoesNotOverwriteNewerLoad() {
        val staleItem = coordsItin().copy(id = "fresh", title = "먼저 시작한 일정")
        val freshItem = coordsItin().copy(id = "fresh", title = "나중 시작한 일정")
        val staleAnnotated = annotated(listOf(staleItem), emptyList())
        val freshAnnotated = annotated(listOf(freshItem), emptyList())
        val activity = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.eventDetailIntent(context, ScheduleLogic.toUnified(freshItem)),
        ).create().start().resume().get()

        val releaseStale = java.util.concurrent.CountDownLatch(1)
        // First load starts and blocks; second load starts after it and
        // completes first. Releasing the first load afterwards must not
        // overwrite the newer result.
        activity.startLoadInternal {
            releaseStale.await(5, java.util.concurrent.TimeUnit.SECONDS)
            Triple(staleAnnotated, baseUrl, WidgetFixtures.NOW)
        }
        activity.startLoadInternal {
            Triple(freshAnnotated, baseUrl, WidgetFixtures.NOW)
        }
        repeat(60) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            if (text(activity, R.id.detail_title) == "나중 시작한 일정") return@repeat
            Thread.sleep(50)
        }
        assertEquals("나중 시작한 일정", text(activity, R.id.detail_title))

        releaseStale.countDown()
        Thread.sleep(500)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("나중 시작한 일정", text(activity, R.id.detail_title))
    }

    @Test
    fun recreationRestoresDetailScrollAndItemChangeResetsIt() {
        val items = annotated(listOf(coordsItin(), nameOnlyItin()), emptyList())
        val intent = WidgetIntents.eventDetailIntent(context, items[0].item)
        val controller = Robolectric.buildActivity(EventDetailActivity::class.java, intent)
            .create().start().resume()
        val first = controller.get()
        first.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(first, 720, 500)
        val scroll = first.findViewById<android.widget.ScrollView>(R.id.detail_scroll)
        val maxScroll = scroll.getChildAt(0).height - scroll.height
        assertTrue("detail content must be scrollable, max=$maxScroll", maxScroll > 20)
        val target = maxScroll / 2
        scroll.scrollTo(0, target)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(target, scroll.scrollY)

        val outState = Bundle()
        controller.saveInstanceState(outState).pause().stop().destroy()
        val recreated = Robolectric.buildActivity(EventDetailActivity::class.java, intent)
            .create(outState).start().resume().get()
        recreated.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(recreated, 720, 500)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val recreatedScroll = recreated.findViewById<android.widget.ScrollView>(R.id.detail_scroll)
        assertEquals(target, recreatedScroll.scrollY)

        // Moving to another item resets to the top.
        recreated.findViewById<Button>(R.id.button_next_detail).performClick()
        assertEquals("박물관 관람", text(recreated, R.id.detail_title))
        assertEquals(0, recreatedScroll.scrollY)
    }

    @Test
    fun recreationRestoresListScrollPosition() {
        val items = manyItems()
        val controller = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create().start().resume()
        val first = controller.get()
        first.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(first, 720, 700)
        val list = first.findViewById<ListView>(R.id.list_schedule)
        list.setSelectionFromTop(3, 0)
        layoutDecor(first, 720, 700)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(3, list.firstVisiblePosition)

        val outState = Bundle()
        controller.saveInstanceState(outState).pause().stop().destroy()
        val recreated = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create(outState).start().resume().get()
        recreated.showLoaded(items, baseUrl, WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        layoutDecor(recreated, 720, 700)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("전체 일정", text(recreated, R.id.detail_position))
        assertEquals(3, recreated.findViewById<ListView>(R.id.list_schedule).firstVisiblePosition)
    }

    @Test
    fun disabledPrevButtonIsPalerThanEnabledNext() {
        val items = annotated(listOf(coordsItin(), nameOnlyItin()), emptyList())
        val activity = openDetail(items[0].item, items)
        val prev = activity.findViewById<Button>(R.id.button_prev_detail)
        val next = activity.findViewById<Button>(R.id.button_next_detail)
        assertFalse(prev.isEnabled)
        assertTrue(next.isEnabled)
        assertEquals(
            androidx.core.content.ContextCompat.getColor(activity, R.color.event_button_soft_disabled_text),
            prev.currentTextColor,
        )
        assertEquals(
            androidx.core.content.ContextCompat.getColor(activity, R.color.event_button_soft_text_color),
            next.currentTextColor,
        )
    }
}
