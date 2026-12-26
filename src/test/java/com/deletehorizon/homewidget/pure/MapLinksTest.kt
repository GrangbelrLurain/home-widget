package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

class MapLinksTest {

    // ---- provider detection: Google ----

    @Test
    fun googleHostsAccepted() {
        val accepted = listOf(
            "https://maps.app.goo.gl/abc123",
            "https://google.com/maps",
            "https://www.google.com/maps/search/?api=1&query=x",
            "https://maps.google.com/",
            "https://google.de/maps",
            "https://www.google.co.kr/maps",
            "https://maps.google.co.kr/",
            "https://www.google.co.uk/",
            "https://google.co.jp/",
        )
        for (url in accepted) {
            assertEquals("url=$url", MapProvider.GOOGLE, MapLinks.providerOf(url))
        }
    }

    @Test
    fun googleHostsRejected() {
        val rejected = listOf(
            "http://www.google.com/maps", // https only
            "https://google.evil.com/maps",
            "https://www.google.evil.com/maps",
            "https://google.com.evil.com/maps",
            "https://evilgoogle.com/maps",
            "https://www.evilgoogle.com/",
            "https://google.evil.kr/",
            "https://google.com@evil.com/maps", // userinfo + wrong host
            "https://user@google.com/maps", // userinfo
            "https://user:pass@maps.app.goo.gl/abc",
            "https://evil.com/?next=https://google.com",
            "https://googlemaps.com/",
            "https://maps.app.goo.gl.evil.com/abc",
            "ftp://google.com/",
            "https://sub.maps.app.goo.gl/abc",
            "",
            "not a url",
        )
        for (url in rejected) {
            assertNull("url=$url", MapLinks.providerOf(url))
        }
        assertNull(MapLinks.providerOf(null))
    }

    // ---- provider detection: Naver ----

    @Test
    fun naverHostsAccepted() {
        val accepted = listOf(
            "https://naver.me/abc123",
            "https://naver.com/",
            "https://map.naver.com/p/search/x",
            "https://www.naver.com/",
            "https://m.naver.com/",
            "https://sub.map.naver.com/",
        )
        for (url in accepted) {
            assertEquals("url=$url", MapProvider.NAVER, MapLinks.providerOf(url))
        }
    }

    @Test
    fun naverHostsRejected() {
        val rejected = listOf(
            "http://map.naver.com/",
            "https://naver.evil.com/",
            "https://evilnaver.com/",
            "https://naver.com.evil.com/",
            "https://naver.me.evil.com/",
            "https://sub.naver.me/",
            "https://naver.com@evil.com/",
            "https://user@map.naver.com/",
            "https://naver.kr/",
            "https://naver.me@evil.com/",
        )
        for (url in rejected) {
            assertNull("url=$url", MapLinks.providerOf(url))
        }
    }

    // ---- plan: coords ----

