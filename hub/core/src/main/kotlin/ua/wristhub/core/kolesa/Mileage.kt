package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A month's km (null — unknown), whether points back it, and the [days] it spans (the current month — days gone). */
data class MonthKm(val month: String, val km: Long?, val exact: Boolean, val days: Int) {
    val perDay: Double? get() = km?.let { it.toDouble() / days.coerceAtLeast(1) }
}

/** The odometer as the records tell it. */
object Mileage {
    private fun days(a: String, b: String) = ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b))

    /** (date, km) from readings, records and the purchase, by date; a reading below an earlier one (a typo) is left out. */
    fun points(k: Kolesa, vehicleId: String): List<Pair<String, Long>> {
        val v = k.vehicles.firstOrNull { it.id == vehicleId }
        val all = k.readings.filter { it.vehicleId == vehicleId }.map { it.date to it.km } +
            k.records.filter { it.vehicleId == vehicleId && it.km != null }.map { it.date to it.km!! } +
            listOfNotNull(v?.boughtOn?.let { d -> v.buyKm?.let { d to it } })
        var top = Long.MIN_VALUE
        return all.sortedWith(compareBy({ it.first }, { it.second })).filter { (_, km) -> (km >= top).also { if (it) top = km } }
    }

    /** km a day: over the last 90 days when they span 14 days or more, else since the purchase (when its km is known), else unknown. */
    fun speed(k: Kolesa, vehicleId: String, today: String): Double? {
        val pts = points(k, vehicleId)
        val from = LocalDate.parse(today).minusDays(90).toString()
        val recent = pts.filter { it.first in from..today }
        if (recent.size >= 2 && days(recent.first().first, recent.last().first) >= 14)
            return (recent.last().second - recent.first().second).toDouble() / days(recent.first().first, recent.last().first)
        val v = k.vehicles.firstOrNull { it.id == vehicleId } ?: return null
        val bought = v.boughtOn ?: return null; val buyKm = v.buyKm ?: return null
        val last = pts.lastOrNull { it.first <= today } ?: return null
        val d = days(bought, last.first)
        return if (d >= 14) (last.second - buyKm).toDouble() / d else null
    }

    /** km on [date]: the nearest earlier point for the past; after the last point — extrapolated at today's speed. */
    fun at(k: Kolesa, vehicleId: String, date: String, today: String): Long? {
        val pts = points(k, vehicleId)
        val last = pts.lastOrNull() ?: return null
        if (date <= last.first) return pts.lastOrNull { it.first <= date }?.second
        val s = speed(k, vehicleId, today) ?: return last.second
        return last.second + Math.round(s * days(last.first, date))
    }

    /**
     * km per month from the first point's month to today's: the odometer at each month's edges linearly interpolated
     * between points; after the last point only the current month, extrapolated at [speed] (not exact); else null.
     */
    fun monthly(k: Kolesa, vehicleId: String, today: String): List<MonthKm> {
        val pts = points(k, vehicleId).map { LocalDate.parse(it.first) to it.second }
        if (pts.isEmpty()) return emptyList()
        val first = pts.first(); val last = pts.last()
        val now = LocalDate.parse(today)
        val sp = speed(k, vehicleId, today)
        fun inside(d: LocalDate): Double {
            if (d <= first.first) return first.second.toDouble()
            val j = pts.indexOfFirst { it.first >= d }
            val (d1, k1) = pts[j]; val (d0, k0) = pts[j - 1]
            val span = ChronoUnit.DAYS.between(d0, d1).toDouble()
            return if (span <= 0) k1.toDouble() else k0 + (k1 - k0) * ChronoUnit.DAYS.between(d0, d).toDouble() / span
        }
        val out = ArrayList<MonthKm>()
        var m = java.time.YearMonth.from(first.first)
        val end = java.time.YearMonth.from(now)
        while (m <= end) {
            val s = m.atDay(1); val e = m.plusMonths(1).atDay(1)
            val current = m == end
            val days = if (current) (now.dayOfMonth - 1).coerceAtLeast(1) else m.lengthOfMonth()
            val any = pts.any { java.time.YearMonth.from(it.first) == m }
            val prev = pts.lastOrNull { it.first < s }; val next = pts.firstOrNull { it.first >= e }
            val exact = any || (prev != null && next != null && java.time.YearMonth.from(prev.first) == m.minusMonths(1) && java.time.YearMonth.from(next.first) == m.plusMonths(1))
            val km: Long?; var ex = exact
            when {
                e <= last.first || (any && !current) -> km = Math.round(inside(minOf(e, last.first)) - inside(maxOf(s, first.first)))
                current && sp != null -> {
                    fun at(d: LocalDate) = if (d <= last.first) inside(d) else last.second + sp * ChronoUnit.DAYS.between(last.first, d)
                    km = Math.round(at(now) - at(maxOf(s, first.first))); ex = false
                }
                any -> km = Math.round(inside(last.first) - inside(maxOf(s, first.first)))
                else -> km = null
            }
            out += MonthKm(m.toString(), km, ex, days)
            m = m.plusMonths(1)
        }
        return out
    }
}
