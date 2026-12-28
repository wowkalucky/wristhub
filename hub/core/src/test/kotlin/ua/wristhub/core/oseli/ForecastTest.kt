package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ForecastTest {
    private val home = Home("h", "Тестова", Kind.FLAT, residents = listOf(Residents("2026-01", 3)))
    private var n = 0
    private fun fact(t: String, m: String, uah: Long) = Charge("f${n++}", t, m, uah * 100, date = "$m-20")
    private fun old(t: String, m: String, uah: Long) = Charge("c${n++}", t, m, uah * 100)
    private fun o(types: List<CType>, vararg cs: Charge) = Oseli(homes = listOf(home), types = types, charges = cs.toList())
    private fun months(from: String, k: Int) = (0 until k).map { java.time.YearMonth.parse(from).plusMonths(it.toLong()).toString() }
    private fun next(o: Oseli, from: String = "2026-11", k: Int = 3) = OForecast.next(o, "h", from, k)

    @Test fun planIsTheRateEveryMonth() {
        val e = next(o(listOf(CType("r", "h", "Оренда", rateKop = 12_000_00))))
        assertEquals(listOf("2026-12", "2027-01", "2027-02"), e.map { it.month }); assertTrue(e.all { it.kop == 12_000_00L && it.why == "заплановано" })
    }

    @Test fun planYearlyOnlyInItsMonth() {
        val e = next(o(listOf(CType("t", "h", "Податок", rateKop = 1_500_00, yearMonth = 1, expect = Expect.PLAN))))
        assertEquals(listOf("2027-01" to 1_500_00L), e.map { it.month to it.kop })
    }

    @Test fun planPerPersonTimesResidents() {
        val e = next(o(listOf(CType("s", "h", "Сміття", basis = Basis.PER_PERSON, rateKop = 50_00, expect = Expect.PLAN))), k = 1)
        assertEquals(150_00L, e.single().kop)
    }

    @Test fun extrapolateAverageOfLastThreeMonths() {
        val g = CType("g", "h", "Газ")
        val e = next(o(listOf(g), fact("g", "2026-08", 100), fact("g", "2026-09", 200), fact("g", "2026-10", 300), old("g", "2026-01", 9999)), k = 1)
        assertEquals(200_00L, e.single().kop); assertEquals("середнє 3 міс", e.single().why)
    }

    @Test fun extrapolateSameMonthLastYearWithAYearOfHistory() {
        val g = CType("g", "h", "Газ")
        val cs = months("2025-11", 13).mapIndexed { i, m -> fact("g", m, if (m == "2025-12") 2_000 else 100L + i) }
        val e = next(o(listOf(g), *cs.toTypedArray()), k = 1)
        assertEquals("2026-12" to 2_000_00L, e.single().month to e.single().kop); assertEquals("як рік тому", e.single().why)
    }

    @Test fun extrapolateYearlyAsLastYear() {
        val t = CType("t", "h", "Земля", yearMonth = 1, expect = Expect.EXTRAPOLATE)
        val e = next(o(listOf(t), fact("t", "2026-01", 1_028)))
        assertEquals(listOf("2027-01" to 1_028_00L), e.map { it.month to it.kop }); assertEquals("як торік", e.single().why)
    }

    @Test fun rateWithFactsExtrapolatesByDefault() {
        val r = CType("r", "h", "Оренда", rateKop = 12_000_00)
        val e = next(o(listOf(r), fact("r", "2026-10", 13_000)), k = 1)
        assertEquals(13_000_00L, e.single().kop)
    }

    @Test fun noneAndIrregularGiveNothing() {
        assertTrue(next(o(listOf(CType("x", "h", "Ремонт", irregular = true)), fact("x", "2026-10", 500))).isEmpty())
        assertTrue(next(o(listOf(CType("g", "h", "Газ", expect = Expect.NONE)), fact("g", "2026-10", 500))).isEmpty())
        assertTrue(next(o(listOf(CType("g", "h", "Газ")))).isEmpty())
    }

    @Test fun incomeIsNegative() {
        val e = next(o(listOf(CType("i", "h", "Оренда (дохід)", sign = Sign.INCOME, rateKop = 8_000_00))), k = 1)
        assertEquals(-8_000_00L, e.single().kop)
    }

    @Test fun oldPlaceholderRateDoesNotWinOverHistory() {
        val r = CType("r", "h", "Оренда", rateKop = 1_00)
        val e = next(o(listOf(r), old("r", "2026-10", 13_000)), k = 1)
        assertEquals(13_000_00L, e.single().kop)
    }
}
