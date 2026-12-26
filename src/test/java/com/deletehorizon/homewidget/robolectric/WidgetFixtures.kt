package com.deletehorizon.homewidget.robolectric

import android.content.ComponentName
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.pure.Dashboard
import com.deletehorizon.homewidget.pure.DeviceEventRaw
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.ItineraryItem
import com.deletehorizon.homewidget.pure.KST
import com.deletehorizon.homewidget.pure.Placement
import com.deletehorizon.homewidget.pure.WeatherInfo
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.widget.RenderModel
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

object WidgetFixtures {

    val NOW: Instant = Instant.parse("2026-12-23T01:00:00Z") // Wed 10:00 KST
    val TODAY: LocalDate = LocalDate.of(2026, 12, 23)

    private fun kstInstant(date: LocalDate, time: LocalTime): Instant =
        date.atTime(time).atZone(KST).toInstant()

    /**
     * Twenty-one fake events across four days (one finished and one ongoing
     * today, the rest upcoming) for schedule-fill tests and screenshots.
     * Titles are generic numbered labels; no real names or addresses.
     */
    fun manyEvents(): List<DeviceEventRaw> {
        fun at(dayOffset: Long, hour: Int): Instant =
            TODAY.plusDays(dayOffset).atTime(hour, 0).atZone(KST).toInstant()
        val events = mutableListOf<DeviceEventRaw>()
        var id = 200L
        fun add(title: String, dayOffset: Long, hour: Int) {
            val start = at(dayOffset, hour)
            events += DeviceEventRaw(id++, title, start, start.plusSeconds(3600), false, 7, null, 1, 1, null)
        }
        add("아침 마감 확인", 0, 7) // finished by NOW (10:00)
        add("진행 회의", 0, 9) // ongoing 09:00-10:00... ends 10:00 exactly? see below
        // The ongoing event must still be running at NOW: extend its end.
        events[events.lastIndex] = events.last().copy(end = at(0, 12))
        add("채움 일정 03", 0, 13)
        add("채움 일정 04", 0, 15)
        add("채움 일정 05", 0, 17)
        add("채움 일정 06", 0, 19)
        for (i in 0..5) add("채움 일정 %02d".format(7 + i), 1, 9 + i * 2)
        for (i in 0..4) add("채움 일정 %02d".format(13 + i), 2, 9 + i * 2)
        for (i in 0..3) add("채움 일정 %02d".format(18 + i), 4, 9 + i * 2)
        return events
    }

    /** [model] with the 21-event list and no itinerary, for fill assertions. */
    fun filledModel(marginDp: Int = 0): RenderModel {
        val base = model(marginDp = marginDp)
        return base.copy(
            dashboard = base.dashboard?.copy(itinerary = emptyList()),
            deviceEvents = manyEvents(),
        )
    }

