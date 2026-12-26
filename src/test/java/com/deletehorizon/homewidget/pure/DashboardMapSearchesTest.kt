package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DashboardMapSearchesTest {

    private fun itemWith(mapSearchesJson: String): ItineraryItem {
        val json = """{"itinerary":[{"id":"a","title":"호텔","date":"2026-12-24"$mapSearchesJson}]}"""
        return DashboardParser.parse(json)!!.itinerary.single()
    }

    private fun entryJson(
        type: String = "NAVER_MAP",
        label: String = "네이버 지도",
        keyword: String = "가상의 공원",
        href: String = "https://map.naver.com/p/search/%EA%B0%80%EC%83%81",
        appHref: String? = "\"nmap://search?query=x&appname=com.deletehorizon.homewidget\"",
    ): String {
        val app = if (appHref == null) "" else ""","appHref":$appHref"""
        return """{"type":"$type","label":"$label","keyword":"$keyword","href":"$href"$app}"""
    }

    @Test
    fun absentFieldIsNull() {
        assertNull(itemWith("").mapSearches)
    }

    @Test
    fun explicitNullIsNull() {
        assertNull(itemWith(""","mapSearches":null""").mapSearches)
    }

    @Test
    fun emptyArrayIsEmptyListNotNull() {
        val searches = itemWith(""","mapSearches":[]""").mapSearches
        assertNotNull(searches)
        assertTrue(searches!!.isEmpty())
    }

    @Test
    fun nonArrayValueIsNull() {
        assertNull(itemWith(",\"mapSearches\":\"검색어\"").mapSearches)
        assertNull(itemWith(""","mapSearches":{}""").mapSearches)
    }

    @Test
    fun validEntriesParseAllFields() {
        val json = ""","mapSearches":[
            {"type":"NAVER_MAP","label":"네이버 지도","keyword":"가상의 공원","href":"https://map.naver.com/p/search/x","appHref":"nmap://search?query=x"},
            {"type":"GOOGLE_MAP","label":"구글 지도","keyword":"가상의 공원","href":"https://www.google.com/maps/search/?api=1&query=x","appHref":null}
        ]"""
        val searches = itemWith(json).mapSearches
        assertEquals(2, searches!!.size)
        assertEquals(
            MapSearchEntry(
                "NAVER_MAP", "네이버 지도", "가상의 공원",
                "https://map.naver.com/p/search/x", "nmap://search?query=x",
            ),
            searches[0],
        )
        assertEquals("GOOGLE_MAP", searches[1].type)
        assertNull(searches[1].appHref)
    }

    @Test
    fun unknownTypeIsKeptWhenLabelAndHrefAreFine() {
        val json = ""","mapSearches":[{"type":"FUTURE_MAP","label":"새 지도","keyword":"가상의 곳","href":"https://example.com/search?q=x"}]"""
        val searches = itemWith(json).mapSearches
        assertEquals(1, searches!!.size)
        assertEquals("FUTURE_MAP", searches[0].type)
        assertEquals("새 지도", searches[0].label)
    }

    @Test
    fun invalidEntriesAreDroppedIndividually() {
        val valid = entryJson(keyword = "살아있는 검색어")
        val badKeywordEmpty = entryJson(keyword = "")
        val badKeywordBlank = entryJson(keyword = "   ")
        val badLabelEmpty = entryJson(label = "")
        val badLabelBlank = entryJson(label = "  ")
        val badHrefHttp = entryJson(href = "http://map.naver.com/p/search/x")
        val badHrefScheme = entryJson(href = "nmap://search?query=x")
        val missingHref = """{"type":"NAVER_MAP","label":"네이버 지도","keyword":"가상의 공원"}"""
        val notAnObject = "\"검색어\""
        val json = ""","mapSearches":[$valid,$badKeywordEmpty,$badKeywordBlank,$badLabelEmpty,$badLabelBlank,$badHrefHttp,$badHrefScheme,$missingHref,$notAnObject]"""
        val searches = itemWith(json).mapSearches
        assertEquals(1, searches!!.size)
        assertEquals("살아있는 검색어", searches[0].keyword)
    }

    @Test
    fun nonStringFieldValuesAreNotCoerced() {
        // Numbers/booleans in mapSearches elements must not become
        // strings; only the type field may fall back to "".
        val badKeyword = """{"type":"NAVER_MAP","label":"네이버 지도","keyword":456,"href":"https://example.com/x"}"""
        val badLabel = """{"type":"NAVER_MAP","label":true,"keyword":"가상의 공원","href":"https://example.com/x"}"""
        val badHref = """{"type":"NAVER_MAP","label":"네이버 지도","keyword":"가상의 공원","href":123}"""
        val badTypeGoodRest = """{"type":123,"label":"네이버 지도","keyword":"가상의 공원","href":"https://example.com/x","appHref":42}"""
        val json = ""","mapSearches":[$badKeyword,$badLabel,$badHref,$badTypeGoodRest]"""
        val searches = itemWith(json).mapSearches
        assertEquals(1, searches!!.size)
        assertEquals("", searches[0].type)
        assertNull(searches[0].appHref)
    }

    @Test
    fun hrefMustBePlainHttps() {
        val userinfo = entryJson(href = "https://user@example.com/x")
        val javascript = entryJson(href = "javascript:alert(1)")
        val intentHref = entryJson(href = "intent://x#Intent;scheme=https;end")
        val json = ""","mapSearches":[$userinfo,$javascript,$intentHref]"""
        val searches = itemWith(json).mapSearches
        assertNotNull(searches)
        assertTrue(searches!!.isEmpty())
    }

    @Test
    fun keywordLengthLimitIsSixtyAfterTrim() {
        val sixty = "가".repeat(60)
        val sixtyOne = "가".repeat(61)
        val json = ""","mapSearches":[${entryJson(keyword = sixty)},${entryJson(keyword = sixtyOne)}]"""
        val searches = itemWith(json).mapSearches
        assertEquals(1, searches!!.size)
        assertEquals(sixty, searches[0].keyword)
    }

    @Test
    fun keywordAndLabelAreTrimmed() {
        val json = ""","mapSearches":[${entryJson(keyword = "  가상의 공원  ", label = " 네이버 지도 ")}]"""
        val searches = itemWith(json).mapSearches
        assertEquals("가상의 공원", searches!!.single().keyword)
        assertEquals("네이버 지도", searches[0].label)
    }

    @Test
    fun badAppHrefBecomesNullButEntrySurvives() {
        val badScheme = entryJson(appHref = "\"javascript:alert(1)\"")
        val http = entryJson(appHref = "\"http://example.com/x\"")
        val https = entryJson(appHref = "\"https://example.com/app\"")
        val json = ""","mapSearches":[$badScheme,$http,$https]"""
        val searches = itemWith(json).mapSearches
        assertEquals(3, searches!!.size)
        assertNull(searches[0].appHref)
        assertNull(searches[1].appHref)
        assertEquals("https://example.com/app", searches[2].appHref)
    }

    @Test
    fun moreThanTenValidEntriesAreCappedAtTen() {
        val entries = (1..11).joinToString(",") { i ->
            entryJson(keyword = "검색어 $i")
        }
        val searches = itemWith(""","mapSearches":[$entries]""").mapSearches
        assertEquals(10, searches!!.size)
        assertEquals("검색어 1", searches.first().keyword)
        assertEquals("검색어 10", searches.last().keyword)
    }

    @Test
    fun allInvalidEntriesGiveEmptyListNotNull() {
        val json = ""","mapSearches":[${entryJson(keyword = "")}]"""
        val searches = itemWith(json).mapSearches
        assertNotNull(searches)
        assertTrue(searches!!.isEmpty())
    }

    @Test
    fun unifiedCarriesTheDistinction() {
        val withSearches = ItineraryItem(
            id = "a", tripId = "t", tripTitle = "여행", title = "호텔",
            date = LocalDate.of(2026, 12, 24),
            mapSearches = listOf(
                MapSearchEntry("NAVER_MAP", "네이버 지도", "가상의 공원", "https://example.com/x"),
            ),
        )
        assertEquals(withSearches.mapSearches, ScheduleLogic.toUnified(withSearches).mapSearches)

        val absent = withSearches.copy(mapSearches = null)
        assertNull(ScheduleLogic.toUnified(absent).mapSearches)

        val off = withSearches.copy(mapSearches = emptyList())
        assertEquals(emptyList<MapSearchEntry>(), ScheduleLogic.toUnified(off).mapSearches)
    }
}
