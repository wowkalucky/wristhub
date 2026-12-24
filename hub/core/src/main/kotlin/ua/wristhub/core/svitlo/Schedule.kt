package ua.wristhub.core.svitlo

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import ua.wristhub.core.HttpRelay
import java.time.LocalDate

data class Outage(val from: Int, val to: Int)
/** [maybe] = switching intervals («електроенергії може не бути»), Poltava only; never overlap [outages]. */
data class Day(val date: String, val outages: List<Outage>, val maybe: List<Outage> = emptyList()) {
    /** End of [o] including a switching interval that starts right where it ends. */
    fun tailEnd(o: Outage): Int = maybe.firstOrNull { it.from == o.to }?.to ?: o.to
}

/** Phone-side port of the watch's schedule.js / api.js (same rules, same fixtures). */
object Schedule {
    private const val DAY_MIN = 1440

    private fun digits(s: String, from: Int, to: Int): Int {
        if (to <= from) return -1
        var n = 0
        for (i in from until to) {
            val c = s[i] - '0'
            if (c !in 0..9) return -1
            n = n * 10 + c
        }
        return n
    }

    fun parseTime(s: String?): Int? {
        if (s == null) return null
        val colon = s.indexOf(':')
        if (colon !in 1..2 || s.length != colon + 3) return null
        val h = digits(s, 0, colon)
        val m = digits(s, colon + 1, s.length)
        if (h < 0 || m < 0 || m > 59) return null
        if (h == 24 && m == 0) return DAY_MIN
        if (h > 23) return null
        return h * 60 + m
    }

    private fun parseDate(s: String?): String? {
        if (s == null || s.length != 10 || s[2] != '.' || s[5] != '.') return null
        if (digits(s, 0, 2) < 0 || digits(s, 3, 5) < 0 || digits(s, 6, 10) < 0) return null
        return s.substring(6, 10) + "-" + s.substring(3, 5) + "-" + s.substring(0, 2)
    }

    private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull

    private fun normalize(list: List<Outage>): List<Outage> {
        val out = mutableListOf<Outage>()
        for (o in list.sortedBy { it.from }) {
            val last = out.lastOrNull()
            if (last != null && o.from <= last.to) {
                if (o.to > last.to) out[out.size - 1] = last.copy(to = o.to)
            } else out += o
        }
        return out
    }

    /** null = no usable data (malformed); [] = nothing published; a day without the queue is skipped, a queue with [] is an empty day. */
    fun parse(json: JsonElement, queue: String): List<Day>? {
        val list = (if (json is JsonObject) json["schedule"] else json) as? JsonArray ?: return null
        if (list.isEmpty()) return emptyList() // the operator answered and published nothing: no schedule in force
        val byDate = linkedMapOf<String, MutableList<Outage>>()
        for (entry in list) {
            val e = entry as? JsonObject ?: return null
            val date = parseDate(str(e["eventDate"])) ?: return null
            val queues = e["queues"] as? JsonObject ?: return null
            val slots = queues[queue] as? JsonArray ?: continue
            val target = byDate.getOrPut(date) { mutableListOf() }
            for (slot in slots) {
                val o = slot as? JsonObject ?: return null
                val from = parseTime(str(o["from"])) ?: return null
                val to = parseTime(str(o["to"])) ?: return null
                if (from == DAY_MIN) return null
                if (to > from) target += Outage(from, to)
                else {
                    target += Outage(from, DAY_MIN)
                    if (to > 0) byDate.getOrPut(LocalDate.parse(date).plusDays(1).toString()) { mutableListOf() } += Outage(0, to)
                }
            }
        }
        if (byDate.isEmpty()) return null
        return byDate.keys.sorted().map { Day(it, normalize(byDate.getValue(it))) }
    }

    fun resolveQueue(s: SvitloSettings, json: JsonElement): String? {
        if (s.mode != "account") return s.queue
        val cur = (json as? JsonObject)?.get("current") as? JsonObject ?: return null
        val q = str(cur["queue"]); val sub = str(cur["subQueue"])
        if (str(cur["hasQueue"]) != "yes" || q.isNullOrEmpty() || sub.isNullOrEmpty()) return null
        return "$q.$sub"
    }
}

data class FetchResult(val queue: String?, val days: List<Day>?, val error: String?, val fetchedAt: Long? = null)

/** Phone-only refresh (no watch involved): request → relay (cache fallback) → parse. */
class SvitloFetch(
    private val relay: HttpRelay,
    private val settings: SettingsStore,
    private val today: () -> java.time.LocalDate = { java.time.LocalDate.now(OutageCalendar.KYIV) },
) {
    fun fetch(): FetchResult {
        val s = settings.get() ?: return FetchResult(null, null, "no-settings")
        if (s.operator == Operators.POE) return fetchPoltava(s)
        val res = relay.execute("svitlo", setOf(SvitloModule.HOST), SvitloModule.request(s))
        if (res.error != null) return FetchResult(null, null, res.error)
        if (s.mode == "account" && (res.code == 204 || res.code == 404)) return FetchResult(null, null, "not-found")
        if (res.code !in 200..299) return FetchResult(null, null, "http")
        val json = try { kotlinx.serialization.json.Json.parseToJsonElement(res.body) } catch (e: Exception) { return FetchResult(null, null, "parse") }
        val queue = Schedule.resolveQueue(s, json) ?: return FetchResult(null, null, "not-found")
        val days = Schedule.parse(json, queue) ?: return FetchResult(queue, null, "nodata")
        return FetchResult(queue, days, null, res.fetchedAt)
    }

    /** Poltava: one request per date (today, tomorrow); an empty tomorrow just means «not published yet». */
    private fun fetchPoltava(s: SvitloSettings): FetchResult {
        val q = s.queue ?: return FetchResult(null, null, "no-settings")
        val d0 = today()
        val res = relay.execute("svitlo", setOf(PoltavaSchedule.HOST), PoltavaSchedule.request(d0))
        if (res.error != null) return FetchResult(null, null, res.error)
        if (res.code !in 200..299) return FetchResult(null, null, "http")
        val first = PoltavaSchedule.parse(res.body, q, d0.toString()) ?: return FetchResult(q, null, "nodata")
        val next = relay.execute("svitlo", setOf(PoltavaSchedule.HOST), PoltavaSchedule.request(d0.plusDays(1)))
            .takeIf { it.error == null && it.code in 200..299 }
            ?.let { PoltavaSchedule.parse(it.body, q, d0.plusDays(1).toString()) }
        return FetchResult(q, listOfNotNull(first, next), null, res.fetchedAt)
    }
}
