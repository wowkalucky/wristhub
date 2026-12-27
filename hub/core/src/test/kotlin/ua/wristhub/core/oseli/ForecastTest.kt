package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ForecastTest {
    private val home = Home("h", "Тестова", Kind.FLAT, listOf(Residents("2026-01", 3), Residents("2027-01", 2)))
    private var n = 0
    private fun c(t: String, m: String, uah: Long, qty: Double? = null, price: Long? = null) = Charge("c${n++}", t, m, uah * 100, qty = qty, priceKop = price)
    private fun o(types: List<CType>, vararg cs: Charge) = Oseli(homes = listOf(home), types = types, charges = cs.toList())
    private val noPrice: (CType, String) -> Pair<Long, Long?>? = { _, _ -> null }

    @Test fun fixedRepeatsLast() {
        val net = CType("n", "h", "Інтернет")
        val e = OForecast.next(o(listOf(net), c("n", "2026-10", 300), c("n", "2026-11", 350)), "h", "2026-11", 3, noPrice)
        assertEquals(listOf("2026-12", "2027-01", "2027-02"), e.map { it.month })
        assertTrue(e.all { it.kop == 350_00L })
    }

    @Test fun perPersonFollowsResidents() {
        val t = CType("s", "h", "Сміття", basis = Basis.PER_PERSON, rateKop = 4500)
        val e = OForecast.next(o(listOf(t), c("s", "2026-11", 135)), "h", "2026-11", 3, noPrice)
        assertEquals(listOf(13500L, 9000L, 9000L), e.map { it.kop })
    }

    @Test fun meteredYearAgo() {
        val g = CType("g", "h", "Газ", basis = Basis.METERED, unit = "м³")
        val cs = (0 until 13).map { java.time.YearMonth.of(2025, 11).plusMonths(it.toLong()).toString() }.map { c("g", it, 100, 10.0, 1000) } +
            c("g", "2025-12", 0, 110.0, 1000)
        val e = OForecast.next(o(listOf(g), *cs.toTypedArray()), "h", "2026-11", 1) { _, _ -> 1000L to null }
        assertEquals(120_00L * 10, e.single().kop)
        assertTrue(e.single().why.contains("рік тому"))
    }

    @Test fun meteredShortHistory() {
        val g = CType("g", "h", "Газ", basis = Basis.METERED, unit = "м³")
        val e = OForecast.next(o(listOf(g), c("g", "2026-09", 0, 80.0, 900), c("g", "2026-10", 0, 90.0, 900), c("g", "2026-11", 0, 100.0, 1000)), "h", "2026-11", 1, noPrice)
        assertEquals(90 * 1000L, e.single().kop)
    }

    @Test fun irregularYearAverage() {
        val r = CType("r", "h", "Ремонт техніки", irregular = true)
        val e = OForecast.next(o(listOf(r), c("r", "2026-03", 1200), c("r", "2026-11", 600)), "h", "2026-11", 1, noPrice)
        assertEquals(150_00L, e.single().kop)
    }

    @Test fun hiddenAndEmptySkipped() {
        val a = CType("a", "h", "А", hidden = true); val b = CType("b", "h", "Б")
        assertEquals(emptyList(), OForecast.next(o(listOf(a, b), c("a", "2026-11", 1)), "h", "2026-11", 1, noPrice))
    }

    @Test fun incomeIncludedWithSign() {
        val i = CType("i", "h", "Оренда (дохід)", sign = Sign.INCOME)
        assertEquals(-8000_00L, OForecast.next(o(listOf(i), c("i", "2026-11", 8000)), "h", "2026-11", 1, noPrice).single().kop)
    }

    @Test fun twoZonesIncludeNight() {
        val e = CType("e", "h", "Світло", basis = Basis.METERED, unit = "кВт·год", zones = 2)
        val cs = listOf(Charge("a", "e", "2026-09", 0, qty = 100.0, priceKop = 432, qtyNight = 50.0, priceNightKop = 216),
            Charge("b", "e", "2026-10", 0, qty = 100.0, priceKop = 432, qtyNight = 50.0, priceNightKop = 216),
            Charge("c", "e", "2026-11", 0, qty = 100.0, priceKop = 432, qtyNight = 50.0, priceNightKop = 216))
        val x = Oseli(homes = listOf(home), types = listOf(e), charges = cs)
        assertEquals(100 * 432L + 50 * 216L, OForecast.next(x, "h", "2026-11", 1, noPrice).single().kop)
    }

    @Test fun yearlyOnceInItsMonthAtLastYearsSum() {
        val tax = CType("t", "h", "Податок на нерухомість", yearMonth = 6)
        val e = OForecast.next(o(listOf(tax), c("t", "2026-06", 1028)), "h", "2026-11", 12, noPrice)
        assertEquals(listOf("2027-06"), e.map { it.month }, "one sum, in June only")
        assertEquals(1028_00L, e.single().kop)
        assertEquals("як торік", e.single().why)
    }

    @Test fun yearlyWithoutChargesUsesItsRate() {
        val land = CType("l", "h", "Плата за землю", rateKop = 2883_00, yearMonth = 6)
        assertEquals(listOf("2027-06" to 2883_00L), OForecast.next(o(listOf(land)), "h", "2026-12", 6, noPrice).map { it.month to it.kop })
    }

    @Test fun fixedWithOnlyARateIsExpectedMonthly() {
        val rent = CType("r", "h", "Оренда", rateKop = 6000_00, payDay = 12)
        assertEquals(listOf(6000_00L, 6000_00L), OForecast.next(o(listOf(rent)), "h", "2026-12", 2, noPrice).map { it.kop })
    }

    @Test fun irregularWithOnlyARateIsNotMonthly() {
        val t = CType("x", "h", "Ремонт", rateKop = 5000_00, irregular = true)
        assertEquals(emptyList(), OForecast.next(o(listOf(t)), "h", "2026-12", 3, noPrice))
    }
}
