package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.temporal.ChronoUnit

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
}
