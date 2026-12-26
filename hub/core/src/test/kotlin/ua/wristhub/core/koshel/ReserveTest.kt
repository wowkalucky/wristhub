package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReserveTest {
    private var n = 0
    private fun e(month: String, kop: Long, group: String, source: String = "mono", capital: Boolean = false) =
        Entry("e${n++}", month, "$month-05", kop, "$group.all", group, source, capital, false, "Тест")
    private val win = listOf("2026-10", "2026-11")
    private val entries = listOf(
        e("2026-10", -20_000_00, "home"), e("2026-10", -6_000_00, "fun"), e("2026-10", 50_000_00, "income"),
        e("2026-11", -20_000_00, "home"), e("2026-11", -4_000_00, "hobby"), e("2026-11", 40_000_00, "income"),
        e("2026-11", -100_000_00, "home", capital = true))

    @Test fun defaultsWhenUnsetOwnerSetWins() {
        assertEquals(KReserve.DEFAULT_CUTTABLE, KReserve.cuttable(KSettings()))
        assertEquals(setOf("fun"), KReserve.cuttable(KSettings(cuttable = setOf("fun"))))
    }
    @Test fun basicLeavesCuttableOut() = assertEquals(20_000_00L, KReserve.basicAvg(entries, win, KReserve.DEFAULT_CUTTABLE))
    @Test fun cutsBiggestFirst() = assertEquals(listOf("fun" to 3_000_00L, "hobby" to 2_000_00L), KReserve.cuts(entries, win, KReserve.DEFAULT_CUTTABLE))
    @Test fun monthsLiquidOverMonthly() = assertEquals(3.0, KReserve.months(300_000_00, 100_000_00))
    @Test fun monthsNullWithoutReserve() { assertNull(KReserve.months(0, 100)); assertNull(KReserve.months(-5, 100)); assertNull(KReserve.months(100, 0)) }
    @Test fun burnRatioPerMonth() {
        val b = KBurn.monthly(entries, win)
        assertEquals(listOf(0.52, 0.6), b.map { it.ratio }) // 26 000/50 000, 24 000/40 000; capital is not consumption
        assertEquals(24_000_00L, b[0].savedKop)
    }
    @Test fun burnNullWithoutIncomeOrSpending() {
        val b = KBurn.monthly(listOf(e("2026-10", -1_000_00, "home"), e("2026-11", 5_000_00, "income")), win)
        assertNull(b[0].ratio); assertNull(b[1].ratio)
    }
    @Test fun overTheWindow() {
        val o = KBurn.over(entries, win)!!
        assertEquals(90_000_00L, o.incomeKop); assertEquals(50_000_00L, o.spentKop); assertEquals(50.0 / 90.0, o.ratio!!, 1e-9)
    }
}
