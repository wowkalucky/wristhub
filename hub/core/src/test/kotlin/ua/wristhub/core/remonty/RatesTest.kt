package ua.wristhub.core.remonty

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RatesTest {
    private fun res(n: String) = javaClass.getResource("/$n")!!.readText()
    private fun e(date: String, kop: Long, usd: Long? = null) = Expense("e", date, kop, usd, "mat")

    @Test fun parsesNbu() {
        assertEquals(45.2542, NbuRate.parse(res("nbu-usd-2026-12-19.json")))
        assertEquals("https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange?valcode=USD&date=20261219&json", NbuRate.url(LocalDate.of(2026, 12, 19)))
    }

    @Test fun parsesMinfinSell() {
        assertEquals(45.20, MinfinIfRate.parse(res("minfin-usd-if-2026-12-20.html")))
    }

    @Test fun brokenPagesAreNull() {
        assertNull(NbuRate.parse("[]")); assertNull(NbuRate.parse("<html>")); assertNull(MinfinIfRate.parse("<html>no rates</html>"))
    }

    @Test fun expenseOwnRateWins() {
        val book = RateBook(listOf(DayRate("2027-01-05", RateSource.NBU, 45.0)))
        assertEquals(Usd(1000_00, null), book.usd(e("2027-01-05", 46_000_00, 1000_00), RateSource.NBU))
    }

    @Test fun convertsWithTheMainSourceOfThatDay() {
        val book = RateBook(listOf(DayRate("2027-01-05", RateSource.NBU, 40.0), DayRate("2027-01-05", RateSource.IF, 50.0)))
        assertEquals(Usd(100_00, null), book.usd(e("2027-01-05", 4_000_00), RateSource.NBU))
        assertEquals(Usd(80_00, null), book.usd(e("2027-01-05", 4_000_00), RateSource.IF))
    }

    @Test fun nearestEarlierDayIsMarkedApprox() {
        val book = RateBook(listOf(DayRate("2027-01-03", RateSource.NBU, 40.0), DayRate("2027-01-09", RateSource.NBU, 50.0)))
        assertEquals(Usd(100_00, "≈ курс за 03.01"), book.usd(e("2027-01-05", 4_000_00), RateSource.NBU))
        assertEquals(40.0 to "≈ курс за 03.01", book.on("2027-01-05", RateSource.NBU))
    }

    @Test fun noRateAtAllIsNull() {
        assertNull(RateBook(listOf(DayRate("2027-01-09", RateSource.NBU, 50.0))).usd(e("2027-01-05", 4_000_00), RateSource.NBU))
    }

    @Test fun manualBeatsAutomaticSameDay() {
        val auto = DayRate("2027-01-05", RateSource.IF, 45.0, manual = false)
        val manual = DayRate("2027-01-05", RateSource.IF, 46.0, manual = true)
        assertEquals(listOf(manual), upsert(upsert(emptyList(), manual), auto))
        assertEquals(listOf(manual), upsert(listOf(auto), manual))
    }
}
