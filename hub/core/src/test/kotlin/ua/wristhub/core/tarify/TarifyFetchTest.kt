package ua.wristhub.core.tarify

import ua.wristhub.core.HttpRelay
import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpTransport
import ua.wristhub.core.InMemoryResponseCache
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TarifyFetchTest {
    private fun res(n: String) = javaClass.getResource("/$n")!!.readText()
    private fun relay(pages: Map<String, String>) = HttpRelay(object : HttpTransport {
        override fun execute(req: HttpReq) = 200 to (pages[req.url] ?: "")
    }, InMemoryResponseCache()) { 7L }

    private val site = mapOf(
        PretUrls.HOME to res("pret-home.html"),
        PretUrls.NONHH_INDEX to res("pret-nonhh-2026-12.html"),
        PretUrls.month("6b1bfea844e38ca50015b6bd") to res("pret-nonhh-2027-01.html"),
        PretUrls.month("6af3299e53aac38b5df32844") to res("pret-nonhh-2026-12.html"),
    )

    @Test fun fetchesHouseholdAndTwoNewestMonths() {
        val d = TariffFetch(relay(site)).fetch()!!
        assertEquals(432, d.household!!.kopVat)
        assertEquals(listOf(YearMonth.of(2027, 1), YearMonth.of(2026, 12)), d.months.map { it.month })
        assertEquals(7L, d.fetchedAt)
    }

    @Test fun partialResultWhenTheIndexBreaks() {
        val d = TariffFetch(relay(site + (PretUrls.NONHH_INDEX to "garbage"))).fetch()
        assertNotNull(d!!.household); assertEquals(emptyList(), d.months)
    }

    @Test fun nothingParsedGivesNull() { assertNull(TariffFetch(relay(emptyMap())).fetch()) }

    @Test fun historyFetchesSingleMonthsAndChecksTheMonth() {
        val f = TariffHistoryFetch(relay(site))
        val links = f.links()
        assertEquals(YearMonth.of(2027, 1), links[0].month)
        assertEquals(YearMonth.of(2026, 12), f.month(links[1])!!.month)
        assertNull(f.month(MonthLink(YearMonth.of(2026, 11), "6b1bfea844e38ca50015b6bd"))) // page is January — wrong month rejected
    }
}
