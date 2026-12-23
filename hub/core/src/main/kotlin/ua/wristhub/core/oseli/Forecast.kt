package ua.wristhub.core.oseli

import java.time.YearMonth
import kotlin.math.roundToLong

data class Expected(val typeId: String, val month: String, val kop: Long, val why: String)

/** Expected costs of a home for the months after [from]; always «≈» — [Expected.why] says what each rests on. */
object OForecast {
    private fun shift(m: String, n: Long) = YearMonth.parse(m).plusMonths(n).toString()

    /** [price]: the unit price for a type in a month («Тарифи»); without it the last known price of the type. */
    fun next(o: Oseli, homeId: String, from: String, n: Int = 3, price: (CType, String) -> Long?): List<Expected> {
        val home = o.homes.firstOrNull { it.id == homeId } ?: return emptyList()
        val out = mutableListOf<Expected>()
        for (t in o.types.filter { it.homeId == homeId && !it.hidden }) {
            val mine = o.charges.filter { it.typeId == t.id && it.month <= from }.sortedBy { it.month }
            if (mine.isEmpty()) continue
            val sign = if (t.sign == Sign.INCOME) -1 else 1
            val perMonth = mine.groupBy { it.month }
            val lastPrice = mine.lastOrNull { it.priceKop != null }?.priceKop
            for (i in 1..n) {
                val m = shift(from, i.toLong())
                val e: Pair<Long, String>? = when {
                    t.irregular -> {
                        val win = (0L..11L).map { shift(from, -it) }.toSet()
                        (mine.filter { it.month in win }.sumOf { it.kop } / 12.0).roundToLong() to "середнє за рік"
                    }
                    t.basis == Basis.PER_PERSON && t.rateKop != null -> t.rateKop * OPeople.at(home, m) to "за мешканцями"
                    t.basis == Basis.METERED -> {
                        val p = price(t, m) ?: lastPrice
                        val qtyOf = { month: String -> perMonth[month]?.mapNotNull { it.qty }?.takeIf { it.isNotEmpty() }?.sum() }
                        val ago = qtyOf(shift(m, -12))
                        when {
                            p == null -> perMonth.getValue(mine.last().month).sumOf { it.kop } to "як минулого разу"
                            perMonth.size >= 13 && ago != null -> (ago * p).roundToLong() to "як рік тому × ціна"
                            else -> {
                                val recent = perMonth.keys.sorted().takeLast(3).mapNotNull(qtyOf)
                                if (recent.isEmpty()) perMonth.getValue(mine.last().month).sumOf { it.kop } to "як минулого разу"
                                else (recent.average() * p).roundToLong() to "середнє 3 міс × ціна"
                            }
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
