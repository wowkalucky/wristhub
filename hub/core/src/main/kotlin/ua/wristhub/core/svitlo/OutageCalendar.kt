package ua.wristhub.core.svitlo

import java.time.LocalDate
import java.time.ZoneId

data class CalEvent(val key: String, val title: String, val startMs: Long, val endMs: Long)
data class Existing(val id: Long, val key: String, val startMs: Long)
data class CalOps(val insert: List<CalEvent>, val delete: List<Long>)

/** Pure planning for the phone calendar «Світло»; the Android side only applies CalOps. */
object OutageCalendar {
    val KYIV: ZoneId = ZoneId.of("Europe/Kiev") // legacy ID: older JDK/Android tzdata lack "Europe/Kyiv"

    fun events(queue: String, days: List<Day>, zone: ZoneId = KYIV): List<CalEvent> = days.flatMap { d ->
        // Wall-clock minutes: add on LocalDateTime, then zone it (ZonedDateTime.plusMinutes would
        // add elapsed time and shift every outage after 03:00 on DST days by an hour).
        val midnight = LocalDate.parse(d.date).atStartOfDay()
        fun at(min: Int) = midnight.plusMinutes(min.toLong()).atZone(zone).toInstant().toEpochMilli()
        d.outages.map { o ->
            val end = d.tailEnd(o) // a switching tail («може не бути») belongs to the outage
            CalEvent("svitlo:$queue:${d.date}:${o.from}-$end", "⚡ Відключення · черга $queue", at(o.from), at(end))
        }
    }

    /** Date of a key we wrote ("svitlo:<queue>:<date>:<from>-<to>"), or null for anything else. */
    fun dateOf(key: String): String? {
        val parts = key.split(':')
        return if (parts.size == 4 && parts[0] == "svitlo" && parts[2].length == 10) parts[2] else null
    }

    /**
     * Mirrors [desired] for the days the response actually [covered]. Past events (before today's
     * start), days the response did not mention and foreign events are never deleted.
     */
    fun diff(desired: List<CalEvent>, existing: List<Existing>, todayStartMs: Long, covered: Set<String>): CalOps {
        val have = existing.map { it.key }.toSet()
        val want = desired.map { it.key }.toSet()
        return CalOps(
            insert = desired.filter { it.key !in have },
            delete = existing.filter {
                it.key !in want && it.startMs >= todayStartMs && dateOf(it.key)?.let { d -> d in covered } == true
            }.map { it.id },
        )
    }

    /** Calendar switched off: drop our upcoming events, keep history. */
    fun removeFuture(existing: List<Existing>, todayStartMs: Long): List<Long> =
        existing.filter { it.startMs >= todayStartMs && dateOf(it.key) != null }.map { it.id }
}
