package ua.wristhub.core.boxes

import java.math.BigDecimal
import java.math.RoundingMode

/** How the main-meter difference is shared when every box reported. */
enum class DiffMode { EQUAL, PROPORTIONAL }

/**
 * Splits [total] into whole parts proportional to [weights] (largest remainder; ties → lower index).
 * All-zero weights split equally; a negative total is split by magnitude and negated.
 */
fun splitInt(total: Long, weights: List<Long>): List<Long> {
    if (weights.isEmpty()) return emptyList()
    if (total < 0) return splitInt(-total, weights).map { -it }
    val w = if (weights.sum() <= 0L) weights.map { 1L } else weights.map { maxOf(0L, it) }
    val sum = w.sum()
    val base = w.map { total * it / sum }.toMutableList()
    val rem = w.map { total * it % sum }
    var left = total - base.sum()
    rem.withIndex().sortedWith(compareByDescending<IndexedValue<Long>> { it.value }.thenBy { it.index }).forEach {
        if (left > 0) { base[it.index]++; left-- }
    }
    return base
}

data class Alloc(val kwh: List<Int>)

object Allocation {
    /**
     * Whole kWh per box summing to [total]. [deltas]: a box's sub-meter consumption, null = не подав.
     * Everyone reported → the difference (total − Σ) is shared by [mode]. Someone missing → the remainder
     * goes equally to the non-reporters; a negative remainder (sub-meters ran ahead) is spread over the reporters.
     */
    fun month(total: Int, deltas: List<Int?>, mode: DiffMode): Alloc {
        val reported = deltas.indices.filter { deltas[it] != null }
        val missing = deltas.indices.filter { deltas[it] == null }
        val out = MutableList(deltas.size) { deltas[it] ?: 0 }
        val rem = (total - reported.sumOf { deltas[it]!! }).toLong()
        if (missing.isEmpty()) {
            val weights = if (mode == DiffMode.EQUAL) deltas.map { 1L } else deltas.map { it!!.toLong() }
            splitInt(rem, weights).forEachIndexed { i, s -> out[i] += s.toInt() }
        } else if (rem >= 0) {
            splitInt(rem, missing.map { 1L }).forEachIndexed { k, s -> out[missing[k]] = s.toInt() }
        } else {
            splitInt(rem, reported.map { 1L }).forEachIndexed { k, s -> out[reported[k]] += s.toInt() }
        }
        return Alloc(out)
    }
}

object Money {
    /** The bill in kopecks: kWh × price with VAT, half-up. */
    fun bill(totalKwh: Int, priceKopVat: Double): Long =
        BigDecimal.valueOf(priceKopVat).multiply(BigDecimal(totalKwh)).setScale(0, RoundingMode.HALF_UP).toLong()

    /** Bill shared by kWh so that the kopecks add up exactly. */
    fun split(bill: Long, kwh: List<Int>): List<Long> = if (bill == 0L) kwh.map { 0L } else splitInt(bill, kwh.map { it.toLong() })

    fun uah(kop: Long): String {
        val sign = if (kop < 0) "−" else ""
        val a = Math.abs(kop)
        val grivni = (a / 100).toString().reversed().chunked(3).joinToString(" ").reversed()
        return "$sign$grivni,%02d ₴".format(a % 100)
    }
}
