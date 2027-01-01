package ua.wristhub.core.money

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** НБУ and Minfin parsing, URLs and the day-rate store rules. */
class RatesTest {
    private fun res(n: String) = javaClass.getResource("/$n")!!.readText()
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

    @Test fun manualBeatsAutomaticSameDay() {
        val auto = DayRate("2027-01-05", RateSource.IF, 45.0, manual = false)
        val manual = DayRate("2027-01-05", RateSource.IF, 46.0, manual = true)
        assertEquals(listOf(manual), upsert(upsert(emptyList(), manual), auto))
        assertEquals(listOf(manual), upsert(listOf(auto), manual))
    }
}

/** City courses: Minfin's cash quote (buy, sell, middle) for each automatic city. */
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
}
