package ua.wristhub.core.builds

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
        assertEquals("https://bank.gov.ua/NBUStatService/v1/statdirectory/exchange?valcode=EUR&date=20261219&json", NbuRate.url(LocalDate.of(2026, 12, 19), "EUR"))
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

/** Old expenses (entered after the fact) have НБУ fetched back but no business rate: the main source must not turn them into $0. */
class RateFallbackTest {
    private fun e(date: String, uah: Long) = Expense("e", date, uah * 100, catId = "mat")
    private val nbu = DayRate("2024-03-31", RateSource.NBU, 40.0)

    @Test fun mainSourceWithNothingThatEarlyFallsBackToNbu() {
        val book = RateBook(listOf(nbu, DayRate("2026-12-20", RateSource.IF, 45.4)))
        assertEquals(Usd(1000_00, "≈ НБУ за 31.03"), book.usd(e("2024-03-31", 40_000), RateSource.IF))
    }

    @Test fun nbuOfTheDayBeatsAStaleMainRate() {
        val book = RateBook(listOf(nbu, DayRate("2023-01-02", RateSource.IF, 30.0)))
        assertEquals(Usd(1000_00, "≈ НБУ за 31.03"), book.usd(e("2024-03-31", 40_000), RateSource.IF))
    }

    @Test fun mainRateOfTheSameDayStillWins() {
        val book = RateBook(listOf(nbu, DayRate("2024-03-31", RateSource.IF, 50.0)))
        assertEquals(Usd(800_00, null), book.usd(e("2024-03-31", 40_000), RateSource.IF))
    }

    @Test fun mainRateOfTheDayBeforeWinsATie() {
        val book = RateBook(listOf(DayRate("2024-03-30", RateSource.NBU, 40.0), DayRate("2024-03-30", RateSource.IF, 50.0)))
        assertEquals(Usd(800_00, "≈ курс за 30.03"), book.usd(e("2024-03-31", 40_000), RateSource.IF))
    }
}

/** «Локальний» course by city: Minfin's cash sell rate for each automatic city an object goes by. */
class CityRateTest {
    private fun res(name: String) = javaClass.classLoader.getResource(name)!!.readText()

    @Test fun cashQuoteBuySellMid() {
        val q = MinfinIfRate.quote(res("minfin-usd-if-2026-12-20.html"))!!
        assertEquals(45.15, q.buy); assertEquals(45.20, q.sell); assertEquals(45.175, q.mid); assertEquals(false, q.banks)
        assertEquals(45.23, MinfinIfRate.quote(res("minfin-usd-kharkov-2026-12-23.html"))!!.mid)
    }
    @Test fun noCashFallsBackToBanks() {
        val q = MinfinIfRate.quote(res("minfin-usd-poltava-2026-12-20.html"))!!
        assertEquals(45.02194, q.buy); assertEquals(45.54182, q.sell); assertEquals(45.28188, q.mid); assertEquals(true, q.banks)
    }
    @Test fun dayRateFromQuote() {
        val d = MinfinIfRate.quote(res("minfin-usd-if-2026-12-20.html"))!!.dayRate("2026-12-20", RateSource.IF)
        assertEquals(DayRate("2026-12-20", RateSource.IF, 45.175, buy = 45.15, sell = 45.20), d)
    }

    @Test fun kharkivParsesLikeFrankivsk() {
        assertEquals(45.26, MinfinIfRate.parse(res("minfin-usd-kharkov-2026-12-23.html")))
        assertEquals("https://minfin.com.ua/ua/currency/kharkov/usd/", MinfinIfRate.urlOf(RateSource.KHARKIV))
    }

    @Test fun poltavaParsesLikeFrankivsk() {
        assertEquals(45.54182, MinfinIfRate.parse(res("minfin-usd-poltava-2026-12-20.html")))
        assertEquals("https://minfin.com.ua/ua/currency/poltava/usd/", MinfinIfRate.urlOf(RateSource.POLTAVA))
        assertEquals(MinfinIfRate.URL, MinfinIfRate.urlOf(RateSource.IF))
        assertNull(MinfinIfRate.urlOf(RateSource.KOLOMYIA), "typed in by hand")
    }

    @Test fun citiesToFetchAreThoseObjectsGoBy() {
        val r = Defaults.empty().let { it.copy(objects = it.objects + Obj("c", "Чужа", localRate = RateSource.POLTAVA) + Obj("k", "К", localRate = RateSource.KOLOMYIA)) }
        assertEquals(setOf(RateSource.IF, RateSource.POLTAVA), RatesNeeded.cities(r))
    }
}
