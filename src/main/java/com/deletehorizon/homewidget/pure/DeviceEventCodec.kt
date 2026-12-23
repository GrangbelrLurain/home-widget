package com.deletehorizon.homewidget.pure

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** JSON codec for cached device events (pure, JVM-testable). */
object DeviceEventCodec {

    private fun parseInstant(s: String?): Instant? =
        try {
            s?.let { Instant.parse(it) }
        } catch (_: Exception) {
            null
        }

    fun encode(events: List<DeviceEventRaw>): String {
        val arr = JSONArray()
        for (e in events) {
            val o = JSONObject()
            o.put("eventId", e.eventId)
            o.put("title", e.title)
            o.put("start", e.start.toString())
            o.put("end", e.end.toString())
            o.put("allDay", e.allDay)
            o.put("calendarId", e.calendarId)
            e.syncId?.let { o.put("syncId", it) }
            e.status?.let { o.put("status", it) }
            e.selfAttendeeStatus?.let { o.put("selfAttendeeStatus", it) }
            e.location?.let { o.put("location", it) }
            e.uid2445?.let { o.put("uid2445", it) }
            arr.put(o)
        }
        return arr.toString()
    }

    fun decode(json: String?): List<DeviceEventRaw> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = try {
            JSONArray(json)
        } catch (_: Exception) {
            return emptyList()
        }
        val out = mutableListOf<DeviceEventRaw>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val start = parseInstant(o.optString("start")) ?: continue
            val end = parseInstant(o.optString("end")) ?: start
            out += DeviceEventRaw(
                eventId = o.optLong("eventId"),
                title = o.optString("title"),
                start = start,
                end = end,
                allDay = o.optBoolean("allDay", false),
                calendarId = o.optLong("calendarId"),
                syncId = if (o.has("syncId") && !o.isNull("syncId")) o.optString("syncId") else null,
                status = if (o.has("status") && !o.isNull("status")) o.optInt("status") else null,
                selfAttendeeStatus = if (o.has("selfAttendeeStatus")) o.optInt("selfAttendeeStatus") else null,
                location = if (o.has("location") && !o.isNull("location")) o.optString("location") else null,
                uid2445 = if (o.has("uid2445") && !o.isNull("uid2445")) o.optString("uid2445") else null,
            )
        }
        return out
    }
}
