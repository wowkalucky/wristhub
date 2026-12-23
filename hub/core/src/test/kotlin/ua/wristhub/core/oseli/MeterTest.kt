package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeterTest {
    private val home = Home("h", "Тестова", Kind.FLAT, listOf(Residents("2026-01", 3), Residents("2026-06", 2)))
    private val gas = CType("g", "h", "Газ", basis = Basis.METERED, unit = "м³")
    private fun ch(id: String, month: String, reading: Double? = null, qty: Double? = null, price: Long? = null, newMeter: Boolean = false, kop: Long = 0) =
        Charge(id, "g", month, kop, qty = qty, priceKop = price, reading = reading, newMeter = newMeter)
    private fun o(vararg c: Charge, types: List<CType> = listOf(gas)) = Oseli(homes = listOf(home), types = types, charges = c.toList())

    @Test fun qtyFromReadings() {
        val x = o(ch("a", "2026-10", 1200.0))
        assertEquals(150.0, OMeter.qty(OMeter.previous(x, "g", "2026-11"), 1350.0))
    }

    @Test fun backfillUsesEarlierReading() {
        val x = o(ch("a", "2026-11", 1350.0))
        assertNull(OMeter.previous(x, "g", "2026-09"))
        assertNull(OMeter.qty(OMeter.previous(x, "g", "2026-09"), 1100.0))
    }

    @Test fun previousSkipsSelfAndChargesWithoutReading() {
        val x = o(ch("a", "2026-09", 1000.0), ch("b", "2026-10", null, qty = 5.0), ch("c", "2026-11", 1300.0))
        assertEquals("a", OMeter.previous(x, "g", "2026-11", self = "c")!!.id)
    }

    @Test fun newMeterResetsBase() {
        val x = o(ch("a", "2026-10", 99000.0), ch("b", "2026-11", 12.0, newMeter = true))
        assertEquals(28.0, OMeter.qty(OMeter.previous(x, "g", "2026-12"), 40.0))
    }

    @Test fun lowerReadingWarnsAndNoNegative() {
        val prev = ch("a", "2026-10", 1350.0)
        assertNull(OMeter.qty(prev, 1300.0))
        assertTrue(OMeter.warn(prev, 1300.0)!!.contains("менший"))
        assertNull(OMeter.warn(prev, 1400.0))
    }

    @Test fun nightReading() {
        val prev = Charge("a", "g", "2026-10", 0, reading = 100.0, readingNight = 50.0)
        assertEquals(20.0, OMeter.qty(prev, 70.0, night = true))
    }

    @Test fun twoZones() {
        assertEquals(43200L + 10800L, OSum.kop(100.0, 432, 50.0, 216))
        assertEquals(43200L, OSum.kop(100.0, 432, null, null))
        assertNull(OSum.kop(null, 432, 50.0, 216))
    }

    @Test fun peopleAtMonth() {
        assertEquals(3, OPeople.at(home, "2026-05")); assertEquals(2, OPeople.at(home, "2026-06"))
        assertEquals(1, OPeople.at(home.copy(residents = emptyList()), "2026-06"))
        assertEquals(1, OPeople.at(home, "2025-12"))
    }

    @Test fun prefillFixedRepeatsLast() {
        val net = CType("n", "h", "Інтернет")
        val x = Oseli(homes = listOf(home), types = listOf(net), charges = listOf(Charge("a", "n", "2026-09", 300_00), Charge("b", "n", "2026-10", 350_00)))
        assertEquals(350_00L, OPrefill.of(x, net, "2026-11", null).kop)
    }

    @Test fun prefillPerPerson() {
        val trash = CType("s", "h", "Сміття", basis = Basis.PER_PERSON, rateKop = 4500)
        assertEquals(13500L, OPrefill.of(Oseli(homes = listOf(home), types = listOf(trash)), trash, "2026-05", null).kop)
    }

    @Test fun prefillSewerQtyFromWater() {
        val w = CType("w", "h", "Вода", basis = Basis.METERED, unit = "м³")
        val s = CType("s", "h", "Каналізація", basis = Basis.METERED, unit = "м³", sameQtyAs = "w")
        val x = Oseli(homes = listOf(home), types = listOf(w, s), charges = listOf(Charge("a", "w", "2026-11", 0, qty = 7.0)))
        assertEquals(7.0, OPrefill.of(x, s, "2026-11", null).qty)
    }

    @Test fun prefillTariffWins() {
        val x = o(ch("a", "2026-10", 1000.0, qty = 10.0, price = 400))
        assertEquals(432L, OPrefill.of(x, gas, "2026-11", 432L to null).priceKop)
        assertEquals(400L, OPrefill.of(x, gas, "2026-11", null).priceKop)
    }
}
