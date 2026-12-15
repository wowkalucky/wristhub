package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GarageTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-08"), Box("b2", "Бокс 2", 200, "2026-08"), Box("t", "Технічний", 0, "2026-08", technical = true))
    // Aug: b1 6 kWh own, b2 3 own, total 10 → 1 kWh tech. Fine 900 on b1.
    private val aug = MonthSheet("2026-08", 10, 1000.0, mapOf("b1" to 106, "b2" to 203), closed = true,
        kwh = mapOf("b1" to 6, "b2" to 4), kop = mapOf("b1" to 6000L, "b2" to 4000L, "t" to 900L),
        deltas = mapOf("b1" to 6, "b2" to 3), techKwh = mapOf("b2" to 1),
        techAssign = mapOf("b1" to 900L, "t" to -900L))
    // Sep: late-reading pair of adjustments (zero-sum).
    private val sep = MonthSheet("2026-09", 5, 1000.0, mapOf("b1" to 109, "b2" to 205), closed = true,
        kwh = mapOf("b1" to 3, "b2" to 2), kop = mapOf("b1" to 3000L, "b2" to 2000L),
        deltas = mapOf("b1" to 3, "b2" to 2),
        adjustments = listOf(Adjustment("b1", 300, "2026-08", "пізно"), Adjustment("b2", -300, "2026-08", "пізно")))
    // Oct: restored; boxes' kWh exceed the total → sub-meter error.
    private val oct = MonthSheet("2026-10", 4, 1000.0, emptyMap(), closed = true, restored = true,
        kwh = mapOf("b1" to 3, "b2" to 2), kop = mapOf("b1" to 2400L, "b2" to 1600L))
    private val ledger = Ledger(boxes, months = listOf(aug, sep, oct), payments = listOf(
        Payment("b1", "2026-07-20", 1000), // before the first sheet
        Payment("b1", "2026-09-05", 5000), Payment("b2", "2026-09-06", 2000), Payment("b2", "2026-10-01", 3000),
    ))
    private val months = listOf("2026-08", "2026-09", "2026-10")

    @Test fun chargedIsAllBoxChargesWithFeesAndAdjustments() {
        val r = Boxes.garage(ledger, months, emptyMap())
        assertEquals(10900L, r[0].chargedKop); assertEquals(10000L, r[0].billKop); assertEquals(900L, r[0].feesKop) // bill = kWh × price
        assertEquals(0L, r[1].feesKop)
        assertEquals(5000L, r[1].chargedKop) // adjustments net to zero
        assertEquals(4000L, r[2].chargedKop)
    }

    @Test fun balanceIsRunningAndMatchesSumOfBoxBalances() {
        val r = Boxes.garage(ledger, months, emptyMap())
        r.forEach { row -> assertEquals(boxes.sumOf { Boxes.balance(ledger, it.id, row.month) }, row.balanceKop, row.month) }
        assertEquals(10900L - 1000L, r[0].balanceKop)
        assertEquals(0L, r[0].paidKop)
    }

    @Test fun paymentBeforeFirstSheetCountsInFirstRow() {
        assertEquals(9900L, Boxes.garage(ledger, listOf("2026-08"), emptyMap()).single().balanceKop)
    }

    @Test fun kwhSplitAndMismatch() {
        val r = Boxes.garage(ledger, months, mapOf("2026-08" to 11, "2026-09" to 5))
        assertEquals(9, r[0].boxesKwh); assertEquals(1, r[0].techKwh); assertTrue(r[0].kwhMismatch) // cabinet 11 ≠ 10
        assertEquals(11, r[0].cabinetKwh)
        assertFalse(r[1].kwhMismatch)
        assertNull(r[2].cabinetKwh); assertEquals(5, r[2].boxesKwh); assertTrue(r[2].kwhMismatch) // boxes 5 > total 4
    }

    @Test fun deltaAndStart() {
        var l = Boxes.setSupplierBalance(ledger, "2026-08", 9900L)
        l = Boxes.setSupplierBalance(l, "2026-10", 9000L)
        val r = Boxes.garage(l, months, emptyMap())
        assertEquals(0L, r[0].deltaKop); assertFalse(r[0].deltaStarts)
        assertNull(r[1].deltaKop); assertFalse(r[1].deltaStarts)
        assertEquals(r[2].balanceKop - 9000L, r[2].deltaKop); assertTrue(r[2].deltaStarts)
        assertEquals(9000L, r[2].supplierBalanceKop)
    }

    @Test fun firstEnteredDeltaNonZeroStarts() {
        val r = Boxes.garage(Boxes.setSupplierBalance(ledger, "2026-09", 1L), months, emptyMap())
        assertTrue(r[1].deltaStarts)
    }

    @Test fun forecastRowHasNoDelta() {
        val nov = MonthSheet("2026-11", 2, 1000.0, mapOf("b1" to 110), kwh = mapOf("b1" to 1, "b2" to 1), kop = mapOf("b1" to 1000L, "b2" to 1000L),
            supplierBalanceKop = 5L)
        val r = Boxes.garage(ledger, months + "2026-11", emptyMap(), preview = nov)
        assertEquals(4, r.size); assertTrue(r.last().forecast); assertNull(r.last().deltaKop); assertEquals(2000L, r.last().chargedKop)
        assertEquals(3, Boxes.garage(ledger, months + "2026-11", emptyMap()).size) // no sheet, no preview → no row
    }

    @Test fun garageBoxesSumsWindow() {
        val g = Boxes.garageBoxes(ledger, months)
        assertEquals(listOf("b1", "b2"), g.map { it.box.id })
        val b1 = g[0]
        assertEquals(12, b1.kwh); assertEquals(6900L + 3300L + 2400L, b1.chargedKop); assertEquals(5000L, b1.paidKop)
        assertEquals(Boxes.balance(ledger, "b1", "2026-10"), b1.balanceKop)
    }

    @Test fun paymentDaysAllBoxes() {
        val d = Boxes.paymentDays(ledger)
        assertEquals(5000L, d["2026-09-05"]); assertEquals(2000L, d["2026-09-06"]); assertEquals(4, d.size)
    }

    @Test fun setAndClearSupplierBalance() {
        val l = Boxes.setSupplierBalance(ledger, "2026-09", -500L)
        assertEquals(-500L, l.months.single { it.month == "2026-09" }.supplierBalanceKop)
        assertNull(Boxes.setSupplierBalance(l, "2026-09", null).months.single { it.month == "2026-09" }.supplierBalanceKop)
    }

    @Test fun oldJsonWithoutSupplierBalanceDecodes() {
        val l = LedgerCodec.decode(LedgerCodec.encode(ledger).replace("\"supplierBalanceKop\":null,", ""))!!
        assertNull(l.months.first().supplierBalanceKop)
    }

    @Test fun reopenKeepsSupplierBalance() {
        val l = Boxes.reopen(Boxes.setSupplierBalance(ledger, "2026-10", 700L), "2026-10")
        assertEquals(700L, l.months.single { it.month == "2026-10" }.supplierBalanceKop)
    }

    @Test fun garageBalanceCountsPaymentsAfterTheLastRow() {
        val l = ledger.copy(payments = ledger.payments + Payment("b1", "2026-11-03", 700))
        // No sheet for November: the row balance stops at October, «now» must include the November payment.
        assertEquals(Boxes.garage(l, months, emptyMap()).last().balanceKop - 700L, Boxes.garageBalance(l, "2026-11"))
        assertEquals(boxes.sumOf { Boxes.balance(l, it.id, "2026-11") }, Boxes.garageBalance(l, "2026-11"))
    }

    @Test fun restoredMonthNeverShowsNegativeFees() {
        val odd = oct.copy(priceKopVat = 1100.0) // 4 kWh × 11 ₴ = 44 ₴ > 40 ₴ charged
        val r = Boxes.garage(ledger.copy(months = listOf(aug, sep, odd)), months, emptyMap()).last()
        assertEquals(0L, r.feesKop); assertEquals(4000L, r.billKop)
    }
}