    /**
     * Multi-day trip fixture: a finished and an ongoing item today, the next
     * item today (place already inside its title), then items over the next
     * three days — one with the place repeated in the title, one with a
     * distinct dimmed place, and a final untimed day. Fictional data only.
     */
    fun tripModel(marginDp: Int = 20): RenderModel {
        val base = model(marginDp = marginDp)
        val itinerary = listOf(
            ItineraryItem(
                "trip1", "tt", "긴 여행", "호텔 로비 체크인", TODAY, LocalTime.of(15, 0),
                "호텔 로비", "https://home-lab.example.com/trips/tt/itinerary/trip1",
            ),
            ItineraryItem(
                "trip2", "tt", "긴 여행", "낙산사 산책", TODAY.plusDays(1), LocalTime.of(10, 0),
                "낙산사", "https://home-lab.example.com/trips/tt/itinerary/trip2",
            ),
            ItineraryItem(
                "trip3", "tt", "긴 여행", "해변 카페 휴식", TODAY.plusDays(1), LocalTime.of(14, 0),
                "바다 앞 카페", "https://home-lab.example.com/trips/tt/itinerary/trip3",
            ),
            ItineraryItem(
                "trip4", "tt", "긴 여행", "박물관 관람", TODAY.plusDays(2), LocalTime.of(11, 0),
                "국립박물관", "https://home-lab.example.com/trips/tt/itinerary/trip4",
            ),
            ItineraryItem(
                "trip5", "tt", "긴 여행", "자유 일정", TODAY.plusDays(3), null,
                null, "https://home-lab.example.com/trips/tt/itinerary/trip5",
            ),
        )
        val devices = listOf(
            DeviceEventRaw(
                150, "아침 운동",
                kstInstant(TODAY, LocalTime.of(7, 0)),
                kstInstant(TODAY, LocalTime.of(8, 0)),
                false, 7, null, 1, 1, null,
            ),
            DeviceEventRaw(
                151, "팀 회의",
                kstInstant(TODAY, LocalTime.of(9, 0)),
                kstInstant(TODAY, LocalTime.of(12, 0)),
                false, 7, null, 1, 1, "회의실",
            ),
            DeviceEventRaw(
                152, "병원 약속",
                kstInstant(TODAY.plusDays(1), LocalTime.of(9, 0)),
                kstInstant(TODAY.plusDays(1), LocalTime.of(10, 0)),
                false, 7, null, 1, 1, null,
            ),
        )
        return base.copy(
            dashboard = base.dashboard?.copy(itinerary = itinerary),
            deviceEvents = devices,
        )
    }

    fun model(
        placement: Placement = Placement.CENTER_EMPTY,
        marginDp: Int = 0,
        status: FetchStatus = FetchStatus.OK,
        textSize: com.deletehorizon.homewidget.pure.TextSizeSetting =
            com.deletehorizon.homewidget.pure.TextSizeSetting.NORMAL,
    ): RenderModel {
        val weather = WeatherInfo(
            temperatureC = 12.4,
            apparentC = 11.1,
            code = 61,
            isDay = true,
            todayMinC = 8.0,
            todayMaxC = 15.0,
            pm10 = 35,
            pm25 = 18,
            pm10Grade = com.deletehorizon.homewidget.pure.PmGrade.MODERATE,
            pm25Grade = com.deletehorizon.homewidget.pure.PmGrade.MODERATE,
            observedAt = NOW,
        )
        val itinerary = listOf(
            ItineraryItem(
                "it1", "t1", "겨울 여행", "호텔 체크인", TODAY, LocalTime.of(15, 0),
                "서울 호텔", "https://home-lab.example.com/trips/t1/itinerary/it1",
            ),
            ItineraryItem(
                "it2", "t1", "겨울 여행", "박물관 관람", TODAY.plusDays(1), LocalTime.of(11, 0),
                "국립박물관", "https://home-lab.example.com/trips/t1/itinerary/it2",
            ),
            ItineraryItem(
                "it3", "t1", "겨울 여행", "자유 일정", TODAY.plusDays(3), null,
                null, "https://home-lab.example.com/trips/t1/itinerary/it3",
            ),
        )
        // One finished (07:00-08:00), one ongoing (09:00-12:00), and the itinerary
        // 호텔 체크인 (15:00) is the next item. NOW is 10:00 KST.
        val devices = listOf(
            DeviceEventRaw(
                100, "아침 운동",
                kstInstant(TODAY, LocalTime.of(7, 0)),
                kstInstant(TODAY, LocalTime.of(8, 0)),
                false, 7, null, 1, 1, null,
            ),
            DeviceEventRaw(
                101, "팀 회의",
                kstInstant(TODAY, LocalTime.of(9, 0)),
                kstInstant(TODAY, LocalTime.of(12, 0)),
                false, 7, null, 1, 1, "회의실",
            ),
            DeviceEventRaw(
                102, "호텔 체크인 (구독)",
                kstInstant(TODAY, LocalTime.of(15, 0)),
                kstInstant(TODAY, LocalTime.of(16, 0)),
                false, 8, "itinerary-it1@home-lab", 1, 1, null,
            ),
            DeviceEventRaw(
                103, "병원 약속",
                kstInstant(TODAY.plusDays(1), LocalTime.of(9, 0)),
                kstInstant(TODAY.plusDays(1), LocalTime.of(10, 0)),
                false, 7, null, 1, 1, null,
            ),
        )
        return RenderModel(
            prefs = WidgetPrefs(
                baseUrl = "https://home-lab.example.com",
                placement = placement, marginDp = marginDp, textSize = textSize,
            ),
            status = status,
            fetchedAt = NOW.minusSeconds(5 * 60),
            dashboard = Dashboard(
                generatedAt = NOW,
                timezone = "Asia/Seoul",
                weather = weather,
                itinerary = itinerary,
            ),
            deviceEvents = devices,
            now = NOW,
        )
    }

