package com.deletehorizon.homewidget.robolectric

import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.deletehorizon.homewidget.pure.DeviceEventRaw
import com.deletehorizon.homewidget.pure.FetchStatus
import com.deletehorizon.homewidget.pure.ItineraryItem
import com.deletehorizon.homewidget.pure.LayoutModel
import com.deletehorizon.homewidget.pure.MapLinks
import com.deletehorizon.homewidget.pure.MapSearchEntry
import com.deletehorizon.homewidget.pure.PmGrade
import com.deletehorizon.homewidget.R
import com.deletehorizon.homewidget.data.AppIcons
import com.deletehorizon.homewidget.data.SettingsStore
import com.deletehorizon.homewidget.pure.WidgetPrefs
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.ui.AllAppsActivity
import com.deletehorizon.homewidget.ui.AppListItem
import com.deletehorizon.homewidget.ui.AppListRow
import com.deletehorizon.homewidget.ui.EventDetailActivity
import com.deletehorizon.homewidget.ui.SettingsActivity
import com.deletehorizon.homewidget.widget.RenderModel
import com.deletehorizon.homewidget.widget.WidgetIntents
import com.deletehorizon.homewidget.widget.WidgetRenderer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.LocalTime

/**
 * Renders the cover (360x700) and unfolded (750x700) sizes over white, dark
 * and busy leafy/brick synthetic backgrounds for several scenarios (normal,
 * unconfigured, long titles with many events, offline-old with bad PM grades),
 * saving PNGs to docs/screenshots/ with fictional data.
 *
 * When a Korean font is available outside the repo (for example under
 * ~/.cache/home-widget-fonts/), it is applied to the inflated views so the
 * Korean text renders in environments without a Korean system font.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WidgetScreenshotTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private val sizes = listOf(
        Triple("cover-360x700", 360, 700),
        Triple("unfolded-750x700", 750, 700),
    )

    private enum class Bg { WHITE, DARK, BUSY }
    private enum class Scenario { NORMAL, UNCONFIGURED, LONG, STALE, UNAUTHORIZED, OFFLINE_OLD }

    @Test
    fun renderScreenshotsForAllSizesBackgroundsAndScenarios() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir()
        outDir.mkdirs()
        // Static Regular/Bold files render at their true weights; the variable
        // KR font renders thin in this path, so it is only a fallback.
        val cjkRegular = fontFile("NotoSansCJKkr-Regular.otf")
        val cjkBold = fontFile("NotoSansCJKkr-Bold.otf")
        val krFont = fontFile("NotoSansKR.ttf")
        val regularTypeface = cjkRegular?.let { Typeface.createFromFile(it) }
            ?: krFont?.let { Typeface.createFromFile(it) }
        val boldTypeface = cjkBold?.let { Typeface.createFromFile(it) }
            ?: regularTypeface?.let { Typeface.create(it, Typeface.BOLD) }

        for ((sizeName, wDp, hDp) in sizes) {
            val entry = LayoutModel.entryForSize(wDp.toDouble(), hDp.toDouble())
            val spec = LayoutModel.specForSize(entry.widthDp, entry.heightDp)
            for (bg in Bg.values()) {
                for (scenario in Scenario.values()) {
                    val model = scenarioModel(scenario)
                    val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 9)
                    val view = rv.apply(context, AppWidgetHostView(context))
                    if (regularTypeface != null) applyFont(view, regularTypeface, boldTypeface)
                    val wPx = (wDp * 2f).toInt()
                    val hPx = (hDp * 2f).toInt()
                    view.measure(
                        View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
                    )
                    view.layout(0, 0, wPx, hPx)
                    val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    drawBackground(canvas, wPx, hPx, bg)
                    view.draw(canvas)
                    val file = File(
                        outDir,
                        "widget_${sizeName}_${scenario.name.lowercase()}_${bg.name.lowercase()}.png",
                    )
                    FileOutputStream(file).use { out ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                    }
                    bitmap.recycle()
                    println("screenshot saved: ${file.absolutePath}")
                }
            }
        }
    }

    /**
     * Schedule-fill screenshots: the 21-event multi-day fixture at the owner's
     * long cover size (360x840), a shorter cover (360x500) and unfolded
     * (750x700), over the same three synthetic backgrounds.
     */
    @Test
    fun renderScheduleFillScreenshots() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir()
        outDir.mkdirs()
        val cjkRegular = fontFile("NotoSansCJKkr-Regular.otf")
        val cjkBold = fontFile("NotoSansCJKkr-Bold.otf")
        val krFont = fontFile("NotoSansKR.ttf")
        val regularTypeface = cjkRegular?.let { Typeface.createFromFile(it) }
            ?: krFont?.let { Typeface.createFromFile(it) }
        val boldTypeface = cjkBold?.let { Typeface.createFromFile(it) }
            ?: regularTypeface?.let { Typeface.create(it, Typeface.BOLD) }
        WidgetFixtures.seedFakeIcons((40 * 2f).toInt())
        val model = WidgetFixtures.withFakeShortcuts(WidgetFixtures.filledModel(marginDp = 20))
        val fillSizes = listOf(
            Triple("cover-360x840", 360, 840),
            Triple("cover-360x500", 360, 500),
            Triple("unfolded-750x700", 750, 700),
        )
        for ((sizeName, wDp, hDp) in fillSizes) {
            val spec = LayoutModel.specForSize(wDp.toDouble(), hDp.toDouble())
            for (bg in Bg.values()) {
                val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 9)
                val view = rv.apply(context, AppWidgetHostView(context))
                if (regularTypeface != null) applyFont(view, regularTypeface, boldTypeface)
                val wPx = (wDp * 2f).toInt()
                val hPx = (hDp * 2f).toInt()
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, wPx, hPx)
                val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                drawBackground(canvas, wPx, hPx, bg)
                view.draw(canvas)
                val file = File(outDir, "widget_${sizeName}_fill_${bg.name.lowercase()}.png")
                FileOutputStream(file).use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                }
                bitmap.recycle()
                println("screenshot saved: ${file.absolutePath}")
            }
        }
    }

    /**
     * Multi-day trip screenshots at the owner's sizes (360x500, 360x840,
     * 750x700) over the busy background: day headers with gaps, the enlarged
     * next item with its remaining-time label, omitted/dimmed places and the
     * bottom app row.
     */
    @Test
    fun renderMultiDayTripScreenshots() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir()
        outDir.mkdirs()
        val cjkRegular = fontFile("NotoSansCJKkr-Regular.otf")
        val cjkBold = fontFile("NotoSansCJKkr-Bold.otf")
        val krFont = fontFile("NotoSansKR.ttf")
        val regularTypeface = cjkRegular?.let { Typeface.createFromFile(it) }
            ?: krFont?.let { Typeface.createFromFile(it) }
        val boldTypeface = cjkBold?.let { Typeface.createFromFile(it) }
            ?: regularTypeface?.let { Typeface.create(it, Typeface.BOLD) }
        WidgetFixtures.seedFakeIcons((40 * 2f).toInt())
        val model = WidgetFixtures.withFakeShortcuts(WidgetFixtures.tripModel(marginDp = 20))
        val tripSizes = listOf(
            Triple("cover-360x500", 360, 500),
            Triple("cover-360x840", 360, 840),
            Triple("unfolded-750x700", 750, 700),
        )
        for ((sizeName, wDp, hDp) in tripSizes) {
            val spec = LayoutModel.specForSize(wDp.toDouble(), hDp.toDouble())
            val rv = WidgetRenderer.buildRemoteViews(context, spec, model, widgetId = 9)
            val view = rv.apply(context, AppWidgetHostView(context))
            if (regularTypeface != null) applyFont(view, regularTypeface, boldTypeface)
            val wPx = (wDp * 2f).toInt()
            val hPx = (hDp * 2f).toInt()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, wPx, hPx)
            val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawBackground(canvas, wPx, hPx, Bg.BUSY)
            view.draw(canvas)
            val file = File(outDir, "widget_${sizeName}_trip_busy.png")
            FileOutputStream(file).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
            bitmap.recycle()
            println("screenshot saved: ${file.absolutePath}")
        }
    }

    /**
     * Detail-sheet screenshots (coordinates with routes, name-only search,
     * phone-calendar search), the full schedule list, and the widget while
     * a manual refresh is running. Fictional data only.
     */
    @Test
    fun renderEventDetailListAndRefreshingScreenshots() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir()
        outDir.mkdirs()
        val (regular, bold) = screenshotFonts()

        val coords = ItineraryItem(
            "s1", "tt", "겨울 여행", "호텔 체크인", WidgetFixtures.TODAY,
            LocalTime.of(15, 0), "서울 호텔",
            "https://home-lab.example.com/trips/tt/itinerary/s1",
            address = "서울시 가상의로 12", lat = 37.5665, lng = 126.9780, mapUrl = null,
        )
        val nameOnly = ItineraryItem(
            "s2", "tt", "겨울 여행", "박물관 관람", WidgetFixtures.TODAY.plusDays(1),
            LocalTime.of(11, 0), "국립박물관",
            "https://home-lab.example.com/trips/tt/itinerary/s2",
        )
        val device = DeviceEventRaw(
            501, "팀 회의",
            WidgetFixtures.TODAY.atTime(13, 0).atZone(com.deletehorizon.homewidget.pure.KST).toInstant(),
            WidgetFixtures.TODAY.atTime(14, 0).atZone(com.deletehorizon.homewidget.pure.KST).toInstant(),
            false, 7, null, 1, 1, "회의실",
        )
        val annotated = ScheduleLogic.annotate(
            ScheduleLogic.merge(listOf(coords, nameOnly), listOf(device), today = WidgetFixtures.TODAY),
            WidgetFixtures.NOW,
        )
        // Order: 팀 회의 (13:00), 호텔 체크인 (15:00), 박물관 관람 (tomorrow).
        renderDetailScreenshot("event_detail_phone.png", annotated[0].item, annotated, regular, bold)
        renderDetailScreenshot("event_detail_coords.png", annotated[1].item, annotated, regular, bold)
        renderDetailScreenshot("event_detail_name_only.png", annotated[2].item, annotated, regular, bold)

        // Schedule list mode over the multi-day trip fixture.
        val tripAnnotated = WidgetRenderer.mergedAnnotated(WidgetFixtures.tripModel(marginDp = 20))
        val listController = Robolectric.buildActivity(
            EventDetailActivity::class.java,
            WidgetIntents.scheduleListIntent(context),
        ).create().start().resume()
        val listActivity = listController.get()
        listActivity.showLoaded(tripAnnotated, "https://home-lab.example.com", WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        if (regular != null) applyFont(listActivity.window.decorView, regular, bold)
        val listDecor = listActivity.window.decorView
        listDecor.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
        )
        listDecor.layout(0, 0, 720, 1280)
        listActivity.updateSheetHeight()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        drawActivityToPng(
            listActivity.window.decorView, 720, 1280, Bg.BUSY,
            File(outDir, "schedule_list.png"),
        )
        listController.pause().stop().destroy()

        // Widget while a manual refresh is running (progress in the icon place).
        val refreshingModel = WidgetFixtures.model(marginDp = 20).copy(
            refreshStartedAt = WidgetFixtures.NOW,
        )
        val entry = LayoutModel.entryForSize(360.0, 700.0)
        val spec = LayoutModel.specForSize(entry.widthDp, entry.heightDp)
        val rv = WidgetRenderer.buildRemoteViews(context, spec, refreshingModel, widgetId = 9)
        val view = rv.apply(context, AppWidgetHostView(context))
        if (regular != null) applyFont(view, regular, bold)
        val wPx = 720
        val hPx = 1400
        view.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, wPx, hPx)
        val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(canvas, wPx, hPx, Bg.BUSY)
        view.draw(canvas)
        FileOutputStream(File(outDir, "widget_cover-360x700_refreshing_busy.png")).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        bitmap.recycle()
        println("screenshot saved: widget_cover-360x700_refreshing_busy.png")
    }

    /**
     * Detail-sheet variants: dark theme, 1.3x font scale and landscape.
     */
    @Test
    fun renderEventDetailVariantScreenshots() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir()
        outDir.mkdirs()
        val (regular, bold) = screenshotFonts()
        val annotated = detailCoordsAnnotated()
        val target = annotated[0].item

        // Landscape.
        renderDetailScreenshot(
            "event_detail_landscape.png", target, annotated, regular, bold,
            widthPx = 1280, heightPx = 720,
        )
    }

    private fun detailCoordsAnnotated(): List<ScheduleLogic.Annotated> {
        val coords = ItineraryItem(
            "s1", "tt", "겨울 여행", "호텔 체크인", WidgetFixtures.TODAY,
            LocalTime.of(15, 0), "서울 호텔",
            "https://home-lab.example.com/trips/tt/itinerary/s1",
            address = "서울시 가상의로 12", lat = 37.5665, lng = 126.9780, mapUrl = null,
        )
        return ScheduleLogic.annotate(
            ScheduleLogic.merge(listOf(coords), emptyList(), today = WidgetFixtures.TODAY),
            WidgetFixtures.NOW,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "night")
    fun renderEventDetailDarkScreenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val (regular, bold) = screenshotFonts()
        val annotated = detailCoordsAnnotated()
        renderDetailScreenshot(
            "event_detail_dark.png", annotated[0].item, annotated, regular, bold,
        )
    }

    /**
     * Detail sheet with two server search keywords (fictional entries
     * only): each keyword gets one row with its per-kind buttons.
     */
    @Test
    fun renderEventDetailMapSearchesScreenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val (regular, bold) = screenshotFonts()
        val annotated = mapSearchWalkAnnotated()
        renderDetailScreenshot(
            "event_detail_map_searches.png", annotated[0].item, annotated, regular, bold,
        )
    }

    /**
     * The same two-keyword sheet at 1.5x font scale on a 320dp-wide
     * screen: search rows must wrap their buttons below the keyword
     * instead of clipping. Written outside the repo (system temp dir)
     * because it is a layout check, not a shipped screenshot.
     */
    @Test
    fun renderEventDetailMapSearchesFont15TmpScreenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val (regular, bold) = screenshotFonts()
        val annotated = mapSearchWalkAnnotated()
        val outFile = File(
            System.getProperty("java.io.tmpdir") ?: "/tmp",
            "event_detail_map_searches_font15.png",
        )
        renderDetailScreenshot(
            "event_detail_map_searches_font15.png", annotated[0].item, annotated, regular, bold,
            widthPx = 640, heightPx = 1800, fontScale = 1.5f, outFile = outFile,
        )
    }

    private fun mapSearchWalkAnnotated(): List<ScheduleLogic.Annotated> {
        fun naver(keyword: String) = MapSearchEntry(
            "NAVER_MAP", "네이버 지도", keyword,
            "https://map.naver.com/p/search/${MapLinks.encode(keyword)}",
            "nmap://search?query=${MapLinks.encode(keyword)}&appname=com.deletehorizon.homewidget",
        )
        fun google(keyword: String) = MapSearchEntry(
            "GOOGLE_MAP", "구글 지도", keyword,
            "https://www.google.com/maps/search/?api=1&query=${MapLinks.encode(keyword)}",
            null,
        )
        val keywords = listOf("가상의 산길 공원", "가상의 바닷가 카페")
        val walk = ItineraryItem(
            "s3", "tt", "겨울 여행", "가상의 산책", WidgetFixtures.TODAY.plusDays(1),
            LocalTime.of(10, 0), "가상의 산길 공원",
            "https://home-lab.example.com/trips/tt/itinerary/s3",
            mapSearches = keywords.flatMap { listOf(naver(it), google(it)) },
        )
        return ScheduleLogic.annotate(
            ScheduleLogic.merge(listOf(walk), emptyList(), today = WidgetFixtures.TODAY),
            WidgetFixtures.NOW,
        )
    }

    @Test
    fun renderEventDetailFont13Screenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val (regular, bold) = screenshotFonts()
        val annotated = detailCoordsAnnotated()
        renderDetailScreenshot(
            "event_detail_font13.png", annotated[0].item, annotated, regular, bold,
            fontScale = 1.3f,
        )
    }

    private fun renderDetailScreenshot(
        fileName: String,
        target: com.deletehorizon.homewidget.pure.UnifiedScheduleItem,
        annotated: List<ScheduleLogic.Annotated>,
        regular: Typeface?,
        bold: Typeface?,
        widthPx: Int = 720,
        heightPx: Int = 1280,
        fontScale: Float? = null,
        outFile: File? = null,
    ) {
        val outDir = screenshotsDir()
        val intent = WidgetIntents.eventDetailIntent(context, target)
        val controller = Robolectric.buildActivity(EventDetailActivity::class.java, intent)
            .create().start().resume()
        val activity = controller.get()
        activity.showLoaded(annotated, "https://home-lab.example.com", WidgetFixtures.NOW)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val decor = activity.window.decorView
        if (regular != null) applyFont(decor, regular, bold)
        if (fontScale != null) {
            // Robolectric activity resources do not pick up a changed
            // font scale after creation, so scale the inflated text sizes
            // directly (dp paddings stay unchanged, as on a real device).
            fun walk(v: View) {
                if (v is TextView) {
                    v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, v.textSize * fontScale)
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(decor)
        }
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, widthPx, heightPx)
        activity.updateSheetHeight()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        drawActivityToPng(decor, widthPx, heightPx, Bg.BUSY, outFile ?: File(outDir, fileName))
        controller.pause().stop().destroy()
    }

    private fun scenarioModel(scenario: Scenario): RenderModel {
        val base = WidgetFixtures.model(marginDp = 20)
        return when (scenario) {
            Scenario.NORMAL -> base
            Scenario.UNCONFIGURED -> base.copy(
                status = FetchStatus.NOT_CONFIGURED,
                dashboard = null,
                fetchedAt = null,
                calendarFailed = false,
                calendarNoPermission = false,
            )
            Scenario.UNAUTHORIZED -> base.copy(status = FetchStatus.UNAUTHORIZED)
            Scenario.OFFLINE_OLD -> base.copy(
                status = FetchStatus.OFFLINE,
                fetchedAt = WidgetFixtures.NOW.minusSeconds(3 * 3600),
            )
            Scenario.LONG -> {
                val today = WidgetFixtures.TODAY
                val itinerary = listOf(
                    ItineraryItem(
                        "L1", "t1", "긴 여행", "오전 전체 회의에서 분기별 사업 계획을 길게 발표하고 질의응답 진행",
                        today, LocalTime.of(14, 0), "본사 대회의실",
                        "https://home-lab.example.com/trips/t1/itinerary/L1",
                    ),
                    ItineraryItem(
                        "L2", "t1", "긴 여행", "김포공항에서 출발해 제주도로 이동하는 항공편 탑승 수속과 보안 검색",
                        today.plusDays(1), LocalTime.of(9, 30), "김포공항 국내선 터미널",
                        "https://home-lab.example.com/trips/t1/itinerary/L2",
                    ),
                    ItineraryItem(
                        "L3", "t1", "긴 여행", "제주 시내 렌터카 인수 후 숙소로 이동해 체크인하고 저녁 식사 예약 확인",
                        today.plusDays(1), LocalTime.of(16, 0), "제주터미널 렌터카",
                        "https://home-lab.example.com/trips/t1/itinerary/L3",
                    ),
                    ItineraryItem(
                        "L4", "t1", "긴 여행", "성산일출봉 등반 후 인근 카페에서 여유롭게 휴식을 취하다가 오후 일정 재개",
                        today.plusDays(2), LocalTime.of(11, 0), "성산일출봉 입구",
                        "https://home-lab.example.com/trips/t1/itinerary/L4",
                    ),
                )
                val devices = listOf(
                    DeviceEventRaw(201, "담당자와 길게 통화하며 이번 주 업무 범위와 마감 일정을 상세하게 조율하는 회의", WidgetFixtures.NOW.plusSeconds(3600), WidgetFixtures.NOW.plusSeconds(7200), false, 7, null, 1, 1, "전화 회의"),
                    DeviceEventRaw(202, "동네 병원 정기 검진 예약으로 혈압과 혈액 검사를 받고 결과 상담까지 포함", WidgetFixtures.NOW.plusSeconds(9000), WidgetFixtures.NOW.plusSeconds(12600), false, 7, null, 1, 1, null),
                )
                base.copy(
                    dashboard = base.dashboard?.copy(itinerary = itinerary),
                    deviceEvents = base.deviceEvents + devices,
                )
            }
            Scenario.STALE -> {
                // Agents are gone; this scenario now shows an offline-old cache
                // with bad PM grades (the ⚠ weather detail prefix).
                base.copy(
                    status = FetchStatus.OFFLINE,
                    fetchedAt = WidgetFixtures.NOW.minusSeconds(2 * 3600),
                    dashboard = base.dashboard?.copy(
                        weather = base.dashboard.weather?.copy(
                            pm10Grade = PmGrade.BAD,
                            pm25Grade = PmGrade.VERY_BAD,
                        ),
                    ),
                )
            }
        }
    }

    private fun applyFont(root: View, regular: Typeface, bold: Typeface?) {
        fun walk(v: View) {
            if (v is TextView) {
                val isBold = v.typeface?.isBold == true
                v.typeface = if (isBold && bold != null) bold else regular
                v.includeFontPadding = false
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
    }

    private fun fontFile(name: String): File? {
        val home = System.getProperty("user.home") ?: return null
        val f = File(home, ".cache/home-widget-fonts/$name")
        return f.takeIf { it.isFile }
    }

    private fun screenshotsDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return File(dir, "docs/screenshots")
            dir = dir.parentFile
        }
        return File("docs/screenshots")
    }

    private fun screenshotFonts(): Pair<Typeface?, Typeface?> {
        val cjkRegular = fontFile("NotoSansCJKkr-Regular.otf")
        val cjkBold = fontFile("NotoSansCJKkr-Bold.otf")
        val krFont = fontFile("NotoSansKR.ttf")
        val regular = cjkRegular?.let { Typeface.createFromFile(it) }
            ?: krFont?.let { Typeface.createFromFile(it) }
        val bold = cjkBold?.let { Typeface.createFromFile(it) }
            ?: regular?.let { Typeface.create(it, Typeface.BOLD) }
        return regular to bold
    }

    private fun drawActivityToPng(
        decor: View,
        wPx: Int,
        hPx: Int,
        bg: Bg,
        file: File,
    ) {
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, wPx, hPx)
        val bitmap = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(canvas, wPx, hPx, bg)
        decor.draw(canvas)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        bitmap.recycle()
        println("screenshot saved: ${file.absolutePath}")
    }

    @Test
    fun renderAllAppsScreenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir().apply { mkdirs() }
        val (regular, bold) = screenshotFonts()
        // No saved favorites: this screenshot shows the plain name-sorted
        // list (the favorites-first grouping is covered by unit tests).
        SettingsStore(context).save(WidgetPrefs())
        val controller = Robolectric.buildActivity(AllAppsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        // Let the IO loader settle (shadow PM returns no apps), then inject fakes.
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        WidgetFixtures.seedFakeIcons(80)
        // Name-sorted order, as the real list produces.
        val labels = listOf(
            "가짜 메일", "가짜 사진", "가짜 시계", "가짜 음악", "가짜 지도", "가짜 카메라",
        )
        val items = labels.mapIndexed { i, label ->
            val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[i % 6])
            AppListItem(label, component, AppIcons.bitmap(context, component, 80))
        }
        activity.showApps(items)
        if (regular != null) applyFont(activity.window.decorView, regular, bold)
        drawActivityToPng(
            activity.window.decorView, 720, 1280, Bg.BUSY,
            File(outDir, "all_apps_screen.png"),
        )
        controller.pause().stop().destroy()
    }

    /**
     * Picker multi-select screenshot: favorites checked in the 즐겨찾기
     * section, one plain app additionally checked in 전체 앱, and the
     * fixed 완료 (N개) button at the bottom. Fictional apps only.
     */
    @Test
    fun renderAllAppsPickerScreenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir().apply { mkdirs() }
        val (regular, bold) = screenshotFonts()
        SettingsStore(context).save(WidgetPrefs())
        WidgetFixtures.seedFakeIcons(80)
        val labels = listOf(
            "가짜 메일", "가짜 사진", "가짜 시계", "가짜 음악", "가짜 지도", "가짜 카메라",
        )
        val items = labels.mapIndexed { i, label ->
            val component = WidgetFixtures.fakeComponent(WidgetFixtures.FAKE_SHORTCUTS[i % 6])
            AppListItem(label, component, AppIcons.bitmap(context, component, 80))
        }
        // 가짜 음악(4번 컴포넌트)과 가짜 메일(1번)이 이미 등록되어 체크됨.
        val initialSelection = listOf(
            WidgetFixtures.FAKE_SHORTCUTS[3],
            WidgetFixtures.FAKE_SHORTCUTS[0],
        )
        val controller = Robolectric.buildActivity(
            AllAppsActivity::class.java,
            AllAppsActivity.pickerIntent(context, initialSelection),
        ).create().start().resume()
        val activity = controller.get()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        activity.showApps(items)
        // Check one more plain app (가짜 지도) so 완료 reads 완료 (3개).
        val list = activity.findViewById<android.widget.ListView>(R.id.list_all_apps)
        val adapter = list.adapter
        val position = (0 until adapter.count).first { pos ->
            (adapter.getItem(pos) as? AppListRow.App)?.item?.label == "가짜 지도"
        }
        (adapter.getView(position, null, list) as ViewGroup).performClick()
        if (regular != null) applyFont(activity.window.decorView, regular, bold)
        drawActivityToPng(
            activity.window.decorView, 720, 1280, Bg.BUSY,
            File(outDir, "all_apps_picker.png"),
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun renderSettingsShortcutsScreenshot() {
        context.resources.displayMetrics.apply {
            @Suppress("DEPRECATION")
            scaledDensity = 2f
            density = 2f
        }
        val outDir = screenshotsDir().apply { mkdirs() }
        val (regular, bold) = screenshotFonts()
        WidgetFixtures.seedFakeIcons(80)
        SettingsStore(context).save(
            WidgetPrefs(appShortcutComponents = WidgetFixtures.FAKE_SHORTCUTS),
        )
        val controller = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume()
        val activity = controller.get()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        if (regular != null) applyFont(activity.window.decorView, regular, bold)
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1400, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 720, 1400)
        val scroll = activity.findViewById<android.widget.ScrollView>(R.id.settings_scroll)
        val target = activity.findViewById<View>(R.id.app_shortcut_list)
        scroll.scrollTo(0, (target.top - 140).coerceAtLeast(0))
        val bitmap = Bitmap.createBitmap(720, 1400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackground(canvas, 720, 1400, Bg.BUSY)
        decor.draw(canvas)
        FileOutputStream(File(outDir, "settings_app_shortcuts.png")).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        bitmap.recycle()
        println("screenshot saved: settings_app_shortcuts.png")
        controller.pause().stop().destroy()
    }

    private fun drawBackground(canvas: Canvas, w: Int, h: Int, bg: Bg) {
        when (bg) {
            Bg.WHITE -> canvas.drawColor(Color.rgb(0xF4, 0xF4, 0xEF))
            Bg.DARK -> canvas.drawColor(Color.rgb(0x10, 0x16, 0x0F))
            Bg.BUSY -> {
                // Brick courses.
                val brickPaint = Paint().apply { color = Color.rgb(0xB0, 0x7A, 0x62) }
                val mortarPaint = Paint().apply { color = Color.rgb(0xE2, 0xD8, 0xCC) }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mortarPaint)
                val brickH = h / 28f
                val brickW = w / 5f
                var row = 0
                var y = 0f
                while (y < h) {
                    var x = if (row % 2 == 0) 0f else -brickW / 2
                    while (x < w) {
                        canvas.drawRect(x + 3f, y + 3f, x + brickW - 3f, y + brickH - 3f, brickPaint)
                        x += brickW
                    }
                    y += brickH
                    row++
                }
                // Leafy canopy blobs over the bricks.
                val leafPaint = Paint().apply { color = Color.argb(140, 0x2E, 0x6B, 0x35) }
                val lightPaint = Paint().apply { color = Color.argb(100, 0x86, 0xC0, 0x5E) }
                var seed = 42
                fun rand(mod: Int): Int {
                    seed = (seed * 1103515245 + 12345) and 0x7fffffff
                    return seed % mod
                }
                repeat(110) {
                    val r = (w * (0.02f + rand(100) / 1100f))
                    val cx = rand(w.coerceAtLeast(1)).toFloat()
                    val cy = rand(h.coerceAtLeast(1)).toFloat()
                    canvas.drawCircle(cx, cy, r, if (it % 3 == 0) lightPaint else leafPaint)
                }
            }
        }
    }
}
