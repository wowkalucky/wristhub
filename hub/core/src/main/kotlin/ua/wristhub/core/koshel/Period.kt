package ua.wristhub.core.koshel

import java.time.YearMonth

/** What «Кошелі» look at: the 12 full months before this one, a calendar year, or any months from — to. */
data class KPeriod(val kind: Kind, val year: Int? = null, val from: String? = null, val to: String? = null) {
    enum class Kind { LAST12, YEAR, CUSTOM }

    /** Its full months up to the last one before today's: a month in progress is never in an average (shown apart). */
    fun months(today: String): List<String> = all(today).filter { it < today.take(7) }

    private fun all(today: String): List<String> = when (kind) {
        Kind.LAST12 -> KLife.window(today)
        Kind.YEAR -> (1..12).map { "%d-%02d".format(year, it) }
        Kind.CUSTOM -> {
            val (a, b) = listOf(YearMonth.parse(from), YearMonth.parse(to)).sorted()
            generateSequence(a) { it.plusMonths(1) }.takeWhile { !it.isAfter(b) }.map { it.toString() }.toList()
        }
    }

    fun encode(): String = when (kind) { Kind.LAST12 -> "12"; Kind.YEAR -> "y$year"; Kind.CUSTOM -> "c$from:$to" }

    companion object {
        val LAST12 = KPeriod(Kind.LAST12)
        fun year(y: Int) = KPeriod(Kind.YEAR, year = y)
        fun custom(from: String, to: String) = KPeriod(Kind.CUSTOM, from = from, to = to)
        fun parse(s: String?): KPeriod = runCatching {
            when {
                s == "12" -> LAST12
                s!!.startsWith("y") -> year(s.drop(1).toInt())
                s.startsWith("c") -> s.drop(1).split(':').let { (a, b) -> YearMonth.parse(a); YearMonth.parse(b); custom(a, b) }
                else -> LAST12
            }
        }.getOrDefault(LAST12)
    }
}

/** A year of a group, a category or a source: [total] and the average over its [months] with data. */
data class YearRow(val year: Int, val total: Long, val months: Int, val avg: Long)
