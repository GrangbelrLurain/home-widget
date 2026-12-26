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
        assertEquals(View.GONE, vis(activity, R.id.row_detail_place))
        assertEquals("캘린더에서 열기", buttonText(activity, R.id.button_open_external))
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
        activity.findViewById<Button>(R.id.button_close_not_found).performClick()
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
        assertEquals("닫기", activity.findViewById<Button>(R.id.button_close_detail_bottom).contentDescription)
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

    @Test
    fun horizontalSwipeNavigates() {
        val items = threeItems()
        val activity = openDetail(items[1].item, items)
        fun swipe(fromX: Float, toX: Float) {
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, fromX, 300f, 0)
            val move = MotionEvent.obtain(downTime, downTime + 50, MotionEvent.ACTION_MOVE, (fromX + toX) / 2, 300f, 0)
            val up = MotionEvent.obtain(downTime, downTime + 100, MotionEvent.ACTION_UP, toX, 300f, 0)
            try {
                activity.dispatchTouchEvent(down)
                activity.dispatchTouchEvent(move)
                activity.dispatchTouchEvent(up)
            } finally {
                down.recycle(); move.recycle(); up.recycle()
            }
        }
        // Swipe left: next item.
        swipe(500f, 100f)
        assertEquals("셋째 일정", text(activity, R.id.detail_title))
        // Swipe right: previous item.
        swipe(100f, 500f)
        assertEquals("둘째 일정", text(activity, R.id.detail_title))
    }
}
