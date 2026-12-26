package ua.wristhub.core.kolesa

import java.time.YearMonth

/** The kilometre over a window of up to 12 months with known km ending at [month]; null under [Metrics.MIN_KM]. */
data class RollKm(val month: String, val cleanKop: Long?, val fullKop: Long?, val months: Int,
    /** The same in $ per km, each record at its own day's rate. */ val cleanUsd: Double? = null, val fullUsd: Double? = null)
/** A month's consumption per 100 km (litres, kWh); null when no pair of fills with km reaches into it. */
data class P100Month(val month: String, val liters: Double?, val kwh: Double?)

/** «Колеса» efficiency over time. */
object KEfficiency {
    fun rolling(k: Kolesa, vehicleId: String, today: String): List<RollKm> {
        val miles = Mileage.monthly(k, vehicleId, today)
        val fact = KFact.months(k, vehicleId, today, false).associateBy { it.month }
        fun clean(m: String) = fact[m]?.groups?.filterKeys { it != Group.OWNERSHIP }?.values?.sumOf { it.kop } ?: 0L
        fun full(m: String) = fact[m]?.total?.kop ?: 0L
        fun cleanC(m: String) = fact[m]?.groups?.filterKeys { it != Group.OWNERSHIP }?.values?.sumOf { it.usdCents } ?: 0L
        fun fullC(m: String) = fact[m]?.total?.usdCents ?: 0L
        return miles.indices.map { i ->
            val window = miles.subList(0, i + 1).filter { it.km != null }.takeLast(12)
            val km = window.sumOf { it.km!! }
            val ok = km >= Metrics.MIN_KM
            RollKm(miles[i].month, if (ok) window.sumOf { clean(it.month) } / km else null, if (ok) window.sumOf { full(it.month) } / km else null, window.size,
                if (ok) window.sumOf { cleanC(it.month) } / 100.0 / km else null, if (ok) window.sumOf { fullC(it.month) } / 100.0 / km else null)
        }
    }

    fun per100Monthly(k: Kolesa, vehicleId: String, today: String): List<P100Month> {
        val recs = k.records.filter { it.vehicleId == vehicleId && it.catId in setOf("fuel", "charge") && it.km != null && it.qty != null }
        // Per month and kind: quantity and km of each fill that follows an earlier one of the same kind.
        val acc = HashMap<Pair<String, String>, Pair<Double, Long>>()
        recs.groupBy { it.catId }.forEach { (cat, rs) ->
            rs.sortedWith(compareBy({ it.date }, { it.km })).zipWithNext().forEach { (a, b) ->
                val km = b.km!! - a.km!!
                if (km > 0) acc.merge(b.date.substring(0, 7) to cat, b.qty!! to km) { x, y -> (x.first + y.first) to (x.second + y.second) }
            }
        }
        val first = acc.keys.minOfOrNull { it.first } ?: return emptyList()
        fun rate(m: String, cat: String) = acc[m to cat]?.let { (q, km) -> Math.round(q / km * 1000) / 10.0 }
        val out = ArrayList<P100Month>()
        var m = YearMonth.parse(first); val end = YearMonth.parse(today.substring(0, 7))
        while (m <= end) { val key = m.toString(); out += P100Month(key, rate(key, "fuel"), rate(key, "charge")); m = m.plusMonths(1) }
        return out
    }
}
