package com.deletehorizon.homewidget.pure

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * Tolerant parser for `GET {base}/api/v1/widget/dashboard?lat=&lon=`.
 * Unknown fields are ignored, null sections stay null,
 * malformed entries are skipped instead of failing the whole dashboard.
 * A completely malformed top-level body returns null.
 */
object DashboardParser {

    fun parse(json: String): Dashboard? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        return Dashboard(
            generatedAt = root.optInstant("generatedAt"),
            timezone = root.optStringOrNull("timezone"),
            weather = root.optJSONObject("weather")?.let { parseWeather(it) },
            itinerary = root.optJSONArray("itinerary")?.let { parseItinerary(it) } ?: emptyList(),
            agents = root.optJSONObject("agents")?.let { parseAgents(it) },
        )
    }

    private fun parseWeather(o: JSONObject): WeatherInfo? {
        val temp = o.optDoubleOrNull("temperatureC") ?: return null
        val code = o.optDoubleOrNull("code")?.toInt() ?: return null
        return WeatherInfo(
            temperatureC = temp,
            apparentC = o.optDoubleOrNull("apparentC"),
            code = code,
            isDay = !o.has("isDay") || o.isNull("isDay") || o.optBoolean("isDay", true),
            todayMinC = o.optDoubleOrNull("todayMinC"),
            todayMaxC = o.optDoubleOrNull("todayMaxC"),
            pm10 = o.optDoubleOrNull("pm10")?.toInt(),
            pm25 = o.optDoubleOrNull("pm25")?.toInt(),
            pm10Grade = o.optPmGrade("pm10Grade") ?: PmGradeFallback.pm10(o.optDoubleOrNull("pm10")?.toInt()),
            pm25Grade = o.optPmGrade("pm25Grade") ?: PmGradeFallback.pm25(o.optDoubleOrNull("pm25")?.toInt()),
            observedAt = o.optInstant("observedAt"),
        )
    }

    private fun parseItinerary(a: JSONArray): List<ItineraryItem> {
        val out = mutableListOf<ItineraryItem>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val dateStr = o.optStringOrNull("date") ?: continue
            val date = try {
                LocalDate.parse(dateStr)
            } catch (_: Exception) {
                continue
            }
            val title = o.optStringOrNull("title") ?: continue
            out += ItineraryItem(
                id = o.optStringOrNull("id") ?: "",
                tripId = o.optStringOrNull("tripId") ?: "",
                tripTitle = o.optStringOrNull("tripTitle") ?: "",
                title = title,
                date = date,
                startTime = o.optStringOrNull("startTime")?.let { parseTime(it) },
                placeName = o.optStringOrNull("placeName"),
                url = o.optStringOrNull("url") ?: "",
            )
        }
        return out
    }

    private fun parseAgents(o: JSONObject): AgentInfo {
        val bots = mutableListOf<AgentBot>()
        val botsArr = o.optJSONArray("bots")
        if (botsArr != null) {
            for (i in 0 until botsArr.length()) {
                val b = botsArr.optJSONObject(i) ?: continue
                val name = b.optStringOrNull("name") ?: continue
                bots += AgentBot(
                    name = name,
                    state = parseBotState(b.optStringOrNull("state")),
                    activeWorkers = b.optIntOrNull("activeWorkers") ?: 0,
                )
            }
        }
        val usage = mutableListOf<AgentUsage>()
        val usageArr = o.optJSONArray("usage")
        if (usageArr != null) {
            for (i in 0 until usageArr.length()) {
                val u = usageArr.optJSONObject(i) ?: continue
                val provider = u.optStringOrNull("provider") ?: continue
                val windows = mutableListOf<UsageWindow>()
                val wArr = u.optJSONArray("windows")
                if (wArr != null) {
                    for (j in 0 until wArr.length()) {
                        val w = wArr.optJSONObject(j) ?: continue
                        val kindStr = w.optStringOrNull("kind") ?: continue
                        val kind = try {
                            WindowKind.valueOf(kindStr.uppercase())
                        } catch (_: Exception) {
                            continue
                        }
                        windows += UsageWindow(
                            kind = kind,
                            usedPercent = w.optIntOrNull("usedPercent") ?: 0,
                            resetsAt = w.optInstant("resetsAt"),
                        )
                    }
                }
                usage += AgentUsage(
                    provider = provider,
                    status = parseUsageStatus(u.optStringOrNull("status")),
                    windows = windows,
                )
            }
        }
        return AgentInfo(reportedAt = o.optInstant("reportedAt"), bots = bots, usage = usage)
    }

    private fun parseBotState(s: String?): BotState = when (s?.uppercase()) {
        "WORKING" -> BotState.WORKING
        "IDLE" -> BotState.IDLE
        "NEEDS_ATTENTION" -> BotState.NEEDS_ATTENTION
        else -> BotState.UNKNOWN
    }

    private fun parseUsageStatus(s: String?): UsageStatus =
        if (s?.uppercase() == "UNAVAILABLE") UsageStatus.UNAVAILABLE else UsageStatus.OK

    private fun parseTime(s: String): LocalTime? {
        val t = s.trim()
        return try {
            if (t.length == 5) LocalTime.parse("$t:00") else LocalTime.parse(t)
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "")
        return v.ifEmpty { null }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun JSONObject.optIntOrNull(key: String): Int? = optDoubleOrNull(key)?.toInt()

    private fun JSONObject.optInstant(key: String): Instant? {
        val s = optStringOrNull(key) ?: return null
        return try {
            Instant.parse(s)
        } catch (_: Exception) {
            try {
                java.time.OffsetDateTime.parse(s).toInstant()
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun JSONObject.optPmGrade(key: String): PmGrade? {
        val s = optStringOrNull(key) ?: return null
        return try {
            PmGrade.valueOf(s.uppercase())
        } catch (_: Exception) {
            null
        }
    }
}

/** Korean PM grade thresholds, mirroring the server (PM10: 30/80/150, PM2.5: 15/35/75). */
object PmGradeFallback {
    fun pm10(value: Int?): PmGrade? {
        if (value == null || value < 0) return null
        return when {
            value <= 30 -> PmGrade.GOOD
            value <= 80 -> PmGrade.MODERATE
            value <= 150 -> PmGrade.BAD
            else -> PmGrade.VERY_BAD
        }
    }

    fun pm25(value: Int?): PmGrade? {
        if (value == null || value < 0) return null
        return when {
            value <= 15 -> PmGrade.GOOD
            value <= 35 -> PmGrade.MODERATE
            value <= 75 -> PmGrade.BAD
            else -> PmGrade.VERY_BAD
        }
    }
}
