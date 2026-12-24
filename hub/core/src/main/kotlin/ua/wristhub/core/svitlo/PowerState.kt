package ua.wristhub.core.svitlo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

data class Next(val atMin: Int, val dayOffset: Int, val toOn: Boolean)
data class State(val kind: String, val reason: String?, val next: Next?, val today: Day?)

/** Phone port of the watch's state.js + ring.js text helpers (same rules, same strings). */
object PowerState {
    const val STALE_MS = 2 * 60 * 60 * 1000L
    private const val DAY_MIN = 1440

    private fun find(days: List<Day>, date: LocalDate) = days.firstOrNull { it.date == date.toString() }

    fun compute(days: List<Day>?, nowDate: LocalDate, nowMin: Int, nowMs: Long, fetchedAt: Long?): State {
        if (days == null) return State("unknown", "nodata", null, null)
        if (days.isEmpty()) return if (fetchedAt == null || nowMs - fetchedAt > STALE_MS) State("unknown", "stale", null, null) else State("none", "unpublished", null, null)
        val today = find(days, nowDate)
        if (fetchedAt == null || nowMs - fetchedAt > STALE_MS) return State("unknown", "stale", null, today)
        if (today == null) return State("unknown", "no-today", null, null)
        val tomorrow = find(days, nowDate.plusDays(1))
        today.outages.firstOrNull { nowMin >= it.from && nowMin < it.to }?.let { o ->
            val first = tomorrow?.outages?.firstOrNull()
            val next = if (o.to == DAY_MIN && first != null && first.from == 0) Next(first.to, 1, true) else Next(o.to, 0, true)
            return State("off", null, next, today)
        }
        today.maybe.firstOrNull { nowMin >= it.from && nowMin < it.to }?.let { return State("maybe", null, Next(it.to, 0, true), today) }
        today.outages.firstOrNull { it.from > nowMin }?.let { return State("on", null, Next(it.from, 0, false), today) }
        val next = tomorrow?.outages?.firstOrNull()?.let { Next(it.from, 1, false) }
        return State("on", if (today.outages.isEmpty()) "empty" else null, next, today)
    }

    fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

    fun statusLine(queue: String, s: State): String {
        if (s.reason == "nodata" || s.reason == "no-today") return "немає даних"
        if (s.reason == "unpublished") return "Графіків відключень не публікують"
        if (s.reason == "empty") return "відключень не заплановано"
        val n = s.next ?: return "Черга $queue"
        if (s.kind == "maybe") return "Черга $queue · світло з'явиться до " + hhmm(n.atMin % DAY_MIN)
        return "Черга $queue" + (if (n.toOn) " · увімкнуть: " else " · наступне: ") + (if (n.dayOffset == 1) "завтра " else "") + hhmm(n.atMin % DAY_MIN) // 24:00 reads as 00:00
    }

    fun updatedLine(fetchedAt: Long?, now: ZonedDateTime): String {
        if (fetchedAt == null) return "немає даних"
        val t = Instant.ofEpochMilli(fetchedAt).atZone(now.zone)
        val time = hhmm(t.hour * 60 + t.minute)
        return "оновлено " + (if (t.toLocalDate() == now.toLocalDate()) "" else "%02d.%02d ".format(t.dayOfMonth, t.monthValue)) + time
    }
}

/** Stored form of the last good schedule: {"queue":..,"days":[{"date":..,"outages":[[from,to],..]}]}. */
object DaysCodec {
    fun encode(queue: String, days: List<Day>): String = buildJsonObject {
        put("queue", queue)
        put("days", buildJsonArray {
            days.forEach { d ->
                add(buildJsonObject {
                    put("date", d.date)
                    put("outages", pairs(d.outages))
                    if (d.maybe.isNotEmpty()) put("maybe", pairs(d.maybe))
                })
            }
        })
    }.toString()

    private fun pairs(list: List<Outage>) = buildJsonArray { list.forEach { o -> add(buildJsonArray { add(JsonPrimitive(o.from)); add(JsonPrimitive(o.to)) }) } }
    private fun outages(e: kotlinx.serialization.json.JsonElement?) = (e as? JsonArray)?.map { p ->
        val a = p as JsonArray; Outage((a[0] as JsonPrimitive).int, (a[1] as JsonPrimitive).int)
    } ?: emptyList()

    fun decode(s: String?): Pair<String, List<Day>>? = try {
        val o = Json.parseToJsonElement(s ?: return null) as JsonObject
        val queue = (o["queue"] as JsonPrimitive).content
        val days = (o["days"] as JsonArray).map { e ->
            val d = e as JsonObject
            Day((d["date"] as JsonPrimitive).content, outages(d["outages"] as JsonArray), outages(d["maybe"]))
        }
        queue to days
    } catch (e: Exception) { null }
}
