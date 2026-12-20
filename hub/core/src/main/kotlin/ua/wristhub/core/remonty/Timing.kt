package ua.wristhub.core.remonty

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One stage in time: fact dates where known, else the plan (shifted by dependencies); [delta] — days late (+) or early (−), once finished. */
data class StageTime(val name: String, val start: String, val end: String, val days: Int, val planDays: Int?, val delta: Int?,
                     /** 2 done, 1 under way, 0 ahead */ val state: Int)

/** The renovation in time: its span (fact or plan), the plan's span, how far today is into it, what is on now and next. */
data class Timing(val stages: List<StageTime>, val start: String?, val end: String?, val planStart: String?, val planEnd: String?,
                  val days: Int, val elapsedDays: Int, val current: StageTime?, val next: StageTime?) {
    fun longest(n: Int) = stages.sortedByDescending { it.days }.take(n)
    val planDays: Int? get() = if (planStart != null && planEnd != null) span(planStart, planEnd) else null

    companion object {
        fun span(a: String, b: String) = (ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b)) + 1).toInt()

        fun of(r: Remonty, objId: String, today: String): Timing {
            val own = r.stages.filter { it.objId == objId && !it.capital }
            val spans = Schedule.dates(r.stages, today)
            val stages = own.mapNotNull { s ->
                val start = s.factStart ?: spans[s.id]?.start ?: s.planStart ?: return@mapNotNull null
                val end = s.factEnd ?: spans[s.id]?.end ?: s.planEnd ?: start
                val planDays = if (s.planStart != null && s.planEnd != null) span(s.planStart, s.planEnd) else null
                val delta = if (s.done && s.factEnd != null && s.planEnd != null) ChronoUnit.DAYS.between(LocalDate.parse(s.planEnd), LocalDate.parse(s.factEnd)).toInt() else null
                val state = when { s.done -> 2; s.factStart != null || start <= today -> 1; else -> 0 }
                StageTime(s.workType, start, maxOf(start, end), span(start, maxOf(start, end)), planDays, delta, state)
            }.sortedWith(compareBy({ it.start }, { it.name }))
            val start = stages.minOfOrNull { it.start }; val end = stages.maxOfOrNull { it.end }
            val planStart = own.mapNotNull { it.planStart }.minOrNull(); val planEnd = own.mapNotNull { it.planEnd }.maxOrNull()
            val days = if (start != null && end != null) span(start, end) else 0
            val elapsed = if (start == null || today < start) 0 else span(start, minOf(today, end!!))
            return Timing(stages, start, end, planStart, planEnd, days, elapsed,
                stages.firstOrNull { it.state == 1 }, stages.firstOrNull { it.state == 0 && it.start > today })
        }
    }
}
