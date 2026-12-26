package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MapSearchDisplayTest {

    private fun entry(
        type: String = "NAVER_MAP",
        label: String = "네이버 지도",
        keyword: String = "가상의 공원",
        href: String = "https://map.naver.com/p/search/x",
        appHref: String? = "nmap://search?query=x",
    ) = MapSearchEntry(type, label, keyword, href, appHref)

    private fun googleEntry(keyword: String = "가상의 공원") = entry(
        type = "GOOGLE_MAP",
        label = "구글 지도",
        keyword = keyword,
        href = "https://www.google.com/maps/search/?api=1&query=x",
        appHref = null,
    )

    private fun unified(
        lat: Double? = null,
        lng: Double? = null,
        mapUrl: String? = null,
        mapSearches: List<MapSearchEntry>? = null,
    ) = UnifiedScheduleItem(
        source = ScheduleSource.ITINERARY,
        title = "일정",
        date = LocalDate.of(2026, 12, 24),
        lat = lat,
        lng = lng,
        mapUrl = mapUrl,
        mapSearches = mapSearches,
    )

    // ---- button text & accessibility ----

    @Test
    fun buttonLabelStripsOnlyTrailingMapWord() {
        assertEquals("네이버", MapLinks.mapSearchButtonLabel("네이버 지도"))
        assertEquals("구글", MapLinks.mapSearchButtonLabel("구글 지도"))
        assertEquals("새", MapLinks.mapSearchButtonLabel("새 지도"))
        // No trailing " 지도": kept whole.
        assertEquals("카카오맵", MapLinks.mapSearchButtonLabel("카카오맵"))
        assertEquals("지도", MapLinks.mapSearchButtonLabel("지도"))
        assertEquals("네이버 지도 앱", MapLinks.mapSearchButtonLabel("네이버 지도 앱"))
    }

    @Test
    fun contentDescriptionUsesFullLabelAndKeyword() {
        assertEquals(
            "네이버 지도에서 가상의 공원 검색",
            MapLinks.mapSearchContentDescription(entry()),
        )
        assertEquals(
            "구글 지도에서 속초 카페 검색",
            MapLinks.mapSearchContentDescription(googleEntry("속초 카페")),
        )
    }

    // ---- grouping ----

    @Test
    fun groupingMergesSameKeywordInServerOrder() {
        val entries = listOf(
            entry(keyword = "설악산"),
            googleEntry("설악산"),
            entry(keyword = "속초 카페"),
            googleEntry("속초 카페"),
        )
        val groups = MapLinks.groupMapSearchesByKeyword(entries)
        assertEquals(listOf("설악산", "속초 카페"), groups.map { it.first })
        assertEquals(
            listOf("NAVER_MAP", "GOOGLE_MAP"),
            groups[0].second.map { it.type },
        )
        assertEquals(
            listOf("NAVER_MAP", "GOOGLE_MAP"),
            groups[1].second.map { it.type },
        )
    }

    @Test
    fun groupingHandlesInterleavedKeywords() {
        val entries = listOf(
            entry(keyword = "가"),
            entry(keyword = "나"),
            googleEntry("가"),
        )
        val groups = MapLinks.groupMapSearchesByKeyword(entries)
        assertEquals(listOf("가", "나"), groups.map { it.first })
        assertEquals(2, groups[0].second.size)
        assertEquals(1, groups[1].second.size)
    }

    // ---- open targets & scheme policy ----

    @Test
    fun openTargetsPreferAppHrefThenHref() {
        assertEquals(
            listOf("nmap://search?query=x", "https://map.naver.com/p/search/x"),
            MapLinks.mapSearchOpenTargets(entry()),
        )
        assertEquals(
            listOf("https://www.google.com/maps/search/?api=1&query=x"),
            MapLinks.mapSearchOpenTargets(googleEntry()),
        )
    }

    @Test
    fun openTargetsDropDisallowedSchemesAtOpenTime() {
        val badApp = entry(appHref = "javascript:alert(1)")
        assertEquals(
            listOf("https://map.naver.com/p/search/x"),
            MapLinks.mapSearchOpenTargets(badApp),
        )
        val bothBad = entry(
            appHref = "tel:123",
            href = "intent://x#Intent;scheme=https;end",
        )
        assertTrue(MapLinks.mapSearchOpenTargets(bothBad).isEmpty())
    }

    @Test
    fun allowedOpenUrlAcceptsOnlyHttpsAndNmap() {
        assertTrue(MapLinks.isAllowedMapSearchOpenUrl("https://example.com/x"))
        assertTrue(MapLinks.isAllowedMapSearchOpenUrl("nmap://search?query=x"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("http://example.com/x"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("javascript:alert(1)"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("tel:123"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl(""))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl(null))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("https://user@example.com/x"))
        assertTrue(MapLinks.isHttpsMapSearchHref("https://example.com/x"))
        assertFalse(MapLinks.isHttpsMapSearchHref("nmap://search?query=x"))
    }

    @Test
    fun hrefTargetMustBeHttpsEvenWhenHandBuilt() {
        // href is the web fallback: an nmap (or any non-https) href is
        // never an open target, unlike appHref.
        assertTrue(
            MapLinks.mapSearchOpenTargets(
                entry(href = "nmap://search?query=x", appHref = null),
            ).isEmpty(),
        )
        assertEquals(
            listOf("nmap://search?query=x"),
            MapLinks.mapSearchOpenTargets(
                entry(href = "nmap://search?query=x", appHref = "nmap://search?query=x"),
            ),
        )
        // A disallowed appHref drops out, leaving the https href.
        assertEquals(
            listOf("https://map.naver.com/p/search/x"),
            MapLinks.mapSearchOpenTargets(entry(appHref = "javascript:alert(1)")),
        )
    }

    @Test
    fun nmapTargetsNeedAnAuthority() {
        assertTrue(MapLinks.isAllowedMapSearchOpenUrl("nmap://search?query=x"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("nmap://"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("nmap:///path"))
        assertFalse(MapLinks.isAllowedMapSearchOpenUrl("nmap:search"))
        assertEquals(
            listOf("https://map.naver.com/p/search/x"),
            MapLinks.mapSearchOpenTargets(entry(appHref = "nmap://")),
        )
    }

    // ---- plan-button visibility combinations ----

    @Test
    fun coordinatesKeepPlanButtonsWhateverTheSearchList() {
        val coords = 37.5 to 127.0
        assertTrue(
            MapLinks.shouldShowPlanMapButtons(
                unified(lat = coords.first, lng = coords.second, mapSearches = listOf(entry())),
            ),
        )
        assertTrue(
            MapLinks.shouldShowPlanMapButtons(
                unified(lat = coords.first, lng = coords.second, mapSearches = emptyList()),
            ),
        )
        assertTrue(
            MapLinks.shouldShowPlanMapButtons(
                unified(lat = coords.first, lng = coords.second, mapSearches = null),
            ),
        )
    }

    @Test
    fun storedLinkKeepsPlanButtonsAndUntrustedLinkDoesNot() {
        val stored = "https://map.naver.com/p/search/x"
        assertTrue(
            MapLinks.shouldShowPlanMapButtons(unified(mapUrl = stored, mapSearches = emptyList())),
        )
        assertTrue(
            MapLinks.shouldShowPlanMapButtons(unified(mapUrl = stored, mapSearches = listOf(entry()))),
        )
        // An untrusted stored host is not a stored link.
        assertFalse(
            MapLinks.shouldShowPlanMapButtons(
                unified(mapUrl = "https://google.evil.com/x", mapSearches = emptyList()),
            ),
        )
        // A lone coordinate is not coordinates either.
        assertFalse(
            MapLinks.shouldShowPlanMapButtons(unified(lat = 37.5, mapSearches = emptyList())),
        )
    }

    @Test
    fun withoutLinkOrCoordinatesOnlyAbsentFieldKeepsNameSearch() {
        assertTrue(MapLinks.shouldShowPlanMapButtons(unified(mapSearches = null)))
        assertFalse(MapLinks.shouldShowPlanMapButtons(unified(mapSearches = emptyList())))
        assertFalse(
            MapLinks.shouldShowPlanMapButtons(unified(mapSearches = listOf(entry()))),
        )
    }
}