    @Test
    fun coordsPlanHasMapAndRouteButtons() {
        val plan = MapLinks.plan(
            address = "서울시 가상의로 12",
            placeName = "서울 호텔",
            lat = 37.5665,
            lng = 126.978,
            mapUrl = null,
        )
        assertEquals("네이버 지도", plan.naverMap?.label)
        assertEquals("구글 지도", plan.googleMap?.label)
        assertTrue(plan.naverMap!!.url.startsWith("nmap://search?query="))
        assertTrue(plan.naverMap!!.url.endsWith("&appname=com.deletehorizon.homewidget"))
        assertTrue(plan.googleMap!!.url.startsWith("https://www.google.com/maps/search/?api=1&query="))
        // With coordinates the map opens at those coordinates (percent-encoded).
        assertTrue(plan.naverMap!!.url.contains("query=37.5665%2C126.978"))
        assertTrue(plan.googleMap!!.url.contains("query=37.5665%2C126.978"))
        assertEquals(
            "https://map.naver.com/p/search/37.5665%2C126.978",
            plan.naverMap!!.fallbackUrl,
        )
        // Routes.
        assertEquals("네이버 길찾기", plan.naverRoute?.label)
        assertEquals("구글 길찾기", plan.googleRoute?.label)
        assertEquals(
            "nmap://route/car?dlat=37.5665&dlng=126.978" +
                "&dname=${MapLinks.encode("서울 호텔")}&appname=com.deletehorizon.homewidget",
            plan.naverRoute!!.url,
        )
        assertEquals(
            "https://map.naver.com/p/search/${MapLinks.encode("서울 호텔")}",
            plan.naverRoute!!.fallbackUrl,
        )
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=37.5665%2C126.978",
            plan.googleRoute!!.url,
        )
    }

    @Test
    fun coordsOnlyPlanSearchesByCoordinates() {
        val plan = MapLinks.plan(address = null, placeName = null, lat = 37.5, lng = 127.0, mapUrl = null)
        assertEquals("네이버 지도", plan.naverMap?.label)
        assertTrue(plan.naverMap!!.url.contains("query=37.5%2C127"))
        assertTrue(plan.googleMap!!.url.contains("query=37.5%2C127"))
        // No destination name: the dname parameter is omitted entirely.
        assertEquals(
            "nmap://route/car?dlat=37.5&dlng=127&appname=com.deletehorizon.homewidget",
            plan.naverRoute!!.url,
        )
        assertEquals(
            "https://map.naver.com/p/search/37.5%2C127",
            plan.naverRoute!!.fallbackUrl,
        )
    }

    @Test
    fun coordinatesTakePrecedenceOverAddressAndPlace() {
        val withAddress = MapLinks.plan("주소지", "장소명", 37.5, 127.0, null)
        assertTrue(withAddress.googleMap!!.url.contains("query=37.5%2C127"))
        val placeOnly = MapLinks.plan(null, "장소명", 37.5, 127.0, null)
        assertTrue(placeOnly.googleMap!!.url.contains("query=37.5%2C127"))
        val naver = MapLinks.plan("주소지", null, 37.5, 127.0, null)
        assertTrue(naver.naverMap!!.url.contains("query=37.5%2C127"))
    }

    @Test
    fun coordinatesOutsideKoreaHaveNoNaverRoute() {
        val plan = MapLinks.plan(null, "멀리 있는 곳", 0.0, 0.0, null)
        assertNull(plan.naverRoute)
        assertNotNull(plan.googleRoute)
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=0%2C0",
            plan.googleRoute!!.url,
        )
        // Map buttons still exist.
        assertEquals("네이버 지도", plan.naverMap?.label)
        assertEquals("구글 지도", plan.googleMap?.label)
    }

    @Test
    fun naverRouteRangeBoundaries() {
        fun route(lat: Double, lng: Double) =
            MapLinks.plan(null, null, lat, lng, null).naverRoute
        assertNotNull(route(31.43, 122.37))
        assertNotNull(route(44.35, 132.00))
        assertNotNull(route(37.5665, 126.978))
        assertNull(route(31.429, 126.978))
        assertNull(route(44.351, 126.978))
        assertNull(route(37.5665, 122.369))
        assertNull(route(37.5665, 132.001))
    }

    @Test
    fun invalidCoordinatePairFallsBackToSearchLabels() {
        val latOnly = MapLinks.plan("주소지", null, 37.5, null, null)
        assertNull(latOnly.naverRoute)
        assertNull(latOnly.googleRoute)
        assertEquals("네이버에서 검색", latOnly.naverMap?.label)
        val outOfRange = MapLinks.plan("주소지", null, 999.0, 127.0, null)
        assertNull(outOfRange.googleRoute)
        assertEquals("구글에서 검색", outOfRange.googleMap?.label)
    }

    // ---- plan: stored mapUrl ----

    @Test
    fun storedNaverUrlUsedVerbatim() {
        val stored = "https://map.naver.com/p/search/%EC%84%9C%EC%9A%B8?x=1&y=2"
        val plan = MapLinks.plan("주소지", "장소명", 37.5, 127.0, stored)
        assertEquals(stored, plan.naverMap!!.url)
        assertEquals("네이버 지도", plan.naverMap!!.label)
        assertNull(plan.naverMap!!.fallbackUrl)
        // The other provider is computed from the coordinates.
        assertTrue(plan.googleMap!!.url.contains("query=37.5%2C127"))
    }

    @Test
    fun storedGoogleUrlUsedVerbatim() {
        val stored = "https://maps.app.goo.gl/AbC123?x=1"
        val plan = MapLinks.plan(null, "장소명", 37.5, 127.0, stored)
        assertEquals(stored, plan.googleMap!!.url)
        assertEquals("구글 지도", plan.googleMap!!.label)
        assertNotNull(plan.naverMap)
    }

    @Test
    fun storedUrlAloneShowsOnlyItsProvider() {
        val plan = MapLinks.plan(null, null, null, null, "https://map.naver.com/p/search/x")
        assertEquals("네이버 지도", plan.naverMap?.label)
        assertNull(plan.googleMap)
        assertNull(plan.naverRoute)
        assertNull(plan.googleRoute)
    }

    @Test
    fun untrustedStoredUrlIsNeverOpened() {
        val evil = "https://google.evil.com/steal"
        val withCoords = MapLinks.plan(null, null, 37.5, 127.0, evil)
        assertTrue(withCoords.naverMap!!.url.startsWith("nmap://search"))
        assertTrue(withCoords.googleMap!!.url.startsWith("https://www.google.com/maps/search"))
        val httpStored = MapLinks.plan("주소지", null, null, null, "http://map.naver.com/x")
        assertEquals("네이버에서 검색", httpStored.naverMap?.label)
        assertTrue(httpStored.naverMap!!.url.startsWith("nmap://search"))
    }

    // ---- plan: search mode & empty ----

    @Test
    fun addressOnlyUsesSearchLabelsWithAddressFirst() {
        val plan = MapLinks.plan("주소지", "장소명", null, null, null)
        assertEquals("네이버에서 검색", plan.naverMap?.label)
        assertEquals("구글에서 검색", plan.googleMap?.label)
        assertEquals(MapLinks.naverAppSearchUrl("주소지"), plan.naverMap!!.url)
        assertEquals(MapLinks.googleSearchUrl("주소지"), plan.googleMap!!.url)
        assertNull(plan.naverRoute)
        assertNull(plan.googleRoute)
    }

    @Test
    fun placeOnlyUsesSearchLabelsWithPlaceName() {
        val plan = MapLinks.plan(null, "장소명", null, null, null)
        assertEquals(MapLinks.naverAppSearchUrl("장소명"), plan.naverMap!!.url)
        assertEquals(MapLinks.googleSearchUrl("장소명"), plan.googleMap!!.url)
        assertEquals(MapLinks.naverWebSearchUrl("장소명"), plan.naverMap!!.fallbackUrl)
    }

    @Test
    fun nothingMeansNoButtons() {
        val plan = MapLinks.plan(null, null, null, null, null)
        assertTrue(plan.isEmpty)
        val blanks = MapLinks.plan(" ", "", null, null, " ")
        assertTrue(blanks.isEmpty)
    }

    @Test
    fun urlLikePlaceYieldsNoSearchButtons() {
        // Device calendar location holding a meeting link: no map search.
        val device = UnifiedScheduleItem(
            source = ScheduleSource.DEVICE,
            title = "화상 회의",
            place = "https://meet.example.com/abc-defg",
            date = LocalDate.of(2026, 12, 24),
            deviceEventId = 42,
        )
        assertTrue(MapLinks.plan(device).isEmpty)
        val wwwPlace = MapLinks.plan(null, "www.example.com/room", null, null, null)
        assertTrue(wwwPlace.isEmpty)
    }

    @Test
    fun mixedUrlPlaceYieldsNoMapButtons() {
        // A place that merely contains a link is not used as a search query.
        val mixed = MapLinks.plan(null, "회의실 https://meet.example.com/abc", null, null, null)
        assertTrue(mixed.isEmpty)
        val mixedWww = MapLinks.plan(null, "회의실 www.example.com/room", null, null, null)
        assertTrue(mixedWww.isEmpty)
        assertTrue(MapLinks.isUrlLike("회의실 https://meet.example.com/abc"))
    }

    @Test
    fun deviceLocationUsesSearchMode() {
        val device = UnifiedScheduleItem(
            source = ScheduleSource.DEVICE,
            title = "팀 회의",
            place = "회의실",
            date = LocalDate.of(2026, 12, 24),
            deviceEventId = 7,
        )
        val plan = MapLinks.plan(device)
        assertEquals("네이버에서 검색", plan.naverMap?.label)
        assertEquals(MapLinks.googleSearchUrl("회의실"), plan.googleMap!!.url)
        assertNull(plan.naverRoute)
    }

    // ---- encoding & coordinate spelling ----

    @Test
    fun encodingCoversSpacesAndSpecials() {
        assertEquals("%EC%84%9C%EC%9A%B8%20%ED%98%B8%ED%85%94", MapLinks.encode("서울 호텔"))
        assertEquals("a%26b%3Fc%2Fd%2Be", MapLinks.encode("a&b?c/d+e"))
        assertEquals("abc-._~123", MapLinks.encode("abc-._~123"))
        val plan = MapLinks.plan(null, "카페 & 베이커리?", null, null, null)
        assertTrue(plan.googleMap!!.url.contains("%26"))
        assertFalseContainsSpace(plan.googleMap!!.url)
    }

    private fun assertFalseContainsSpace(url: String) {
        assertTrue("url must not contain a raw space: $url", !url.contains(" "))
    }

    @Test
    fun coordinatesUseDotDecimalInAnyLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("37.5", MapLinks.formatCoordinate(37.5))
            assertEquals("127", MapLinks.formatCoordinate(127.0))
            val plan = MapLinks.plan(null, null, 37.5, 127.25, null)
            assertEquals(
                "https://www.google.com/maps/dir/?api=1&destination=37.5%2C127.25",
                plan.googleRoute!!.url,
            )
            assertTrue(plan.naverRoute!!.url.contains("dlat=37.5&dlng=127.25"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun itineraryUnifiedCarriesMapFields() {
        val item = ItineraryItem(
            id = "it-9", tripId = "t", tripTitle = "여행", title = "호텔",
            date = LocalDate.of(2026, 12, 24), startTime = LocalTime.of(15, 0),
            placeName = "호텔", url = "https://home-lab.example.com/x",
            address = "주소지", lat = 37.5, lng = 127.0,
            mapUrl = "https://maps.app.goo.gl/abc",
        )
        val unified = ScheduleLogic.toUnified(item)
        assertEquals("it-9", unified.itineraryId)
        assertEquals("주소지", unified.address)
        assertEquals(37.5, unified.lat)
        assertEquals(127.0, unified.lng)
        assertEquals("https://maps.app.goo.gl/abc", unified.mapUrl)
        assertEquals("https://maps.app.goo.gl/abc", MapLinks.plan(unified).googleMap!!.url)
    }
}
