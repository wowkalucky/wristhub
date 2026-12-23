package ua.wristhub.core.oseli

import ua.wristhub.core.kolesa.FuelMath
import kotlin.math.roundToLong

/** Meter readings live in charges: the quantity is this reading minus the previous charge's reading of the type. */
object OMeter {
    /** The latest charge of [typeId] with a reading in a month before [month] (not [self]). A [Charge.newMeter] one is a base too. */
    fun previous(o: Oseli, typeId: String, month: String, self: String? = null): Charge? =
        o.charges.filter { it.typeId == typeId && it.id != self && it.reading != null && it.month < month }.maxByOrNull { it.month }

    /** null without a base or when the reading went down (a new meter? — see [warn]). */
    fun qty(prev: Charge?, reading: Double, night: Boolean = false): Double? {
        val base = (if (night) prev?.readingNight else prev?.reading) ?: return null
        if (reading < base) return null
        return ((reading - base) * 1000).roundToLong() / 1000.0
    }

    fun warn(prev: Charge?, reading: Double, night: Boolean = false): String? {
        val base = (if (night) prev?.readingNight else prev?.reading) ?: return null
        return if (reading < base) "Показник менший за попередній (${fmt(base)}) — новий лічильник?" else null
    }

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else v.toString().replace('.', ',')
}

object OSum {
    /** Day + night; null until the day pair is known. */
    fun kop(qty: Double?, price: Long?, qtyNight: Double?, priceNight: Long?): Long? {
        if (qty == null || price == null) return null
        val night = if (qtyNight != null && priceNight != null) FuelMath.sum(priceNight, qtyNight) else 0L
        return FuelMath.sum(price, qty) + night
    }
}

object OPeople {
    /** Residents in [month]: the last entry from that month or earlier; 1 when none. */
    fun at(h: Home, month: String): Int = h.residents.filter { it.from <= month }.maxByOrNull { it.from }?.count ?: 1
}

data class Prefill(val kop: Long?, val qty: Double?, val priceKop: Long?, val priceNightKop: Long?)

object OPrefill {
    /** What the form starts with for [t] in [month]; [tariffPrice] (day, night) from «Тарифи» wins over the last price. */
    fun of(o: Oseli, t: CType, month: String, tariffPrice: Pair<Long, Long?>?): Prefill {
        val mine = o.charges.filter { it.typeId == t.id && it.month <= month }.sortedBy { it.month }
        return when (t.basis) {
            Basis.FIXED -> Prefill(mine.lastOrNull()?.kop, null, null, null)
            Basis.PER_PERSON -> {
                val home = o.homes.firstOrNull { it.id == t.homeId }
                Prefill(t.rateKop?.let { r -> r * (home?.let { OPeople.at(it, month) } ?: 1) }, null, null, null)
            }
            Basis.METERED -> {
                val lastPriced = mine.lastOrNull { it.priceKop != null }
                val qty = t.sameQtyAs?.let { src -> o.charges.filter { it.typeId == src && it.month == month }.mapNotNull { it.qty }.takeIf { it.isNotEmpty() }?.sum() }
                val price = tariffPrice?.first ?: lastPriced?.priceKop
                val night = if (t.zones == 2) tariffPrice?.second ?: lastPriced?.priceNightKop else null
                Prefill(OSum.kop(qty, price, null, null), qty, price, night)
            }
        }
    }
}
