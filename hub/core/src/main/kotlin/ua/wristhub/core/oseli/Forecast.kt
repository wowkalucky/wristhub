package ua.wristhub.core.oseli

import java.time.YearMonth
import kotlin.math.roundToLong

data class Expected(val typeId: String, val month: String, val kop: Long, val why: String)

/** Expected costs of a home for the months after [from]; always «≈» — [Expected.why] says what each rests on. */
object OForecast {
    private fun shift(m: String, n: Long) = YearMonth.parse(m).plusMonths(n).toString()

    /** [price]: the unit price (day, night) for a type in a month («Тарифи»); without it the last known price of the type. */
    fun next(o: Oseli, homeId: String, from: String, n: Int = 3, price: (CType, String) -> Pair<Long, Long?>?): List<Expected> {
        val home = o.homes.firstOrNull { it.id == homeId } ?: return emptyList()
        val out = mutableListOf<Expected>()
        for (t in o.types.filter { it.homeId == homeId && !it.hidden }) {
            val mine = o.charges.filter { it.typeId == t.id && it.month <= from }.sortedBy { it.month }
            // A type with only a rate (a plan moved in from «Кошелі») is expected at that rate.
            if (mine.isEmpty() && (t.rateKop == null || t.basis != Basis.FIXED || (t.irregular && t.yearMonth == null))) continue
            val sign = if (t.sign == Sign.INCOME) -1 else 1
            val perMonth = mine.groupBy { it.month }
            val lastPrice = mine.lastOrNull { it.priceKop != null }?.priceKop
            val lastNight = mine.lastOrNull { it.priceNightKop != null }?.priceNightKop
            for (i in 1..n) {
                val m = shift(from, i.toLong())
                val e: Pair<Long, String>? = when {
                    t.yearMonth != null -> if (YearMonth.parse(m).monthValue != t.yearMonth) null else {
                        val year = (0L..11L).map { shift(from, -it) }.toSet()
                        mine.filter { it.month in year }.takeIf { it.isNotEmpty() }?.let { it.sumOf { c -> c.kop } to "як торік" }
                            ?: t.rateKop?.let { it to "за ставкою" }
                    }
                    mine.isEmpty() -> t.rateKop!! to "за ставкою"
                    t.irregular -> {
                        val win = (0L..11L).map { shift(from, -it) }.toSet()
                        (mine.filter { it.month in win }.sumOf { it.kop } / 12.0).roundToLong() to "середнє за рік"
                    }
                    t.basis == Basis.PER_PERSON && t.rateKop != null -> t.rateKop * OPeople.at(home, m) to "за мешканцями"
                    t.basis == Basis.METERED -> {
                        val tp = price(t, m)
                        val p = tp?.first ?: lastPrice
                        val pn = tp?.second ?: lastNight
                        fun qtyOf(month: String, night: Boolean) = perMonth[month]?.mapNotNull { if (night) it.qtyNight else it.qty }?.takeIf { it.isNotEmpty() }?.sum()
                        /** The expected quantity of one zone and how it was found; null without quantities. */
                        fun q(night: Boolean): Pair<Double, String>? {
                            val ago = qtyOf(shift(m, -12), night)
                            if (perMonth.size >= 13 && ago != null) return ago to "як рік тому × ціна"
                            val recent = perMonth.keys.sorted().takeLast(3).mapNotNull { qtyOf(it, night) }
                            return if (recent.isEmpty()) null else recent.average() to "середнє 3 міс × ціна"
                        }
                        val day = q(false)
                        if (p == null || day == null) perMonth.getValue(mine.last().month).sumOf { it.kop } to "як минулого разу"
                        else {
                            val night = if (t.zones == 2 && pn != null) q(true)?.first?.let { it * pn } ?: 0.0 else 0.0
                            (day.first * p + night).roundToLong() to day.second
                        }
                    }
                    else -> perMonth.getValue(mine.last().month).sumOf { it.kop } to "як минулого місяця"
                }
                e?.let { (kop, why) -> out += Expected(t.id, m, sign * kop, why) }
            }
        }
        return out
    }
}
