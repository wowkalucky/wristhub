package ua.wristhub.core.money

import kotlin.test.Test
import kotlin.test.assertEquals

/** A deal's payment schedule on its own — the same numbers as «Будови»' deal tests. */
class DealBookTest {
    private val rates = listOf(DayRate("2027-01-01", RateSource.NBU, 40.0), DayRate("2027-01-20", RateSource.NBU, 40.0))
    private val uah = Terms(300_00, null, listOf(Planned("2027-01-10", kop = 100_00), Planned("2027-02-10", kop = 100_00), Planned("2027-03-10", kop = 100_00)))
    private fun paid(vararg k: Long) = k.mapIndexed { i, v -> Paid("2027-01-0${i + 1}", v, null) }

    @Test fun overdueIsDueAndUnpaid() =
        assertEquals(listOf("2027-02-10"), DealBook(rates, RateSource.NBU, "2027-02-20").overdue(uah, paid(100_00)).map { it.first.date })
    @Test fun remainingUah() = assertEquals(200_00L, DealBook(rates, RateSource.NBU, "2027-02-20").remaining(uah, paid(100_00)))
    @Test fun withPaymentKeepsDateOrder() =
        assertEquals(listOf("2027-01-10", "2027-01-20", "2027-02-10", "2027-03-10"), DealBook.withPayment(uah.planned, null, Planned("2027-01-20", kop = 50_00)).map { it.date })

    private val usd = Terms(null, 5_000_00, listOf(Planned("2027-01-10", usdCents = 900_00)))
    private val usdPaid = listOf(Paid("2027-01-01", 120_000_00, 3_000_00))

    @Test fun headIsPaidFirst() = assertEquals(listOf(900_00L * 40), DealBook(rates, RateSource.NBU, "2027-01-20").openPlanned(usd, usdPaid).map { it.second })
    @Test fun warningInDollars() =
        assertEquals("заплановані платежі $ 900, а залишок $ 2 000", DealBook(rates, RateSource.NBU, "2027-01-20").warning(usd, usdPaid))
    @Test fun closedWhenPaidInFull() =
        assertEquals(true, DealBook(rates, RateSource.NBU, "2027-01-20").isClosed(uah, paid(100_00, 100_00, 100_00)))
}
