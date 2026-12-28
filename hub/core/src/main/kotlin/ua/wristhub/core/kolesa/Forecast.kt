package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.YearMonth
import ua.wristhub.core.money.DealBook
import ua.wristhub.core.money.Paid
import ua.wristhub.core.money.Planned
import ua.wristhub.core.money.Terms

/** A month: what was spent, and what is expected — planned operations, fuel and charging, deal payments. */
data class KMonth(val month: String, val factKop: Long, val opsKop: Long, val usageKop: Long, val dealsKop: Long, val unknownOps: Int)

/** What is coming: an operation or a deal payment, with its vehicle. */
sealed class Soon {
    abstract val date: String?
    abstract val vehicleId: String
    data class OpDue(val due: Due, override val date: String?, override val vehicleId: String, val kop: Long?) : Soon()
    data class Payment(val deal: KDeal, val planned: Planned, val kop: Long, override val date: String?, override val vehicleId: String, val overdue: Boolean) : Soon()
}

/** A day of the expected quarter: the sum due, operations with unknown sums, whether something overdue lands here. */
data class DayLoad(val kop: Long, val unknown: Int, val overdue: Boolean)
/** The next 90 days: [days] by date, [start] — Monday of today's week (the heatmap's first column). */
/** [nearest] are the next three whatever their date; [beyond] says which of them lie past [end] (the 90 days). */
data class Quarter(val sumKop: Long, val events: Int, val unknown: Int, val undated: Int, val days: Map<String, DayLoad>, val nearest: List<Soon>, val start: String,
                   val end: String = "") {
    fun beyond(s: Soon): Boolean = s.date != null && s.date!! > end && !(s is Soon.OpDue && s.due.state == DueState.OVERDUE)
}

object KForecast {
    private val usage = setOf("fuel", "charge")
    private const val PAST = 6L
    private const val AHEAD = 11L

    private fun owned(k: Kolesa, vehicleId: String?) = k.vehicles.filter { !it.sold && (vehicleId == null || it.id == vehicleId) }

    /** An operation's expected sum: its estimate, else what it cost last time; null — unknown. */
    internal fun opKop(k: Kolesa, op: Op): Long? = op.estimateKop ?: k.records.filter { it.opId == op.id }.maxByOrNull { it.date }?.kop

    private fun book(k: Kolesa, today: String) = DealBook(k.rates, k.mainRate, today)
    private fun terms(d: KDeal) = Terms(d.totalKop, d.totalUsdCents, d.planned)
    private fun paid(k: Kolesa, d: KDeal) = k.records.filter { it.dealId == d.id }.map { Paid(it.date, it.kop, it.usdCents) }

    /** Open deal payments of vehicles still owned: (deal, payment, ₴ open); an overdue one counts as today. */
    internal fun payments(k: Kolesa, vehicleId: String?, today: String): List<Triple<KDeal, Planned, Long>> {
        val ids = owned(k, vehicleId).map { it.id }.toSet()
        return k.deals.filter { it.vehicleId in ids }.flatMap { d -> book(k, today).openPlanned(terms(d), paid(k, d)).map { (p, v) -> Triple(d, p, v) } }
    }

    /** Fuel and charging a month: the average of the last 3 full months that the records cover; null with less than a month of them. */
    fun usageMonthly(k: Kolesa, vehicleId: String, today: String): Long? {
        val recs = k.records.filter { it.vehicleId == vehicleId && it.catId in usage }
        val first = recs.minOfOrNull { it.date } ?: return null
        if (first > LocalDate.parse(today).minusDays(30).toString()) return null
        val now = YearMonth.parse(today.substring(0, 7))
        val months = (1L..3L).map { now.minusMonths(it) }.filter { it.atEndOfMonth().toString() >= first }
        if (months.isEmpty()) return null
        val keys = months.map { it.toString() }.toSet()
        return recs.filter { it.date.substring(0, 7) in keys }.sumOf { it.kop } / months.size
    }

    /** 6 past months (fact), this month and 11 ahead; [vehicleId] null — every vehicle still owned. */
    fun months(k: Kolesa, vehicleId: String?, today: String): List<KMonth> {
        val now = YearMonth.parse(today.substring(0, 7))
        val keys = (-PAST..AHEAD).map { now.plusMonths(it).toString() }
        val horizon = now.plusMonths(AHEAD).atEndOfMonth().toString()
        val vs = owned(k, vehicleId)
        val ids = vs.map { it.id }.toSet()
        val fact = HashMap<String, Long>(); val ops = HashMap<String, Long>(); val unknown = HashMap<String, Int>()
        val use = HashMap<String, Long>(); val deals = HashMap<String, Long>()
        // Past months are fact: across all vehicles the same as «Колеса» fact — sold ones while owned, hidden ones never.
        val soldOn = k.vehicles.filter { it.soldOn != null }.associate { it.id to it.soldOn!! }
        val factIds = if (vehicleId == null) k.vehicles.filter { !it.hidden }.map { it.id }.toSet() else setOf(vehicleId)
        k.records.filter { it.vehicleId in factIds && it.catId !in setOf("buy", "sell") && (vehicleId != null || soldOn[it.vehicleId]?.let { s -> it.date <= s } ?: true) }.forEach { fact.merge(it.date.substring(0, 7), it.kop, Long::plus) }
        k.ops.filter { it.on && it.vehicleId in ids }.forEach { op ->
            val v = opKop(k, op)
            Dues.next(k, op, today, horizon).forEach { d -> val m = d.substring(0, 7); if (v == null) unknown.merge(m, 1, Int::plus) else ops.merge(m, v, Long::plus) }
        }
        vs.forEach { veh ->
            val avg = usageMonthly(k, veh.id, today) ?: return@forEach
            val spentNow = k.records.filter { it.vehicleId == veh.id && it.catId in usage && it.date.startsWith(now.toString()) }.sumOf { it.kop }
            use.merge(now.toString(), (avg - spentNow).coerceAtLeast(0), Long::plus)
            (1L..AHEAD).forEach { use.merge(now.plusMonths(it).toString(), avg, Long::plus) }
        }
        payments(k, vehicleId, today).forEach { (_, p, v) -> p.date?.let { deals.merge(maxOf(it, today).substring(0, 7), v, Long::plus) } }
        return keys.map { m -> KMonth(m, fact[m] ?: 0, ops[m] ?: 0, use[m] ?: 0, deals[m] ?: 0, unknown[m] ?: 0) }
    }

