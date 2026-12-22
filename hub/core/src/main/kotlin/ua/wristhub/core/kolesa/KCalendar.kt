package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import ua.wristhub.core.money.MoneyInput
import ua.wristhub.core.svitlo.OutageCalendar

data class KEvent(val key: String, val title: String, val startMs: Long, val endMs: Long, val remindMin: Int)
/** An event already in the calendar; [remindMin] — its earliest reminder, when read. */
data class KExisting(val id: Long, val key: String, val startMs: Long, val title: String, val remindMin: Int? = null)
data class KCalOps(val insert: List<KEvent>, val update: List<Pair<Long, KEvent>>, val delete: List<Long>)

/**
 * What the «Колеса» calendar should hold: each switched-on operation's next due date and each open deal payment,
 * at 09:00 for 30 minutes, a year ahead; overdue ones on today. An operation's key carries its cycle (the last time it
 * was done), so a shifted forecast moves the same event, while a completed cycle stays in the past as history.
 */
object KCalendar {
    const val PREFIX = "kolesa:"
    private const val START = 9
    private const val MINUTES = 30

    private fun ms(date: String, zone: ZoneId) = LocalDate.parse(date).atTime(LocalTime.of(START, 0)).atZone(zone).toInstant().toEpochMilli()
    private fun ev(key: String, title: String, date: String, remindDays: Int, zone: ZoneId) =
        ms(date, zone).let { KEvent(key, title, it, it + MINUTES * 60_000L, remindDays * 1440) }

    fun events(k: Kolesa, today: String, zone: ZoneId = OutageCalendar.KYIV): List<KEvent> {
        if (!k.calendar) return emptyList()
        val end = LocalDate.parse(today).plusMonths(12).toString()
        val name = k.vehicles.associate { it.id to it.name }
        val ops = Dues.upcoming(k, null, today).mapNotNull { d ->
            val late = d.state == DueState.OVERDUE
            val date = (if (late) today else d.date)?.takeIf { it <= end } ?: return@mapNotNull null
            val km = if (d.by == DueBy.KM && d.km != null) " (≈ ${MoneyInput.uah(d.km * 100)} км)" else ""
            val cycle = if (d.op.repeats) d.op.lastDate ?: "" else d.op.dueDate ?: ""
            ev("${PREFIX}op:${d.op.id}:$cycle", (if (late) "прострочено · " else "") + "${d.op.title} · ${name[d.op.vehicleId]}$km",
                date, d.op.remindDays ?: k.remindDays, zone)
        }
        val seen = HashMap<String, Int>()
        val pays = KForecast.payments(k, null, today).mapNotNull { (deal, p, kop) ->
            val due = p.date ?: return@mapNotNull null
            val n = seen.merge("${deal.id}:$due", 1, Int::plus)!! // two payments on one day keep two events
            val late = due < today
            val date = (if (late) today else due).takeIf { it <= end } ?: return@mapNotNull null
            ev("${PREFIX}pay:${deal.id}:$due" + (if (n > 1) "#$n" else ""), (if (late) "прострочено · " else "") + "Платіж: ${deal.title} · ${name[deal.vehicleId]} — ${MoneyInput.uah(kop)} ₴",
                date, k.remindDays, zone)
        }
        return ops + pays
    }

    /** Same key — updated when its time or title changed (an overdue one moves to today); gone keys — deleted unless past. */
    fun diff(desired: List<KEvent>, existing: List<KExisting>, todayStartMs: Long): KCalOps {
        val byKey = existing.groupBy { it.key }
        val insert = mutableListOf<KEvent>(); val update = mutableListOf<Pair<Long, KEvent>>(); val delete = mutableListOf<Long>()
        desired.forEach { e ->
            val have = byKey[e.key]
            if (have.isNullOrEmpty()) insert += e
            else {
                val first = have.first()
                if (first.startMs != e.startMs || first.title != e.title || (first.remindMin != null && first.remindMin != e.remindMin)) update += first.id to e
                have.drop(1).forEach { delete += it.id }
            }
        }
        val wanted = desired.map { it.key }.toSet()
        existing.filter { it.key !in wanted && it.startMs >= todayStartMs }.forEach { delete += it.id }
        return KCalOps(insert, update, delete)
    }
}
