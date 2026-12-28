package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import ua.wristhub.core.money.RateBook

/** ₴ and $ of a set of records; [noRate] — records whose $ is unknown (no rate for their day), left out of [usdCents]. */
data class SumUsd(val kop: Long, val usdCents: Long, val noRate: Int)
/** Per 100 km: litres, kWh, money for fuel and charging (≈ — averaged, no «full tank»). */
data class Per100(val liters: Double?, val kwh: Double?, val moneyKop: Long?)
/** A sold vehicle's whole story: purchase + everything spent − sale. */
/** Why there is no capital kilometre (or, for [SOLD], that it is the ownership's). */
enum class CapitalGap { NO_ESTIMATE, FEW_KM, SOLD }
/** The capital kilometre: purchase + «Купівля» records + spending − estimate (or sale), per km since the purchase. */
data class CapitalKm(val perKmKop: Long?, val estOn: String?, val gap: CapitalGap?,
    /** $ per km from historic rates (typed $ or the day's rate); [noRate] — parts with no rate, left out of it. */
    val usdPerKm: Double? = null, val noRate: Int = 0)

data class Ownership(val months: Int, val km: Long?, val total: SumUsd, val perMonth: SumUsd, val perKmKop: Long?)

object Metrics {
    /** Purchase and sale are the vehicle's own story, not spending. */
    private val notSpending = setOf("buy", "sell")
    const val MIN_KM = 500L

    private fun owned(k: Kolesa, vehicleId: String?) =
        k.vehicles.filter { if (vehicleId == null) !it.sold else it.id == vehicleId }.map { it.id }.toSet()

    internal fun sum(k: Kolesa, recs: List<Rec>): SumUsd {
        val book = RateBook(k.rates)
        val us = recs.map { book.usd(it.date, it.kop, it.usdCents, k.mainRate) }
        return SumUsd(recs.sumOf { it.kop }, us.sumOf { it?.cents ?: 0 }, us.count { it == null })
    }

    private fun spending(k: Kolesa, vehicleId: String?, from: String?, to: String?): List<Rec> {
        val ids = owned(k, vehicleId)
        return k.records.filter { it.vehicleId in ids && it.catId !in notSpending && (from == null || it.date >= from) && (to == null || it.date <= to) }
    }

    /** Spent (purchase and sale aside) by one vehicle, or by all still owned ([vehicleId] null), within [from]..[to] when given. */
    fun spent(k: Kolesa, vehicleId: String?, from: String?, to: String?): SumUsd = sum(k, spending(k, vehicleId, from, to))

    fun byGroup(k: Kolesa, vehicleId: String, from: String?, to: String?): Map<Group, SumUsd> {
        val group = k.categories.associate { it.id to it.group }
        return spending(k, vehicleId, from, to).groupBy { group[it.catId] ?: Group.SERVICE }.mapValues { (_, rs) -> sum(k, rs) }
    }

    private fun driven(k: Kolesa, vehicleId: String): Long? {
        val pts = Mileage.points(k, vehicleId)
        return if (pts.size < 2) null else pts.last().second - pts.first().second
    }

    /** ₴ per km (in kopecks) since the first known odometer; only once [MIN_KM] km are behind. */
    fun costPerKmKop(k: Kolesa, vehicleId: String, today: String): Long? {
        val km = driven(k, vehicleId)?.takeIf { it >= MIN_KM } ?: return null
        return spent(k, vehicleId, null, today).kop / km
    }

    /** The clean kilometre: only what driving costs — use, service, mandatory; accessories and credit (ownership) aside. */
    fun cleanCostPerKmKop(k: Kolesa, vehicleId: String, today: String): Long? {
        val km = driven(k, vehicleId)?.takeIf { it >= MIN_KM } ?: return null
        val group = k.categories.associate { it.id to it.group }
        return spending(k, vehicleId, null, today).filter { (group[it.catId] ?: Group.SERVICE) != Group.OWNERSHIP }.sumOf { it.kop } / km
    }

    /** The full kilometre in $ (each record at its own day's rate). */
    fun costPerKmUsd(k: Kolesa, vehicleId: String, today: String): Double? {
        val km = driven(k, vehicleId)?.takeIf { it >= MIN_KM } ?: return null
        return spent(k, vehicleId, null, today).usdCents / 100.0 / km
    }

    /** The clean kilometre in $ (ownership aside). */
    fun cleanCostPerKmUsd(k: Kolesa, vehicleId: String, today: String): Double? {
        val km = driven(k, vehicleId)?.takeIf { it >= MIN_KM } ?: return null
        val group = k.categories.associate { it.id to it.group }
        return sum(k, spending(k, vehicleId, null, today).filter { (group[it.catId] ?: Group.SERVICE) != Group.OWNERSHIP }).usdCents / 100.0 / km
    }

