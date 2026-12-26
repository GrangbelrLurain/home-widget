package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DashboardMapFieldsTest {

    @Test
    fun oldServerWithoutMapFieldsParsesWithNulls() {
        val json = """{"itinerary":[{"id":"a","tripId":"t","tripTitle":"여행","title":"호텔","date":"2026-12-24","startTime":"15:00","placeName":"호텔","url":"https://home-lab.example.com/x"}]}"""
        val d = DashboardParser.parse(json)!!
        val item = d.itinerary.single()
        assertNull(item.address)
        assertNull(item.lat)
        assertNull(item.lng)
        assertNull(item.mapUrl)
    }

    @Test
    fun newServerFieldsParse() {
        val json = """{"itinerary":[{"id":"a","title":"호텔","date":"2026-12-24","address":"서울시 가상의로 12","lat":37.5665,"lng":126.978,"mapUrl":"https://maps.app.goo.gl/abc"}]}"""
        val item = DashboardParser.parse(json)!!.itinerary.single()
        assertEquals("서울시 가상의로 12", item.address)
        assertEquals(37.5665, item.lat)
        assertEquals(126.978, item.lng)
        assertEquals("https://maps.app.goo.gl/abc", item.mapUrl)
    }

    @Test
    fun coordinatesKeptOnlyAsValidPair() {
        fun item(latJson: String, lngJson: String) = DashboardParser.parse(
            """{"itinerary":[{"id":"a","title":"호텔","date":"2026-12-24","lat":$latJson,"lng":$lngJson}]}""",
        )!!.itinerary.single()

        val latOnly = item("37.5", "null")
        assertNull(latOnly.lat)
        assertNull(latOnly.lng)
        val lngOnly = item("null", "127.0")
        assertNull(lngOnly.lat)
        assertNull(lngOnly.lng)
        val outOfRangeLat = item("90.1", "127.0")
        assertNull(outOfRangeLat.lat)
        assertNull(outOfRangeLat.lng)
        val outOfRangeLng = item("37.5", "-180.1")
        assertNull(outOfRangeLng.lat)
        assertNull(outOfRangeLng.lng)
        val missing = item("37.5", "127.0").copy()
        assertEquals(37.5, missing.lat)
        val edges = item("-90.0", "180.0")
        assertEquals(-90.0, edges.lat)
        assertEquals(180.0, edges.lng)
    }

    @Test
    fun nullMapFieldsParseAsNull() {
        val json = """{"itinerary":[{"id":"a","title":"호텔","date":"2026-12-24","address":null,"lat":null,"lng":null,"mapUrl":null}]}"""
        val item = DashboardParser.parse(json)!!.itinerary.single()
        assertNull(item.address)
        assertNull(item.lat)
        assertNull(item.lng)
        assertNull(item.mapUrl)
    }

    @Test
    fun unifiedDropsHalfPairFromHandBuiltItems() {
        val item = ItineraryItem(
            id = "a", tripId = "t", tripTitle = "여행", title = "호텔",
            date = LocalDate.of(2026, 12, 24),
            lat = 37.5, lng = null,
        )
        val unified = ScheduleLogic.toUnified(item)
        assertNull(unified.lat)
        assertNull(unified.lng)
        assertTrue(MapLinks.plan(unified).isEmpty)
    }
}
