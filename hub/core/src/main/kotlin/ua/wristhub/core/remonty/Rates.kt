package ua.wristhub.core.remonty

// Rates live in core/money (shared with «Колеса»); these names keep «Будови» reading as before.
typealias RateSource = ua.wristhub.core.money.RateSource
typealias DayRate = ua.wristhub.core.money.DayRate
typealias Planned = ua.wristhub.core.money.Planned
typealias Usd = ua.wristhub.core.money.Usd
typealias RateBook = ua.wristhub.core.money.RateBook
typealias NbuRate = ua.wristhub.core.money.NbuRate
typealias MinfinIfRate = ua.wristhub.core.money.MinfinIfRate
typealias RatesFetch = ua.wristhub.core.money.RatesFetch

fun upsert(rates: List<DayRate>, r: DayRate): List<DayRate> = ua.wristhub.core.money.upsert(rates, r)

/** USD of an expense: its own $ when typed, else the day's rate (see [RateBook.usd]). */
fun RateBook.usd(e: Expense, main: RateSource): Usd? = usd(e.date, e.kop, e.usdCents, main)

object RatesNeeded {
    /** Cities to fetch daily: Франківськ always, plus every automatic city an object goes by. */
    fun cities(r: Remonty): Set<RateSource> = (setOf(RateSource.IF) + r.objects.map { it.localRate }).filter { MinfinIfRate.urlOf(it) != null }.toSet()

    /** Expense and payment dates (₴ only) with no НБУ rate of their own — to fetch back. */
    fun nbuDates(r: Remonty): List<String> {
        val have = r.rates.filter { it.source == RateSource.NBU }.map { it.date }.toSet()
        return r.expenses.filter { it.usdCents == null && it.date !in have }.map { it.date }.distinct().sorted()
    }
}
