package ua.wristhub.core.oseli

import java.time.YearMonth
import kotlin.math.roundToLong

data class Expected(val typeId: String, val month: String, val kop: Long, val why: String)

/**
 * Expected money of a home for the months after [from]; always «≈». A type is expected by its plan («Запланувати»: the
 * rate, monthly or in its month once a year) or from its facts («Екстраполювати»: the same month a year ago once there
 * is a year of history, else the average of the last 3 months with facts; once a year — as last year).
 */
object OForecast {
    private fun shift(m: String, n: Long) = YearMonth.parse(m).plusMonths(n).toString()

    /** What the type's expectation rests on when the owner hasn't said. */
    fun mode(o: Oseli, t: CType): Expect = t.expect ?: when {
        t.irregular && t.yearMonth == null -> Expect.NONE
        t.rateKop != null && o.charges.none { it.typeId == t.id && it.isFact } -> Expect.PLAN
        else -> Expect.EXTRAPOLATE
    }

    fun next(o: Oseli, homeId: String, from: String, n: Int = 3): List<Expected> {
        val home = o.homes.firstOrNull { it.id == homeId } ?: return emptyList()
        val counted = OFacts.counted(o)
        val out = mutableListOf<Expected>()
        for (t in o.types.filter { it.homeId == homeId && !it.hidden }) {
            val sign = if (t.sign == Sign.INCOME) -1 else 1
            val per = counted.filter { it.typeId == t.id && it.month <= from }.groupBy { it.month }.mapValues { (_, l) -> l.sumOf { it.kop } }
            val mode = mode(o, t)
            for (i in 1..n) {
                val m = shift(from, i.toLong())
                if (t.yearMonth != null && YearMonth.parse(m).monthValue != t.yearMonth) continue
                val e: Pair<Long, String>? = when (mode) {
                    Expect.NONE -> null
                    Expect.PLAN -> t.rateKop?.let { r -> (if (t.basis == Basis.PER_PERSON) r * OPeople.at(home, m) else r) to "заплановано" }
                    Expect.EXTRAPOLATE -> when {
                        per.isEmpty() -> null
                        t.yearMonth != null -> (0L..11L).map { shift(from, -it) }.mapNotNull { per[it] }.takeIf { it.isNotEmpty() }?.let { it.sum() to "як торік" }
                        t.irregular -> ((0L..11L).map { shift(from, -it) }.sumOf { per[it] ?: 0L } / 12.0).roundToLong() to "середнє за рік"
                        per.size >= 13 && per[shift(m, -12)] != null -> per.getValue(shift(m, -12)) to "як рік тому"
                        else -> per.keys.sorted().takeLast(3).map { per.getValue(it) }.average().roundToLong() to "середнє 3 міс"
                    }
                }
                e?.let { (kop, why) -> out += Expected(t.id, m, sign * kop, why) }
            }
        }
        return out
    }
}
