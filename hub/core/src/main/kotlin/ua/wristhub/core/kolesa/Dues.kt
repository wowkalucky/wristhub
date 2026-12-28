package ua.wristhub.core.kolesa

import java.time.LocalDate
import kotlin.math.ceil

enum class DueState { OVERDUE, SOON, LATER }
enum class DueBy { KM, TIME }

/** When an operation is due: [date] (null — by km only and the speed is unknown), what triggers it, km left. */
data class Due(val op: Op, val date: String?, val km: Long?, val by: DueBy?, val state: DueState, val kmLeft: Long?)

object Dues {
    const val SOON_DAYS = 30L
    const val SOON_KM = 1_000L

    private fun target(op: Op): Pair<String?, Long?> =
        if (op.repeats) op.lastDate?.takeIf { op.everyMonths != null }?.let { LocalDate.parse(it).plusMonths(op.everyMonths!!.toLong()).toString() } to
            op.lastKm?.let { b -> op.everyKm?.let { b + it } }
        else op.dueDate to op.dueKm

    /** The date the odometer reaches [km], from the last point at today's speed; null without a speed. */
    private fun kmDate(k: Kolesa, vehicleId: String, km: Long, today: String): String? {
        val last = Mileage.points(k, vehicleId).lastOrNull() ?: return null
        val s = Mileage.speed(k, vehicleId, today)?.takeIf { it > 0 } ?: return null
        return LocalDate.parse(last.first).plusDays(ceil((km - last.second) / s).toLong()).toString()
    }

    fun of(k: Kolesa, op: Op, today: String): Due {
        val (time, km) = target(op)
        val byKm = km?.let { kmDate(k, op.vehicleId, it, today) }
        val (date, by) = when {
            time != null && (byKm == null || time <= byKm) -> time to DueBy.TIME
            byKm != null -> byKm to DueBy.KM
            else -> null to null
        }
        val kmLeft = km?.let { t -> Mileage.at(k, op.vehicleId, today, today)?.let { t - it } }
        val soon = LocalDate.parse(today).plusDays(SOON_DAYS).toString()
        val state = when {
            (date != null && date < today) || (kmLeft != null && kmLeft <= 0) -> DueState.OVERDUE
            (date != null && date <= soon) || (kmLeft != null && kmLeft <= SOON_KM) -> DueState.SOON
            else -> DueState.LATER
        }
        return Due(op, date, km, by, state, kmLeft)
    }

    /** Every due date up to [horizon] (an overdue one counts as today); a one-off has at most one. */
    fun next(k: Kolesa, op: Op, today: String, horizon: String): List<String> {
        val due = of(k, op, today)
        // Overdue by km with no speed to date it: still due — today, as everywhere else.
        val first = if (due.state == DueState.OVERDUE) today else due.date ?: return emptyList()
        val out = mutableListOf(maxOf(first, today))
        if (!op.repeats) return out.filter { it <= horizon }
        val s = Mileage.speed(k, op.vehicleId, today)?.takeIf { it > 0 }
        // Months count from the first date, not from the last one: a 31st stays the month's end, never drifts to the 28th.
        val anchor = LocalDate.parse(first)
        fun monthStep(prev: LocalDate, every: Long): LocalDate {
            var j = 1L
            while (!anchor.plusMonths(every * j).isAfter(prev)) j++
            return anchor.plusMonths(every * j)
        }
        while (true) {
            val prev = LocalDate.parse(out.last())
            val steps = listOfNotNull(op.everyMonths?.takeIf { it > 0 }?.let { monthStep(prev, it.toLong()) },
                op.everyKm?.let { km -> s?.let { prev.plusDays(ceil(km / it).toLong()) } })
            val n = steps.minOrNull()?.toString() ?: break
            if (n > horizon) break
            out += n
        }
        return out.filter { it <= horizon }
    }

    /** Switched-on operations of vehicles still owned ([vehicleId] null — all): overdue first, then by date, undated last. */
    fun upcoming(k: Kolesa, vehicleId: String?, today: String): List<Due> {
        val owned = k.vehicles.filter { !it.sold && (vehicleId == null || it.id == vehicleId) }.map { it.id }.toSet()
        return k.ops.filter { it.on && it.vehicleId in owned }.map { of(k, it, today) }
            .sortedWith(compareBy({ if (it.state == DueState.OVERDUE) 0 else 1 }, { it.date ?: "9999" }))
    }
}
