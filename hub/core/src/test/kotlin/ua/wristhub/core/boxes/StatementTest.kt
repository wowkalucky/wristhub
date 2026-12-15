package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatementTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"), Box("t", "Технічний", 0, "2026-09", technical = true))
    private val sep = MonthSheet("2026-09", 10, 1000.0, mapOf("b1" to 105, "b2" to 205), closed = true,
        kwh = mapOf("b1" to 6, "b2" to 4), kop = mapOf("b1" to 6000L, "b2" to 4000L, "t" to 900L),
        techKop = mapOf("b1" to 1000L, "b2" to 1000L), techAssign = mapOf("b1" to 900L, "t" to -900L))
    private val oct = MonthSheet("2026-10", 5, 1000.0, mapOf("b1" to 108, "b2" to 207), closed = true,
        kwh = mapOf("b1" to 3, "b2" to 2), kop = mapOf("b1" to 3000L, "b2" to 2000L), approx = setOf("b1"),
        adjustments = listOf(Adjustment("b1", 250, "2026-09", "пізно")))
    private val ledger = Ledger(boxes, months = listOf(sep, oct),
        payments = listOf(Payment("b1", "2026-10-05", 5000), Payment("b1", "2026-10-05", 1000), Payment("b1", "2026-11-02", 4000)))

    @Test fun rowsSplitTheChargeAndCarryTheBalance() {
        val r = Boxes.statement(ledger, "b1", listOf("2026-09", "2026-10"))
        val s = r[0]
        assertEquals(105, s.reading); assertEquals(6, s.kwh)
        assertEquals(5000L, s.ownKop); assertEquals(1000L, s.lossKop); assertEquals(900L, s.feesKop); assertEquals(0L, s.adjustKop)
        assertEquals(6900L, s.chargedKop); assertEquals(0L, s.paidKop); assertEquals(6900L, s.balanceKop)
        val o = r[1]
        assertEquals(250L, o.adjustKop); assertEquals(3250L, o.chargedKop); assertEquals(6000L, o.paidKop)
        assertEquals(6900L + 3250L - 6000L, o.balanceKop)
        assertTrue(o.approx)
        r.forEach { assertEquals(it.chargedKop, it.ownKop + it.lossKop + it.feesKop + it.adjustKop) }
    }

    @Test fun windowCarriesBalanceFromBeforeIt() {
        assertEquals(4150L, Boxes.statement(ledger, "b1", listOf("2026-10")).single().balanceKop)
    }

    @Test fun openMonthPreviewIsAForecastAndPaymentOnlyMonthsShow() {
        val nov = MonthSheet("2026-11", 2, 1000.0, mapOf("b1" to 109), kwh = mapOf("b1" to 1), kop = mapOf("b1" to 1000L))
        val r = Boxes.statement(ledger, "b1", listOf("2026-11"), preview = nov).single()
        assertTrue(r.forecast); assertEquals(1000L, r.chargedKop); assertEquals(4000L, r.paidKop)
        val bare = Boxes.statement(ledger, "b1", listOf("2026-11")).single()
        assertEquals(0L, bare.chargedKop); assertEquals(4000L, bare.paidKop); assertEquals(null, bare.reading)
    }

    @Test fun paymentDaysSumTheSameDay() {
        assertEquals(mapOf("2026-10-05" to 6000L, "2026-11-02" to 4000L), Boxes.paymentDays(ledger, "b1"))
        assertEquals(emptyMap(), Boxes.paymentDays(ledger, "b2"))
    }
}
