package ua.wristhub.core.koshel

/** Resilience: what the liquid reserves cover at the full and at the basic cost of life, and what would be cut. */
object KReserve {
    /** Groups cut first in hard times; the rest is basic. */
    val DEFAULT_CUTTABLE: Set<String> = setOf("fun", "hobby", "shopping", "gifts", "travel", "tech", "renovation", "good", "people")

    fun cuttable(s: KSettings): Set<String> = s.cuttable ?: DEFAULT_CUTTABLE

    /** The monthly average without the cuttable groups (same denominator as the home's average). */
    fun basicAvg(entries: List<Entry>, window: List<String>, cuttable: Set<String>): Long =
        KLife.byGroup(entries, window).filterKeys { it !in cuttable }.values.sum()

    /** The cuttable groups with their monthly average, biggest first. */
    fun cuts(entries: List<Entry>, window: List<String>, cuttable: Set<String>): List<Pair<String, Long>> =
        KLife.byGroup(entries, window).filterKeys { it in cuttable }.toList().sortedByDescending { it.second }

    /** Months [liquidKop] lasts at [monthlyKop]; null when there is nothing to last or nothing spent. */
    fun months(liquidKop: Long, monthlyKop: Long): Double? = if (liquidKop <= 0 || monthlyKop <= 0) null else liquidKop.toDouble() / monthlyKop
}

/** A month's income and spending (capital apart); [ratio] — the share of income eaten, null without either. */
data class Burn(val month: String, val incomeKop: Long, val spentKop: Long, private val hasSpend: Boolean = true) {
    val ratio: Double? get() = if (incomeKop <= 0 || !hasSpend) null else spentKop.toDouble() / incomeKop
    val savedKop: Long get() = incomeKop - spentKop
}

/** «Норма проїдання»: how much of the income the cost of life eats, as the home counts both. */
object KBurn {
    fun monthly(entries: List<Entry>, window: List<String>): List<Burn> = window.map { m ->
        val l = entries.filter { it.month == m && !it.ignored && KLife.data(it) }
        Burn(m, l.filter(KLife::income).sumOf { it.kop }, l.sumOf(KLife::cost).coerceAtLeast(0), l.any { KLife.spendData(it) && KLife.cost(it) != 0L })
    }

    /** Over the months of [window] that have both income and spending. */
    fun over(entries: List<Entry>, window: List<String>): Burn? {
        val ms = monthly(entries, window).filter { it.ratio != null }
        if (ms.isEmpty()) return null
        return Burn("${ms.first().month}..${ms.last().month}", ms.sumOf { it.incomeKop }, ms.sumOf { it.spentKop })
    }
}