    /** Fake shortcut components (example packages only; never installed apps). */
    val FAKE_SHORTCUTS: List<String> =
        (1..6).map { "com.example.fakeapp$it/com.example.fakeapp$it.Activity$it" }

    /** Fake labels for [FAKE_SHORTCUTS], in the same order. */
    val FAKE_LABELS: List<String> = listOf(
        "가짜 지도", "가짜 메일", "가짜 시계", "가짜 카메라", "가짜 음악", "가짜 사진",
    )

    const val FAKE_LAST_UPDATE = 42L

    /** [count] fake shortcut components (example packages only). */
    fun fakeShortcuts(count: Int): List<String> =
        (1..count).map { "com.example.fakeapp$it/com.example.fakeapp$it.Activity$it" }

    /**
     * Registers the fake packages in the shadow PackageManager (so the
     * installed/enabled + lastUpdateTime checks pass) and seeds the icon
     * cache with distinct solid-color fake icons at [sizePx].
     */
    fun seedFakeIcons(sizePx: Int) = seedFakeIcons(FAKE_SHORTCUTS.size, sizePx)

    fun seedFakeIcons(count: Int, sizePx: Int) {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        fakeShortcuts(count).forEachIndexed { index, flat ->
            val component = fakeComponent(flat)
            val appInfo = android.content.pm.ApplicationInfo().apply {
                packageName = component.packageName
                enabled = true
                nonLocalizedLabel = FAKE_LABELS[index % FAKE_LABELS.size]
            }
            val activityInfo = android.content.pm.ActivityInfo().apply {
                packageName = component.packageName
                name = component.className
                enabled = true
                applicationInfo = appInfo
                nonLocalizedLabel = FAKE_LABELS[index % FAKE_LABELS.size]
            }
            val packageInfo = android.content.pm.PackageInfo().apply {
                packageName = component.packageName
                lastUpdateTime = FAKE_LAST_UPDATE
                applicationInfo = appInfo
                activities = arrayOf(activityInfo)
            }
            try {
                org.robolectric.Shadows.shadowOf(pm).installPackage(packageInfo)
            } catch (_: Exception) {
                // Already installed in this sandbox.
            }
            val bitmap = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val colors = intArrayOf(
                0xFFE53935.toInt(), 0xFFFB8C00.toInt(), 0xFFFDD835.toInt(),
                0xFF43A047.toInt(), 0xFF1E88E5.toInt(), 0xFF8E24AA.toInt(),
            )
            canvas.drawColor(colors[index % colors.size])
            AppIcons.seed(flat, sizePx, bitmap, FAKE_LAST_UPDATE)
        }
    }

    /** ComponentName for a fake shortcut flat string. */
    fun fakeComponent(flat: String): ComponentName = ComponentName.unflattenFromString(flat)!!

    /** [model] with the six fake shortcuts selected and the column enabled. */
    fun withFakeShortcuts(model: RenderModel): RenderModel = withFakeShortcuts(model, FAKE_SHORTCUTS.size)

    /** [model] with [count] fake shortcuts selected and the column enabled. */
    fun withFakeShortcuts(model: RenderModel, count: Int): RenderModel =
        model.copy(
            prefs = model.prefs.copy(
                showAppShortcuts = true,
                appShortcutComponents = fakeShortcuts(count),
            ),
        )
}