    /** Quantity after the first record over the km between the first and the last (last 90 days when 2+ records there, else all). */
    private fun rate(recs: List<Rec>, today: String, value: (Rec) -> Double): Double? {
        val all = recs.filter { it.km != null }.sortedWith(compareBy({ it.date }, { it.km }))
        val from = LocalDate.parse(today).minusDays(90).toString()
        val use = all.filter { it.date >= from }.takeIf { it.size >= 2 } ?: all
        if (use.size < 2) return null
        val km = use.last().km!! - use.first().km!!
        if (km <= 0) return null
        return use.drop(1).sumOf(value) / km * 100
    }

    fun per100(k: Kolesa, vehicleId: String, today: String): Per100 {
        val mine = k.records.filter { it.vehicleId == vehicleId }
        val fuel = mine.filter { it.catId == "fuel" }; val charge = mine.filter { it.catId == "charge" }
        val liters = rate(fuel.filter { it.qty != null }, today) { it.qty!! }
        val kwh = rate(charge.filter { it.qty != null }, today) { it.qty!! }
        val money = rate(fuel + charge, today) { it.kop.toDouble() }?.let { Math.round(it) }
        return Per100(liters?.let { round1(it) }, kwh?.let { round1(it) }, money)
    }

    private fun round1(x: Double) = Math.round(x * 10) / 10.0

    /**
     * A ₴/$ pair on its own date: what was typed wins. Hryvnias of dollars are the fact's and the same everywhere — НБУ
     * of the day (rule 1); dollars of hryvnias are this app's own view — its main rate, else НБУ.
     */
    internal fun pair(k: Kolesa, date: String?, kop: Long?, usdCents: Long?): SumUsd {
        if (kop == null && usdCents == null) return SumUsd(0, 0, 0)
        val book = RateBook(k.rates)
        val nbu = date?.let { book.on(it, ua.wristhub.core.money.RateSource.NBU)?.first }
        val rate = date?.let { book.on(it, k.mainRate)?.first } ?: nbu
        val uah = kop ?: (nbu ?: rate)?.let { RateBook.kop(usdCents!!, it) }
        val usd = usdCents ?: rate?.let { RateBook.cents(kop!!, it) }
        return SumUsd(uah ?: 0, usd ?: 0, if (uah == null || usd == null) 1 else 0)
    }

    internal operator fun SumUsd.plus(o: SumUsd) = SumUsd(kop + o.kop, usdCents + o.usdCents, noRate + o.noRate)
    internal operator fun SumUsd.minus(o: SumUsd) = SumUsd(kop - o.kop, usdCents - o.usdCents, noRate + o.noRate)

    fun ownership(k: Kolesa, vehicleId: String): Ownership? {
        val v = k.vehicles.firstOrNull { it.id == vehicleId && it.sold } ?: return null
        val paidForIt = sum(k, k.records.filter { it.vehicleId == vehicleId && it.catId == "buy" })
        val total = pair(k, v.boughtOn, v.buyKop, v.buyUsdCents) + paidForIt + spent(k, vehicleId, null, null) - pair(k, v.soldOn, v.soldKop, v.soldUsdCents)
        val months = v.boughtOn?.let { ChronoUnit.MONTHS.between(LocalDate.parse(it), LocalDate.parse(v.soldOn!!)).toInt() }?.coerceAtLeast(1) ?: 1
        val km = v.soldKm?.let { s -> v.buyKm?.let { s - it } } ?: driven(k, vehicleId)
        return Ownership(months, km, total, SumUsd(Math.round(total.kop.toDouble() / months), Math.round(total.usdCents.toDouble() / months), total.noRate),
            km?.takeIf { it > 0 }?.let { total.kop / it })
    }

    /** A vehicle still owned: with its estimated sale price; a sold one — [ownership]'s kilometre. */
    fun capitalPerKmKop(k: Kolesa, vehicleId: String, today: String): CapitalKm {
        val v = k.vehicles.firstOrNull { it.id == vehicleId } ?: return CapitalKm(null, null, CapitalGap.NO_ESTIMATE)
        if (v.sold) return CapitalKm(ownership(k, vehicleId)?.perKmKop, null, CapitalGap.SOLD)
        if (v.estKop == null && v.estUsdCents == null) return CapitalKm(null, null, CapitalGap.NO_ESTIMATE)
        val now = Mileage.at(k, vehicleId, today, today)
        val start = v.buyKm ?: Mileage.points(k, vehicleId).firstOrNull()?.second
        val km = if (now != null && start != null) now - start else null
        if (km == null || km < MIN_KM) return CapitalKm(null, v.estOn, CapitalGap.FEW_KM)
        val total = pair(k, v.boughtOn, v.buyKop, v.buyUsdCents) + sum(k, k.records.filter { it.vehicleId == vehicleId && it.catId == "buy" }) +
            spent(k, vehicleId, null, today) - pair(k, v.estOn, v.estKop, v.estUsdCents)
        return CapitalKm(total.kop / km, v.estOn, null, total.usdCents / 100.0 / km, total.noRate)
    }

    /** The estimate is older than 6 months — time to update it. */
    fun estimateStale(v: Vehicle, today: String): Boolean = v.estOn != null && v.estOn < LocalDate.parse(today).minusMonths(6).toString()
}
