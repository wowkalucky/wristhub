package ua.wristhub.core.oseli

import java.time.YearMonth
import kotlin.math.roundToLong

/**
 * What keeping homes costs. A month «has data» for a type when it has a charge of it; averages count only such months,
 * so a missing bill never drags an average down. Incomes are negative in totals.
 */
object OAnalysis {
    private fun ym(m: String) = YearMonth.parse(m)
    private fun shift(m: String, n: Long) = ym(m).plusMonths(n).toString()

    private fun active(o: Oseli, homeIds: Set<String>, m: String) =
        o.homes.any { h -> h.id in homeIds && (h.since == null || m >= h.since) && (h.until == null || m <= h.until) }

    private fun typesOf(o: Oseli, homeIds: Set<String>) = o.types.filter { it.homeId in homeIds }
    private fun chargesOf(o: Oseli, homeIds: Set<String>): List<Charge> { val ids = typesOf(o, homeIds).map { it.id }.toSet(); return OFacts.counted(o).filter { it.typeId in ids } }
    private fun signed(o: Oseli, c: Charge) = if (o.types.firstOrNull { it.id == c.typeId }?.sign == Sign.INCOME) -c.kop else c.kop

    /** 12 months up to the newest month with a charge (in the homes' since…until); empty without charges. */
    fun window(o: Oseli, homeIds: Set<String>): List<String> {
        val end = chargesOf(o, homeIds).map { it.month }.filter { active(o, homeIds, it) }.maxOrNull() ?: return emptyList()
        return (11 downTo 0).map { shift(end, -it.toLong()) }.filter { active(o, homeIds, it) }
    }

    /** month → typeId → signed sum. */
    fun monthTotals(o: Oseli, homeIds: Set<String>, months: List<String>): Map<String, Map<String, Long>> {
        val cs = chargesOf(o, homeIds)
        return months.associateWith { m -> cs.filter { it.month == m }.groupBy { it.typeId }.mapValues { (_, l) -> l.sumOf { signed(o, it) } } }
    }

    /**
     * The type's average per month with data among [months] (unsigned); null without data. An irregular type (a yearly
     * fee, a repair) is spread over all [months]: a 2 400 fee once a year is 200 a month, not 2 400.
     */
    fun typeAvg(o: Oseli, typeId: String, months: List<String>): Long? {
        val per = OFacts.counted(o).filter { it.typeId == typeId && it.month in months }.groupBy { it.month }.mapValues { (_, l) -> l.sumOf { it.kop } }
        if (per.isEmpty()) return null
        val n = if (o.types.firstOrNull { it.id == typeId }?.let { it.irregular || it.yearMonth != null } == true) months.size else per.size
        return (per.values.sum().toDouble() / n).roundToLong()
    }

    data class Summary(val avgExpense: Long, val avgIncome: Long, val year: Long, val net: Long)

    fun summary(o: Oseli, homeIds: Set<String>, months: List<String>): Summary {
        val ts = typesOf(o, homeIds)
        val exp = ts.filter { it.sign == Sign.EXPENSE }.sumOf { typeAvg(o, it.id, months) ?: 0L }
        val inc = ts.filter { it.sign == Sign.INCOME }.sumOf { typeAvg(o, it.id, months) ?: 0L }
        val expIds = ts.filter { it.sign == Sign.EXPENSE }.map { it.id }.toSet()
        val year = OFacts.counted(o).filter { it.typeId in expIds && it.month in months }.sumOf { it.kop }
        return Summary(exp, inc, year, exp - inc)
    }

    /** Visible regular types with data in ≥ 2 of the 3 months before [month] and none in it. */
    fun incomplete(o: Oseli, homeId: String, month: String): List<String> =
        o.types.filter { it.homeId == homeId && !it.hidden && !it.irregular }.filter { t ->
            val has = OFacts.counted(o).filter { it.typeId == t.id }.map { it.month }.toSet()
            month !in has && (1L..3L).count { shift(month, -it) in has } >= 2
        }.map { it.id }

    data class Capital(val investedKop: Long, val upkeepPctYear: Double?, val ownershipKop: Long, val since: String?)

    /**
     * A: upkeep per year against what was put in; B: put in + every expense since the start. Put in — the home's capital
     * entries plus [buildKop], every expense of its incoming «Будова». Null when nothing was put in.
     */
    fun capital(o: Oseli, homeId: String, buildKop: Long = 0): Capital? {
        val h = o.homes.firstOrNull { it.id == homeId } ?: return null
        val invested = h.capital.sumOf { it.kop } + buildKop
        if (invested <= 0) return null
        val ids = setOf(homeId)
        val avg = summary(o, ids, window(o, ids)).avgExpense
        val pct = if (invested > 0 && avg > 0) avg * 12.0 / invested * 100 else null
        val expIds = o.types.filter { it.homeId == homeId && it.sign == Sign.EXPENSE }.map { it.id }.toSet()
        val since = h.since ?: h.capital.minOfOrNull { it.date }?.substring(0, 7)
        val upkeep = OFacts.counted(o).filter { it.typeId in expIds && (since == null || it.month >= since) }.sumOf { it.kop }
        return Capital(invested, pct, invested + upkeep, since)
    }

    data class Change(val month: String, val dKop: Long, val byQty: Long, val byPrice: Long)

    private data class QP(val q: Double, val p: Double)

    private fun qp(cs: List<Charge>, night: Boolean): QP? {
        val pairs = cs.mapNotNull { c -> if (night) c.qtyNight?.let { q -> c.priceNightKop?.let { q to it } } else c.qty?.let { q -> c.priceKop?.let { q to it } } }
        val q = pairs.sumOf { it.first }
        if (pairs.isEmpty() || q <= 0) return null
        return QP(q, pairs.sumOf { it.first * it.second } / q)
    }

    /**
     * Against the same month a year before: what changed in the cost of the quantity, split into «more was used»
     * ((Q₁ − Q₀) × P₀) and «the price changed» ((P₁ − P₀) × Q₁), per zone and summed. Null without quantities in both.
     */
    fun yoy(o: Oseli, typeId: String, month: String): Change? {
        val now = OFacts.counted(o).filter { it.typeId == typeId && it.month == month }
        val ago = OFacts.counted(o).filter { it.typeId == typeId && it.month == shift(month, -12) }
        var byQty = 0.0; var byPrice = 0.0; var any = false
        for (night in listOf(false, true)) {
            val a = qp(ago, night) ?: continue
            val b = qp(now, night) ?: continue
            byQty += (b.q - a.q) * a.p; byPrice += (b.p - a.p) * b.q; any = true
        }
        if (!any) return null
        val q = byQty.roundToLong(); val p = byPrice.roundToLong()
        return Change(month, q + p, q, p)
    }

    /** Average by calendar month (1..12) — only with ≥ 13 months of data. */
    fun seasonal(o: Oseli, typeId: String): Map<Int, Long>? {
        val per = OFacts.counted(o).filter { it.typeId == typeId }.groupBy { it.month }.mapValues { (_, l) -> l.sumOf { it.kop } }
        if (per.size < 13) return null
        return per.entries.groupBy { ym(it.key).monthValue }.mapValues { (_, l) -> (l.sumOf { it.value }.toDouble() / l.size).roundToLong() }
    }
}
