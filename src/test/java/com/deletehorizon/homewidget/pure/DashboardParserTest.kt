package com.deletehorizon.homewidget.pure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class DashboardParserTest {

    private val fullJson = """
        {
          "v": 1,
          "generatedAt": "2026-12-23T00:00:00.000Z",
          "timezone": "Asia/Seoul",
          "weather": {
            "temperatureC": 12.4,
            "apparentC": 11.1,
            "code": 61,
            "isDay": true,
            "todayMinC": 8.0,
            "todayMaxC": 15.2,
            "pm10": 35,
            "pm25": 18,
            "pm10Grade": "MODERATE",
            "pm25Grade": "MODERATE",
            "observedAt": "2026-12-23T00:00:00.000Z",
            "unknownFutureField": true
          },
          "itinerary": [
            {
              "id": "it-1",
              "tripId": "trip-9",
              "tripTitle": "겨울 여행",
              "title": "호텔 체크인",
              "date": "2026-12-24",
              "startTime": "15:00",
              "placeName": "서울 호텔",
              "url": "https://home-lab.example.com/trips/trip-9/itinerary/it-1"
            },
            {
              "id": "it-2",
              "tripId": "trip-9",
              "tripTitle": "겨울 여행",
              "title": "자유 일정",
              "date": "2026-12-25",
              "startTime": null,
              "placeName": null,
              "url": "https://home-lab.example.com/trips/trip-9/itinerary/it-2"
            }
          ],
          "agents": {
            "reportedAt": "2026-12-23T00:05:00.000Z",
            "bots": [
              {"name": "코덱스", "state": "WORKING", "activeWorkers": 2},
              {"name": "클로드", "state": "NEEDS_ATTENTION", "activeWorkers": 0}
            ],
            "usage": [
              {
                "provider": "claude",
                "status": "OK",
                "windows": [
                  {"kind": "SESSION", "usedPercent": 28, "resetsAt": "2026-12-23T05:00:00.000Z"},
                  {"kind": "WEEKLY", "usedPercent": 61, "resetsAt": null}
                ]
              },
              {"provider": "antigravity", "status": "UNAVAILABLE", "windows": []}
            ]
          }
        }
    """.trimIndent()

    @Test
    fun parsesFullDashboard() {
        val d = DashboardParser.parse(fullJson)
        assertNotNull(d)
        assertEquals(Instant.parse("2026-12-23T00:00:00.000Z"), d!!.generatedAt)
        assertEquals("Asia/Seoul", d.timezone)
        val w = d.weather!!
        assertEquals(12.4, w.temperatureC, 0.001)
        assertEquals(61, w.code)
        assertEquals(35, w.pm10)
        assertEquals(PmGrade.MODERATE, w.pm10Grade)
        assertEquals(2, d.itinerary.size)
        assertEquals(LocalDate.of(2026, 12, 24), d.itinerary[0].date)
        assertEquals(LocalTime.of(15, 0), d.itinerary[0].startTime)
        assertNull(d.itinerary[1].startTime)
        assertNull(d.itinerary[1].placeName)
        assertEquals(2, d.agents!!.bots.size)
        assertEquals(BotState.WORKING, d.agents!!.bots[0].state)
        assertEquals(28, d.agents!!.usage[0].windows[0].usedPercent)
        assertEquals(Instant.parse("2026-12-23T05:00:00.000Z"), d.agents!!.usage[0].windows[0].resetsAt)
        assertEquals(UsageStatus.UNAVAILABLE, d.agents!!.usage[1].status)
    }

    @Test
    fun toleratesNullSections() {
        val d = DashboardParser.parse("""{"v":1,"weather":null,"itinerary":[],"agents":null}""")
        assertNotNull(d)
        assertNull(d!!.weather)
        assertNull(d.agents)
        assertTrue(d.itinerary.isEmpty())
    }

    @Test
    fun toleratesMissingSectionsAndUnknownFields() {
        val d = DashboardParser.parse("""{"something":123}""")
        assertNotNull(d)
        assertNull(d!!.weather)
        assertNull(d.agents)
    }

    @Test
    fun malformedTopLevelReturnsNull() {
        assertNull(DashboardParser.parse("not json"))
        assertNull(DashboardParser.parse(""))
        assertNull(DashboardParser.parse("[1,2,3]"))
    }

    @Test
    fun gradesFallBackFromValuesWhenServerOmitsThem() {
        val d = DashboardParser.parse(
            """{"weather":{"temperatureC":5.0,"code":0,"pm10":90,"pm25":10,"observedAt":"2026-12-23T00:00:00Z"}}"""
        )
        assertEquals(PmGrade.BAD, d!!.weather!!.pm10Grade)
        assertEquals(PmGrade.GOOD, d.weather!!.pm25Grade)
    }

    @Test
    fun skipsMalformedItineraryEntries() {
        val d = DashboardParser.parse(
            """{"itinerary":[{"title":"잘못된 날짜","date":"nope"},{"title":"정상","date":"2026-12-24"}]}"""
        )
        assertEquals(1, d!!.itinerary.size)
        assertEquals("정상", d.itinerary[0].title)
    }
}
