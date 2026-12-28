package ua.wristhub.core.kolesa

import java.time.YearMonth

/** A month of fact: spending by category group and, when asked, capital (purchase and «Купівля» records). */
data class FactMonth(val month: String, val groups: Map<Group, SumUsd>, val capital: SumUsd) {
    val total: SumUsd get() = (groups.values + capital).fold(SumUsd(0, 0, 0)) { a, b -> SumUsd(a.kop + b.kop, a.usdCents + b.usdCents, a.noRate + b.noRate) }
}

/** The fact card's header: this month's spending and the monthly average of the last 12 full months (spending only). */
data class FactHeader(val thisMonth: SumUsd, val avg12: SumUsd?)

/** «Колеса» fact — what was spent, month by month, over the whole history. */
object KFact {
    private val notSpending = setOf("buy", "sell")
    private val zero = SumUsd(0, 0, 0)

    /** [vehicleId] null — every vehicle not hidden (a sold one for its months of ownership); an id — that vehicle. */
    private fun vehicles(k: Kolesa, vehicleId: String?) = k.vehicles.filter { if (vehicleId == null) !it.hidden else it.id == vehicleId }

    /** Spending; across all vehicles a sold one counts only while owned (same rule as «Кошелі»), one vehicle shows all its records. */
    private fun spending(k: Kolesa, ids: Set<String>, all: Boolean = ids.size != 1): List<Rec> {
        val sold = if (!all) emptyMap() else k.vehicles.filter { it.id in ids && it.soldOn != null }.associate { it.id to it.soldOn!! }
        return k.records.filter { it.vehicleId in ids && it.catId !in notSpending && sold[it.vehicleId]?.let { s -> it.date <= s } ?: true }
    }

    /** Every month from the first record (or the purchase, with capital) to today's month; empty when there is nothing. */
    fun months(k: Kolesa, vehicleId: String?, today: String, withCapital: Boolean): List<FactMonth> {
        val vs = vehicles(k, vehicleId); val ids = vs.map { it.id }.toSet()
        val group = k.categories.associate { it.id to it.group }
        val spend = spending(k, ids, vehicleId == null)
        // Capital of all vehicles is the base still owned: a sold one's purchase came back with its sale.
        val capIds = if (vehicleId == null) vs.filter { !it.sold }.map { it.id }.toSet() else ids
        val buys = if (withCapital) k.records.filter { it.vehicleId in capIds && it.catId == "buy" } else emptyList()
        val purchases = if (withCapital) vs.filter { it.id in capIds }.mapNotNull { v -> v.boughtOn?.takeIf { v.buyKop != null || v.buyUsdCents != null }?.let { it to Metrics.pair(k, it, v.buyKop, v.buyUsdCents) } } else emptyList()
        val first = (spend.map { it.date } + buys.map { it.date } + purchases.map { it.first }).minOrNull() ?: return emptyList()
        val end = YearMonth.parse(today.substring(0, 7))
        var m = YearMonth.parse(first.substring(0, 7))
        val bySpend = spend.groupBy { it.date.substring(0, 7) }
        val byBuy = buys.groupBy { it.date.substring(0, 7) }
        val byPurchase = purchases.groupBy { it.first.substring(0, 7) }
        val out = ArrayList<FactMonth>()
        while (m <= end) {
            val key = m.toString()
            val groups = (bySpend[key] ?: emptyList()).groupBy { group[it.catId] ?: Group.SERVICE }.mapValues { (_, rs) -> Metrics.sum(k, rs) }
            val cap = listOf(Metrics.sum(k, byBuy[key] ?: emptyList())) + (byPurchase[key] ?: emptyList()).map { it.second }
            out += FactMonth(key, groups, cap.fold(zero) { a, b -> SumUsd(a.kop + b.kop, a.usdCents + b.usdCents, a.noRate + b.noRate) })
            m = m.plusMonths(1)
        }
        return out
    }

    fun header(k: Kolesa, vehicleId: String?, today: String): FactHeader {
        val ms = months(k, vehicleId, today, false)
        val now = today.substring(0, 7)
        val thisMonth = ms.firstOrNull { it.month == now }?.total ?: zero
        // Full months only: today's is in progress, and the first one counts only when its data starts on the 1st.
        val firstDay = spending(k, vehicles(k, vehicleId).map { it.id }.toSet(), vehicleId == null).minOfOrNull { it.date }
        val full = ms.filter { it.month < now && !(firstDay != null && it.month == firstDay.take(7) && !firstDay.endsWith("-01")) }.takeLast(12)
        val avg = full.takeIf { it.isNotEmpty() }?.let { f ->
            val t = f.fold(zero) { a, b -> val x = b.total; SumUsd(a.kop + x.kop, a.usdCents + x.usdCents, a.noRate + x.noRate) }
            SumUsd(Math.round(t.kop.toDouble() / f.size), Math.round(t.usdCents.toDouble() / f.size), t.noRate)
        }
        return FactHeader(thisMonth, avg)
    }

    /** Where a bar is clipped: 3 × the median of the non-zero totals; null with fewer than 3 of them. */
    fun clipAt(totals: List<Long>): Long? {
        val nz = totals.filter { it > 0 }.sorted()
        if (nz.size < 3) return null
        val med = if (nz.size % 2 == 1) nz[nz.size / 2] else (nz[nz.size / 2 - 1] + nz[nz.size / 2]) / 2
        return med * 3
    }
}
