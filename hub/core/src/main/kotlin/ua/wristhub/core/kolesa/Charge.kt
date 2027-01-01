package ua.wristhub.core.kolesa

import java.time.LocalDateTime
import kotlin.math.roundToLong

/**
 * Home charging from battery % and time: kWh from the wall = capacity × Δ% ÷ efficiency; the power is taken as even,
 * so the price is the day price less half of it for the share of minutes in the night zone (23:00–07:00).
 */
object KCharge {
    const val DEFAULT_EFF = 0.9
    const val NIGHT_FROM = 23
    const val NIGHT_TO = 7

    fun eff(v: Vehicle): Double = v.chargeEffPct?.takeIf { it in 1..100 }?.let { it / 100.0 } ?: DEFAULT_EFF

    /** kWh from the wall, to 0.01; null — no capacity or the battery did not go up. */
    fun kwh(s: ChargeSession, capacityKwh: Double?, eff: Double): Double? {
        if (capacityKwh == null || capacityKwh <= 0 || s.toPct <= s.fromPct || eff <= 0) return null
        return Math.round(capacityKwh * (s.toPct - s.fromPct) / 100.0 / eff * 100) / 100.0
    }

    /** Share of the session's minutes in the night zone; null — the end is not after the start. */
    fun nightShare(s: ChargeSession): Double? {
        val a = parse(s.start) ?: return null; val b = parse(s.end) ?: return null
        if (!b.isAfter(a)) return null
        var t = a; var total = 0L; var night = 0L
        while (t.isBefore(b)) {
            // Step to the next zone edge or the end, whichever is first.
            val h = t.hour
            val edge = if (h >= NIGHT_FROM) t.toLocalDate().plusDays(1).atTime(NIGHT_TO, 0)
                else if (h < NIGHT_TO) t.toLocalDate().atTime(NIGHT_TO, 0) else t.toLocalDate().atTime(NIGHT_FROM, 0)
            val next = if (edge.isBefore(b)) edge else b
            val m = java.time.Duration.between(t, next).toMinutes()
            total += m; if (h >= NIGHT_FROM || h < NIGHT_TO) night += m
            t = next
        }
        return if (total == 0L) null else night.toDouble() / total
    }

    /** Average price per kWh, kopecks; a single-zone meter (or no valid time) — the day price. */
    fun price(s: ChargeSession, dayKop: Long): Long {
        if (!s.twoZone) return dayKop
        val share = nightShare(s) ?: return dayKop
        return (dayKop * (1 - 0.5 * share)).roundToLong()
    }

    private fun parse(x: String) = try { LocalDateTime.parse(x) } catch (e: Exception) { null }
}
