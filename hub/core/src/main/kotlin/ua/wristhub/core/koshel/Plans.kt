package ua.wristhub.core.koshel

import ua.wristhub.core.kolesa.KEvent
import ua.wristhub.core.money.MoneyInput
import ua.wristhub.core.svitlo.OutageCalendar
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Regular and planned payments: when each falls due, which bank operation paid it (its words in the description within
 * ± 10 days, or the sum ± 5 % within ± 5 days), what is still expected, which repeating payments look like a plan.
 */
object KPlans {
    data class Due(val plan: Plan, val date: String, val kop: Long, val paidBy: String?, val manual: Boolean = false)

    private fun dates(p: Plan, from: LocalDate, to: LocalDate): List<LocalDate> {
        val until = p.until?.let { LocalDate.parse(it) }
        val out = when (p.kind) {
            PlanKind.ONCE -> listOfNotNull(p.date?.let { LocalDate.parse(it) })
            PlanKind.MONTHLY -> {
                val day = p.day ?: 1
                var m = YearMonth.from(from); val end = YearMonth.from(to); val l = mutableListOf<LocalDate>()
                while (m <= end) { l += m.atDay(day.coerceIn(1, m.lengthOfMonth())); m = m.plusMonths(1) }
                l
            }
            PlanKind.EVERY_N -> {
                val start = p.date?.let { LocalDate.parse(it) } ?: return emptyList()
                val n = (p.everyMonths ?: 1).coerceAtLeast(1).toLong()
                generateSequence(0L) { it + 1 }.map { start.plusMonths(it * n) }.takeWhile { !it.isAfter(to) }.toList()
            }
        }
        return out.filter { !it.isBefore(from) && !it.isAfter(to) && (until == null || !it.isAfter(until)) }
    }

    fun dues(k: Koshel, from: String, to: String): List<Due> {
        val f = LocalDate.parse(from); val t = LocalDate.parse(to)
        val spends = k.ops.filter { it.kop < 0 }
        // Each operation's day parsed once (it was parsed for every operation of every due).
        val day = spends.map { LocalDate.parse(it.date).toEpochDay() }
        val manual = k.planLinks.associateBy { it.planId to it.date }
        val used = k.planLinks.mapNotNull { it.opId }.toMutableSet()
        return k.plans.flatMap { p -> dates(p, f, t).map { p to it } }.sortedBy { it.second }.map { (p, d) ->
            manual[p.id to d.toString()]?.let { return@map Due(p, d.toString(), p.kop, it.opId, manual = true) }
            val words = p.match?.lowercase()?.takeIf { it.isNotBlank() }
            val de = d.toEpochDay()
            val paid = spends.indices.firstOrNull { i ->
                val op = spends[i]
                if (op.id in used) return@firstOrNull false
                val days = Math.abs(day[i] - de)
                if (words != null) days <= 10 && (op.description.lowercase().contains(words) || op.counter?.lowercase()?.contains(words) == true)
                else days <= 5 && Math.abs(-op.kop - Math.abs(p.kop)) <= Math.abs(p.kop) * 0.05
            }?.let { spends[it].id }
            paid?.let { used += it }
            Due(p, d.toString(), p.kop, paid)
        }
    }

    /** [planId]'s due on [date] paid by [opId] (null — by none), replacing what was said before. */
    fun link(k: Koshel, planId: String, date: String, opId: String?): Koshel =
        k.copy(planLinks = k.planLinks.filter { !(it.planId == planId && it.date == date) } + PlanLink(planId, date, opId))

    /** Forget the owner's word: the due goes back to the automatic match. */
    fun unlinkAuto(k: Koshel, planId: String, date: String): Koshel =
        k.copy(planLinks = k.planLinks.filter { !(it.planId == planId && it.date == date) })

    /** Spendings that could have paid [due]: within 10 days and 20 % of its sum, the closest sum first. */
    fun candidates(k: Koshel, due: Due): List<BankOp> {
        val d = LocalDate.parse(due.date).toEpochDay(); val want = Math.abs(due.kop)
        val taken = k.planLinks.filter { !(it.planId == due.plan.id && it.date == due.date) }.mapNotNull { it.opId }.toSet()
        return k.ops.filter { it.kop < 0 && it.id !in taken && Math.abs(LocalDate.parse(it.date).toEpochDay() - d) <= 10 && Math.abs(-it.kop - want) <= want * 0.2 }
            .sortedWith(compareBy({ Math.abs(-it.kop - want) }, { Math.abs(LocalDate.parse(it.date).toEpochDay() - d) }))
    }

    /** Still expected in [month] (unpaid dues), as a positive sum. */
    fun expected(k: Koshel, month: String): Long {
        val m = YearMonth.parse(month)
        return dues(k, m.atDay(1).toString(), m.atEndOfMonth().toString()).filter { it.paidBy == null }.sumOf { Math.abs(it.kop) }
    }

    /** Counterparties paid about the same sum (± 10 %) in ≥ 3 of the last 4 full months and not covered by a plan. */
    fun suggestions(k: Koshel, today: String): List<Pair<String, Long>> {
        val cur = YearMonth.from(LocalDate.parse(today))
        val months = (1L..4L).map { cur.minusMonths(it).toString() }.toSet()
        val covered = k.plans.flatMap { listOfNotNull(it.match?.let(KClassify::norm), KClassify.norm(it.title)) }.filter { it.isNotEmpty() } + k.moved
        return k.ops.filter { it.kop < 0 && it.date.take(7) in months }
            .groupBy { KClassify.norm(it.counter?.takeIf { c -> c.isNotBlank() } ?: it.description) }
            .mapNotNull { (key, ops) ->
                if (key.isEmpty() || covered.any { key.contains(it) || it.contains(key) }) return@mapNotNull null
                val median = ops.map { -it.kop }.sorted()[ops.size / 2]
                val hit = ops.filter { Math.abs(-it.kop - median) <= median * 0.10 }.map { it.date.take(7) }.distinct()
                if (hit.size >= 3) (ops.first().counter?.takeIf { it.isNotBlank() } ?: ops.first().description) to median else null
            }
    }

    /** Unpaid dues of the next 3 months at 09:00, reminders [KSettings.remindDays] ahead. */
    fun events(k: Koshel, today: String, zone: ZoneId = OutageCalendar.KYIV): List<KEvent> {
        if (!k.settings.calendar) return emptyList()
        val from = LocalDate.parse(today)
        return dues(k, today, from.plusMonths(3).toString()).filter { it.paidBy == null }.map { d ->
            val ms = LocalDate.parse(d.date).atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
            KEvent("koshel:plan:${d.plan.id}:${d.date}", "Платіж: ${d.plan.title} ≈ ${MoneyInput.uah(Math.abs(d.kop))} ₴", ms, ms + 30 * 60_000L, k.settings.remindDays * 1440)
        }
    }
}
