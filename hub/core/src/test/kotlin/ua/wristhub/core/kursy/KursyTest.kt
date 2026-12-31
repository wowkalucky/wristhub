package ua.wristhub.core.kursy

import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KursyTest {
    private val rates = listOf(
        DayRate("2027-01-08", RateSource.NBU, 40.0), DayRate("2027-01-10", RateSource.NBU, 40.5),
        DayRate("2027-01-10", RateSource.IF, 41.0), DayRate("2027-01-09", RateSource.KHARKIV, 40.9),
        DayRate("2027-01-07", RateSource.KOLOMYIA, 40.7, manual = true),
    )

    @Test fun cardsInOrderTodayOrLatest() {
        val cs = Kursy.cards(rates, "2027-01-10", Kursy.ALL - RateSource.NBU_EUR)
        assertEquals(listOf(RateSource.NBU, RateSource.IF, RateSource.POLTAVA, RateSource.KHARKIV, RateSource.KOLOMYIA), cs.map { it.source })
        assertEquals(40.5, cs[0].rate); assertNull(cs[0].approxFrom); assertEquals(0.5, cs[0].change!!, 1e-9)
        assertEquals("2027-01-09", cs[3].approxFrom); assertNull(cs[3].change)
        assertNull(cs[2].rate); assertTrue(cs[4].manual)
    }
    @Test fun hiddenSourcesLeftOut() =
        assertEquals(listOf(RateSource.NBU, RateSource.IF), Kursy.cards(rates, "2027-01-10", listOf(RateSource.NBU, RateSource.IF)).map { it.source })

    @Test fun historyNewestFirstWithChange() {
        val h = Kursy.history(rates, RateSource.NBU, "2027-01-10", 30)
        assertEquals(listOf("2027-01-10", "2027-01-08"), h.map { it.date }); assertEquals(0.5, h[0].change!!, 1e-9); assertNull(h[1].change)
    }
    @Test fun historyWindow() = assertEquals(1, Kursy.history(rates, RateSource.NBU, "2027-01-10", 2).size)

    @Test fun absorbKeepsManual() {
        val shared = listOf(DayRate("2027-01-10", RateSource.IF, 41.0, manual = true))
        assertEquals(41.0, Kursy.absorb(shared, listOf(DayRate("2027-01-10", RateSource.IF, 42.0))).single().rate)
    }
    @Test fun newOnesAreThoseNotInShared() {
        val shared = listOf(DayRate("2027-01-10", RateSource.NBU, 40.5))
        val model = shared + DayRate("2027-01-10", RateSource.KOLOMYIA, 41.2, manual = true)
        assertEquals(listOf(RateSource.KOLOMYIA), Kursy.fresh(model, shared).map { it.source })
    }
    @Test fun codecRoundTrip() = assertEquals(rates.sortedWith(compareBy({ it.date }, { it.source })), KursyCodec.decode(KursyCodec.encode(rates)))
}

class KursyMergeTest {
    private fun r(d: String, s: RateSource, v: Double, m: Boolean = false) = DayRate(d, s, v, m)
    @Test fun missingOnlyNewKeys() {
        val shared = listOf(r("2027-01-10", RateSource.KOLOMYIA, 41.2, true))
        val file = listOf(r("2027-01-10", RateSource.KOLOMYIA, 41.0, true), r("2027-01-09", RateSource.NBU, 40.0))
        assertEquals(listOf(RateSource.NBU), Kursy.missing(file, shared).map { it.source })
    }
    @Test fun euroComesRightAfterTheDollarНБУ() = assertEquals(listOf(RateSource.NBU, RateSource.NBU_EUR), Kursy.ALL.take(2))
    @Test fun euroIsNotADollarRate() { assertEquals("EUR", RateSource.NBU_EUR.currency); assertTrue(Kursy.ALL.filter { it != RateSource.NBU_EUR }.all { it.currency == "USD" }) }
    @Test fun dollarAppsGetNoEuroRates() {
        val shared = listOf(r("2027-01-10", RateSource.NBU, 40.0, false), r("2027-01-10", RateSource.NBU_EUR, 47.0, false))
        assertEquals(listOf(RateSource.NBU), Kursy.model(shared, emptyList()).map { it.source })
    }
    @Test fun modelSharedWins() {
        val shared = listOf(r("2027-01-10", RateSource.KOLOMYIA, 41.2, true))
        val file = listOf(r("2027-01-10", RateSource.KOLOMYIA, 41.0, true), r("2027-01-09", RateSource.NBU, 40.0))
        val m = Kursy.model(shared, file)
        assertEquals(41.2, m.first { it.source == RateSource.KOLOMYIA }.rate); assertEquals(2, m.size)
    }
    @Test fun changedIsWhatTheEditDid() {
        val before = listOf(r("2027-01-10", RateSource.NBU, 40.0))
        val after = before + r("2027-01-10", RateSource.KOLOMYIA, 41.0, true)
        assertEquals(listOf(RateSource.KOLOMYIA), Kursy.changed(before, after).map { it.source })
    }
}

class KursyQuoteTest {
    @Test fun cardCarriesBuySell() {
        val c = Kursy.cards(listOf(DayRate("2027-01-10", RateSource.IF, 45.175, buy = 45.15, sell = 45.20)), "2027-01-10", listOf(RateSource.IF)).single()
        assertEquals(45.15, c.buy); assertEquals(45.20, c.sell); assertEquals(false, c.banks)
    }
}
