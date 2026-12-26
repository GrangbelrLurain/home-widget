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
            // A server "agents" field is ignored on purpose (no longer shown).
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
            // Newer servers send address/lat/lng/mapUrl; older servers omit
            // them. Coordinates are kept only when BOTH are present and in
            // range; a lone or invalid coordinate discards the pair.
            val rawLat = o.optDoubleOrNull("lat")
            val rawLng = o.optDoubleOrNull("lng")
            val hasValidPair = rawLat != null && rawLng != null &&
                rawLat in -90.0..90.0 && rawLng in -180.0..180.0
            val lat = if (hasValidPair) rawLat else null
            val lng = if (hasValidPair) rawLng else null
            out += ItineraryItem(
                id = o.optStringOrNull("id") ?: "",
                tripId = o.optStringOrNull("tripId") ?: "",
                tripTitle = o.optStringOrNull("tripTitle") ?: "",
                title = title,
                date = date,
                startTime = o.optStringOrNull("startTime")?.let { parseTime(it) },
                placeName = o.optStringOrNull("placeName"),
                url = o.optStringOrNull("url") ?: "",
                address = o.optStringOrNull("address"),
                lat = lat,
                lng = lng,
                mapUrl = o.optStringOrNull("mapUrl"),
                mapSearches = parseMapSearches(o),
            )
        }
        return out
    }

    /**
     * Server map searches for one item. Absent, null, or non-array values
     * stay null (old server/cache); an array — even `[]`, or one whose
     * entries all fail validation — stays a list so "searches off" is
     * distinct from "field absent". Only invalid entries are dropped:
     * blank or over-60-char keyword, blank label, or non-https href.
     * An appHref that is not https/nmap becomes null; unknown types are
     * kept. At most 10 entries survive.
     */
    private fun parseMapSearches(o: JSONObject): List<MapSearchEntry>? {
        if (!o.has("mapSearches") || o.isNull("mapSearches")) return null
        val arr = o.optJSONArray("mapSearches") ?: return null
        val out = mutableListOf<MapSearchEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            // Only real strings are accepted here (unlike the older
            // fields above, numbers/booleans must not be coerced).
            val keyword = e.optStrictString("keyword")?.trim() ?: continue
            if (keyword.isEmpty() || keyword.length > 60) continue
            val label = e.optStrictString("label")?.trim() ?: continue
            if (label.isEmpty()) continue
            val href = e.optStrictString("href")?.trim() ?: continue
            if (!MapLinks.isHttpsMapSearchHref(href)) continue
            val appHref = e.optStrictString("appHref")?.trim()
                ?.takeIf { MapLinks.isAllowedMapSearchOpenUrl(it) }
            out += MapSearchEntry(
                type = e.optStrictString("type")?.trim().orEmpty(),
                label = label,
                keyword = keyword,
                href = href,
                appHref = appHref,
            )
            if (out.size >= 10) break
        }
        return out
    }

    private fun parseTime(s: String): LocalTime? {
        val t = s.trim()
        return try {
            if (t.length == 5) LocalTime.parse("$t:00") else LocalTime.parse(t)
        } catch (_: Exception) {
            null
        }
    }

    /** The value only when it is an actual JSON string (no coercion). */
    private fun JSONObject.optStrictString(key: String): String? = opt(key) as? String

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