    /** ₴ expected within [days] from today: operations due, fuel and charging at the monthly average, deal payments (overdue ones too). */
    fun window(k: Kolesa, vehicleId: String?, today: String, days: Int): Long {
        val end = LocalDate.parse(today).plusDays(days.toLong()).toString()
        val vs = owned(k, vehicleId); val ids = vs.map { it.id }.toSet()
        val ops = k.ops.filter { it.on && it.vehicleId in ids }.sumOf { op -> (opKop(k, op) ?: 0) * Dues.next(k, op, today, end).size }
        val use = vs.sumOf { v -> usageMonthly(k, v.id, today)?.let { it * days / 30 } ?: 0 }
        val pay = payments(k, vehicleId, today).filter { (_, p, _) -> p.date != null && p.date <= end }.sumOf { it.third }
        return ops + use + pay
    }

    /** Due operations within [days] whose sum is unknown — said next to [window], never counted as 0 silently. */
    fun unknownIn(k: Kolesa, vehicleId: String?, today: String, days: Int): Int {
        val end = LocalDate.parse(today).plusDays(days.toLong()).toString()
        val ids = owned(k, vehicleId).map { it.id }.toSet()
        return k.ops.filter { it.on && it.vehicleId in ids && opKop(k, it) == null }.sumOf { Dues.next(k, it, today, end).size }
    }

    /** Operations and payments ahead: overdue first, then by date, undated last. */
    fun soon(k: Kolesa, vehicleId: String?, today: String): List<Soon> {
        val ops = Dues.upcoming(k, vehicleId, today).map { Soon.OpDue(it, it.date, it.op.vehicleId, opKop(k, it.op)) }
        val pays = payments(k, vehicleId, today).map { (d, p, v) -> Soon.Payment(d, p, v, p.date, d.vehicleId, p.date != null && p.date < today) }
        fun late(s: Soon) = when (s) { is Soon.OpDue -> s.due.state == DueState.OVERDUE; is Soon.Payment -> s.overdue }
        return (ops + pays).sortedWith(compareBy({ if (late(it)) 0 else 1 }, { it.date ?: "9999" }))
    }

    /** Operations and payments of the next 90 days placed on their days; overdue ones on today, undated ones only counted. */
    fun quarter(k: Kolesa, vehicleId: String?, today: String): Quarter {
        val end = LocalDate.parse(today).plusDays(90).toString()
        val ids = owned(k, vehicleId).map { it.id }.toSet()
        val days = HashMap<String, DayLoad>()
        fun add(d: String, kop: Long?, overdue: Boolean) = days.merge(d, DayLoad(kop ?: 0, if (kop == null) 1 else 0, overdue)) { a, b ->
            DayLoad(a.kop + b.kop, a.unknown + b.unknown, a.overdue || b.overdue) }
        var events = 0; var unknown = 0; var undated = 0
        k.ops.filter { it.on && it.vehicleId in ids }.forEach { op ->
            val due = Dues.of(k, op, today); val v = opKop(k, op)
            // Overdue (by time or by km, even with a later time target): this occurrence is due today, the series goes on after it.
            val dates = if (due.state == DueState.OVERDUE) listOf(today) + Dues.next(k, op, today, end).drop(1) else Dues.next(k, op, today, end)
            if (due.date == null && due.state != DueState.OVERDUE) { undated++; return@forEach }
            dates.forEachIndexed { i, d -> add(d, v, i == 0 && due.state == DueState.OVERDUE); events++; if (v == null) unknown++ }
        }
        payments(k, vehicleId, today).forEach { (_, p, v) ->
            val d = p.date ?: return@forEach
            if (d > end) return@forEach
            add(maxOf(d, today), v, d < today); events++
        }
        val start = LocalDate.parse(today).with(java.time.DayOfWeek.MONDAY).toString()
        return Quarter(window(k, vehicleId, today, 90), events, unknown, undated, days, soon(k, vehicleId, today).take(3), start, end)
    }

    /** The expected half of [months]: today's month and later, no fact. */
    fun ahead(k: Kolesa, vehicleId: String?, today: String): List<KMonth> =
        months(k, vehicleId, today).filter { it.month >= today.substring(0, 7) }.map { it.copy(factKop = 0) }
}
