package ua.wristhub.core.remonty

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One stage in time: fact dates where known, else the plan (shifted by dependencies); [delta] — days late (+) or early (−), once finished. */
data class StageTime(val name: String, val start: String, val end: String, val days: Int, val planDays: Int?, val delta: Int?,
                     /** 2 done, 1 under way, 0 ahead */ val state: Int,
                     /** «Придбання»: shown always, in the span only when the purchase is counted. */ val capital: Boolean = false)

/** The renovation in time: its span (fact or plan), the plan's span, how far today is into it, what is on now and next. */
data class Timing(val stages: List<StageTime>, val start: String?, val end: String?, val planStart: String?, val planEnd: String?,
                  val days: Int, val elapsedDays: Int, val current: StageTime?, val next: StageTime?) {
    fun longest(n: Int) = stages.filter { !it.capital }.sortedByDescending { it.days }.take(n)
    val planDays: Int? get() = if (planStart != null && planEnd != null) span(planStart, planEnd) else null

    companion object {
        fun span(a: String, b: String) = (ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b)) + 1).toInt()

        /**
         * «Придбання» rarely has plan dates: it lasts from its first payment to its last one, paid or still planned;
         * done once marked so or nothing is owed under its deals any more. Null when it has neither dates nor money.
         */
        private fun purchase(r: Remonty, s: Stage, today: String): StageTime? {
            val deals = r.deals.filter { it.stageId == s.id }
            val dates = r.expenses.filter { it.stageId == s.id }.map { it.date } +
                deals.flatMap { d -> Money.openPlanned(d, r, today).mapNotNull { it.first.date } }
            val start = s.factStart ?: s.planStart ?: dates.minOrNull() ?: return null
            val end = maxOf(start, s.factEnd ?: s.planEnd ?: dates.maxOrNull() ?: start)
            val done = s.done || deals.isNotEmpty() && deals.all { Money.dealRemainingKop(it, r, today) == 0L } || deals.isEmpty() && end < today
            return StageTime(s.workType, start, end, span(start, end), null, null, if (done) 2 else if (start <= today) 1 else 0, capital = true)
        }

        fun of(r: Remonty, objId: String, today: String, withCapital: Boolean = false): Timing {
            val own = r.stages.filter { it.objId == objId && !it.capital }
            val spans = Schedule.dates(r.stages, today)
            val stages = own.mapNotNull { s ->
                val start = s.factStart ?: spans[s.id]?.start ?: s.planStart ?: return@mapNotNull null
                val end = s.factEnd ?: spans[s.id]?.end ?: s.planEnd ?: start
                val planDays = if (s.planStart != null && s.planEnd != null) span(s.planStart, s.planEnd) else null
                val delta = if (s.done && s.factEnd != null && s.planEnd != null) ChronoUnit.DAYS.between(LocalDate.parse(s.planEnd), LocalDate.parse(s.factEnd)).toInt() else null
                val state = when { s.done -> 2; s.factStart != null || start <= today -> 1; else -> 0 }
                StageTime(s.workType, start, maxOf(start, end), span(start, maxOf(start, end)), planDays, delta, state)
            }
            val buy = r.stages.filter { it.objId == objId && it.capital }.mapNotNull { purchase(r, it, today) }
            val all = (stages + buy).sortedWith(compareBy({ it.start }, { it.name }))
            val counted = all.filter { withCapital || !it.capital }
            val start = counted.minOfOrNull { it.start }; val end = counted.maxOfOrNull { it.end }
            val planStart = own.mapNotNull { it.planStart }.minOrNull(); val planEnd = own.mapNotNull { it.planEnd }.maxOrNull()
            val days = if (start != null && end != null) span(start, end) else 0
            val elapsed = if (start == null || today < start) 0 else span(start, minOf(today, end!!))
            return Timing(all, start, end, planStart, planEnd, days, elapsed,
                counted.firstOrNull { it.state == 1 }, counted.firstOrNull { it.state == 0 && it.start > today })
        }
    }
}
