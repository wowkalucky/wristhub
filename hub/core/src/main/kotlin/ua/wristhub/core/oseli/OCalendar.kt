package ua.wristhub.core.oseli

import ua.wristhub.core.kolesa.KEvent
import ua.wristhub.core.svitlo.OutageCalendar
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * The «Оселі» calendar: «Сплатити» on a type's pay day, for the
 * next 3 months; a home's own events on their next date (within a year). 09:00, reminders [Oseli.remindDays] ahead.
 * Diffed against the calendar by [ua.wristhub.core.kolesa.KCalendar.diff].
 */
object OCalendar {
    const val PREFIX = "oseli:"
    private const val START = 9
    private const val MINUTES = 30

    private fun day(month: YearMonth, d: Int): LocalDate = month.atDay(d.coerceIn(1, month.lengthOfMonth()))

    fun events(o: Oseli, today: String, zone: ZoneId = OutageCalendar.KYIV): List<KEvent> {
        if (!o.calendar) return emptyList()
        val from = LocalDate.parse(today)
        val horizon = from.plusMonths(3)
        val homes = o.homes.filter { !it.hidden }.associateBy { it.id }
        fun ev(key: String, title: String, d: LocalDate): KEvent {
            val ms = d.atTime(LocalTime.of(START, 0)).atZone(zone).toInstant().toEpochMilli()
            return KEvent(key, title, ms, ms + MINUTES * 60_000L, o.remindDays * 1440)
        }
        val out = mutableListOf<KEvent>()
        val months = (0L..3L).map { YearMonth.from(from).plusMonths(it) }
        for (t in o.types.filter { !it.hidden && it.homeId in homes }) {
            val home = homes.getValue(t.homeId).name
            if (t.sign == Sign.EXPENSE && t.payDay != null) for (m in months) {
                if (t.yearMonth != null && m.monthValue != t.yearMonth) continue  // once a year: its month only
                val d = day(m, t.payDay)
                if (d.isBefore(from) || !d.isBefore(horizon)) continue
                out += ev("${PREFIX}pay:${t.id}:$m", "Сплатити: $home · ${t.name}", d)
            }
        }
        for (e in o.events) {
            val home = homes[e.homeId]?.name ?: continue
            val anchor = LocalDate.parse(e.date)
            var d = anchor
            // From the first date each time: a 31st stays the month's end.
            if (e.everyMonths != null && e.everyMonths > 0) { var j = 0L; while (d.isBefore(from)) { j++; d = anchor.plusMonths(e.everyMonths * j) } }
            if (d.isBefore(from) || d.isAfter(from.plusYears(1))) continue
            out += ev("${PREFIX}ev:${e.id}:$d", "${e.name} · $home", d)
        }
        return out.sortedBy { it.startMs }
    }
}
