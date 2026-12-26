package com.deletehorizon.homewidget.robolectric

import com.deletehorizon.homewidget.data.CacheStore
import com.deletehorizon.homewidget.pure.MapSearchEntry
import com.deletehorizon.homewidget.pure.ScheduleLogic
import com.deletehorizon.homewidget.widget.WidgetRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class MapSearchCacheTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun dashboardJson(mapSearchesPart: String): String {
        val date = WidgetFixtures.TODAY
        return """{"itinerary":[{"id":"a","tripId":"t","tripTitle":"여행","title":"호텔","date":"$date","startTime":"15:00","placeName":"가상의 호텔","url":"https://home-lab.example.com/x"$mapSearchesPart}]}"""
    }

    @Test
    fun savedDashboardRoundTripsMapSearchesThroughCache() {
        val json = dashboardJson(
            ""","mapSearches":[
                {"type":"NAVER_MAP","label":"네이버 지도","keyword":"가상의 공원","href":"https://map.naver.com/p/search/x","appHref":"nmap://search?query=x"},
                {"type":"GOOGLE_MAP","label":"구글 지도","keyword":"가상의 공원","href":"https://www.google.com/maps/search/?api=1&query=x","appHref":null}
            ]""",
        )
        val cache = CacheStore(context)
        cache.saveGoodDashboard(json, Instant.now())
        // The cached body is preserved verbatim...
        assertEquals(json, cache.dashboardJson)

        // ...and reads back through the same model path the widget uses.
        val model = WidgetRenderer.buildModel(context).copy(now = WidgetFixtures.NOW)
        val merged = WidgetRenderer.mergedAnnotated(model)
        val item = merged.single().item
        assertEquals(
            listOf(
                MapSearchEntry(
                    "NAVER_MAP", "네이버 지도", "가상의 공원",
                    "https://map.naver.com/p/search/x", "nmap://search?query=x",
                ),
                MapSearchEntry(
                    "GOOGLE_MAP", "구글 지도", "가상의 공원",
                    "https://www.google.com/maps/search/?api=1&query=x", null,
                ),
            ),
            item.mapSearches,
        )
    }

    @Test
    fun oldCacheWithoutTheFieldReadsAsNull() {
        val cache = CacheStore(context)
        cache.saveGoodDashboard(dashboardJson(""), Instant.now())
        val model = WidgetRenderer.buildModel(context).copy(now = WidgetFixtures.NOW)
        val item = WidgetRenderer.mergedAnnotated(model).single().item
        assertNull(item.mapSearches)
    }

    @Test
    fun explicitEmptyListSurvivesTheCacheRoundTrip() {
        val cache = CacheStore(context)
        cache.saveGoodDashboard(dashboardJson(""","mapSearches":[]"""), Instant.now())
        val model = WidgetRenderer.buildModel(context).copy(now = WidgetFixtures.NOW)
        val item = WidgetRenderer.mergedAnnotated(model).single().item
        assertEquals(emptyList<MapSearchEntry>(), item.mapSearches)
    }

    @Test
    fun newerResponseOverOldCacheReplacesSearches() {
        val cache = CacheStore(context)
        fun mergedSearches() = WidgetRenderer.mergedAnnotated(
            WidgetRenderer.buildModel(context).copy(now = WidgetFixtures.NOW),
        ).single().item.mapSearches

        // 1.6.0-era cache body: no mapSearches field at all.
        cache.saveGoodDashboard(dashboardJson(""), Instant.now())
        assertNull(mergedSearches())

        // A 1.7.0 response overwrites the old cache body.
        cache.saveGoodDashboard(
            dashboardJson(
                ""","mapSearches":[{"type":"NAVER_MAP","label":"네이버 지도","keyword":"가상의 공원","href":"https://map.naver.com/p/search/x","appHref":"nmap://search?query=x"}]""",
            ),
            Instant.now(),
        )
        assertEquals(
            listOf(
                MapSearchEntry(
                    "NAVER_MAP", "네이버 지도", "가상의 공원",
                    "https://map.naver.com/p/search/x", "nmap://search?query=x",
                ),
            ),
            mergedSearches(),
        )

        // A later response with searches turned off overwrites again.
        cache.saveGoodDashboard(dashboardJson(""","mapSearches":[]"""), Instant.now())
        assertEquals(emptyList<MapSearchEntry>(), mergedSearches())
    }

    @Test
    fun deviceCalendarItemsHaveNoMapSearches() {
        val device = com.deletehorizon.homewidget.pure.DeviceEventRaw(
            9, "회의",
            WidgetFixtures.TODAY.atTime(13, 0)
                .atZone(com.deletehorizon.homewidget.pure.KST).toInstant(),
            WidgetFixtures.TODAY.atTime(14, 0)
                .atZone(com.deletehorizon.homewidget.pure.KST).toInstant(),
            false, 7, null, 1, 1, "회의실",
        )
        assertNull(ScheduleLogic.toUnified(device).mapSearches)
    }
}
