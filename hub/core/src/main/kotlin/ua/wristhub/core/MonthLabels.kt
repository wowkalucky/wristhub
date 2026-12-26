package ua.wristhub.core

/** Month labels under charts, short: the month's number, «YY.M» on the first bar and on each January. */
object MonthLabels {
    fun axis(months: List<String>, i: Int): String {
        val m = months[i]
        if (m.length != 7 || m[4] != '-') return m
        val mon = m.substring(5).toInt()
        return if (i == 0 || mon == 1) "${m.substring(2, 4)}.$mon" else "$mon"
    }
}
