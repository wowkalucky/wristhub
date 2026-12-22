package ua.wristhub.core.money

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Dollars of any record: its own $ when typed, else the day's rate of the main source (НБУ fallback as in «Будови»). */
class RateBookTest {
    private val book = RateBook(listOf(DayRate("2027-01-10", RateSource.NBU, 40.0)))

    @Test fun usdOfUahOnlyUsesDayRate() = assertEquals(Usd(100_00, null), book.usd("2027-01-10", 4_000_00, null, RateSource.NBU))
    @Test fun usdOwnAmountWins() = assertEquals(Usd(90_00, null), book.usd("2027-01-10", 4_000_00, 90_00, RateSource.NBU))
    @Test fun noRateBeforeAnyDay() = assertNull(book.usd("2027-01-05", 4_000_00, null, RateSource.NBU))
}

class MoneyInputTest {
    @Test fun amountsDollarsAtCourse() = assertEquals(MoneyInput.Amounts(80_000_00, 2_000_00), MoneyInput.amounts("", "2000", 40.0))
    @Test fun oneCurrencyBothIsNull() = assertNull(MoneyInput.oneCurrency("1", "2"))
    @Test fun dateDots() = assertEquals("2027-03-01", MoneyInput.date("1.3.27"))
}
