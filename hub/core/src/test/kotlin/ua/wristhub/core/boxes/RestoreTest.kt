package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RestoreTest {
    // Ledger order differs from the numbers in the names: mapping goes by the number in the name.
    private val boxes = listOf(Box("x2", "Бокс 2 (мій)", 230, "2026-09"), Box("x1", "Бокс 1", 418, "2026-09"))
    private fun rm(m: String, total: Int, r1: Int, r2: Int, k1: Int, k2: Int, kt: Int, kop1: Long, kop2: Long, kopT: Long, approx: Set<String> = emptySet()) =
        RestoredMonth(m, total, 1000.0, mapOf("1" to r1, "2" to r2), mapOf("1" to k1, "2" to k2, "tech" to kt),
            mapOf("1" to kop1, "2" to kop2, "tech" to kopT), approx)
    private val file = RestoredFile(months = listOf(
        rm("2026-08", 20, 410, 220, 10, 5, 5, 10000, 5000, 5000, approx = setOf("2")),
        rm("2026-09", 15, 418, 230, 8, 2, 5, 8000, 2000, 5300), // tech carries a 3 ₴ fine on top of the bill
    ))

    @Test fun importsClosedRestoredMonthsWithTechnicalBox() {
        val r = Restore.apply(Ledger(boxes), file)
        assertEquals(2, r.added); assertEquals(0, r.skipped)
        val tech = r.ledger.boxes.single { it.technical }
        assertEquals("Технічний", tech.name)
        val aug = r.ledger.months.first { it.month == "2026-08" }
        assertTrue(aug.closed && aug.restored)
        assertEquals(mapOf("x1" to 410, "x2" to 220), aug.readings)
        assertEquals(mapOf("x1" to 10, "x2" to 5, tech.id to 5), aug.kwh)
        assertEquals(mapOf("x1" to 10000L, "x2" to 5000L, tech.id to 5000L), aug.kop)
        assertEquals(setOf("x2"), aug.approx); assertEquals(emptySet(), aug.estimated)
        assertEquals(listOf("2026-08", "2026-09"), r.ledger.months.map { it.month })
    }

    @Test fun liveMonthsWinAndReimportReplacesRestoredOnes() {
        val live = MonthSheet("2026-09", 15, 1000.0, mapOf("x1" to 418, "x2" to 231), closed = true, kop = mapOf("x1" to 1L))
        val r1 = Restore.apply(Ledger(boxes, months = listOf(live)), file)
        assertEquals(1, r1.added); assertEquals(1, r1.skipped)
        assertEquals(live, r1.ledger.months.first { it.month == "2026-09" })
        val fixed = file.copy(months = listOf(file.months[0].copy(kop = mapOf("1" to 9000L, "2" to 6000L, "tech" to 5000L))))
        val r2 = Restore.apply(r1.ledger, fixed)
        assertEquals(1, r2.added)
        assertEquals(9000L, r2.ledger.months.first { it.month == "2026-08" }.kop["x1"])
        assertEquals(1, r2.ledger.boxes.count { it.technical }) // tech box added once
    }

    @Test fun technicalBoxTakesNoPartInLiveMonthsAndRestoredReadingsAreTheBaseline() {
        var l = Restore.apply(Ledger(boxes), file).ledger
        assertEquals(listOf("x2", "x1"), Boxes.active(l, "2026-10").map { it.id })
        assertEquals("2026-09" to 418, Boxes.lastReading(l, "x1", "2026-10"))
        l = Boxes.close(l.copy(months = l.months + MonthSheet("2026-10", 12, 1000.0, mapOf("x1" to 423, "x2" to 236))), "2026-10")
        val oct = l.months.last()
        assertEquals(setOf("x1", "x2"), oct.kop.keys)
        assertEquals(12, oct.kwh.values.sum())
    }

    @Test fun yearlyHasTechnicalRowAndApproxCells() {
        val y = Boxes.yearly(Restore.apply(Ledger(boxes), file).ledger, 2026)
        val techRow = y.rows.single { it.box.technical }
        assertEquals(10300L, techRow.chargedKop)
        assertEquals(listOf(true, false), y.rows.single { it.box.id == "x2" }.approx)
        assertTrue(Boxes.yearly(Restore.apply(Ledger(boxes), file).ledger, 2027).rows.none { it.box.technical })
    }

    @Test fun rejectsUnknownBoxNumbersAndNegativeCharges() {
        assertFailsWith<IllegalArgumentException> { Restore.apply(Ledger(boxes), RestoredFile(months = listOf(rm("2026-08", 1, 0, 0, 0, 0, 1, 0, 0, 0).let { it.copy(kop = it.kop + ("7" to 1L)) }))) }
        assertFailsWith<IllegalArgumentException> { Restore.apply(Ledger(boxes), RestoredFile(months = listOf(rm("2026-08", 1, 0, 0, 0, 0, 1, -5, 0, 5)))) }
    }

    @Test fun parsesFile() {
        val json = """{"version":1,"months":[{"month":"2026-08","totalKwh":20,"priceKopVat":1000.0,"readings":{"1":410},"kwh":{"1":20},"kop":{"1":20000},"approx":["1"]}]}"""
        assertEquals("2026-08", Restore.parse(json).months.single().month)
    }

    @Test fun importsPaymentsAndReimportReplacesOnlyRestoredOnes() {
        val own = Payment("x1", "2026-10-05", 500, "вручну")
        val withPay = file.copy(payments = listOf(RestoredPayment("1", "2026-08-10", 7000, "таблиця"), RestoredPayment("2", "2026-09-01", 3000)))
        val r1 = Restore.apply(Ledger(boxes, payments = listOf(own)), withPay)
        assertEquals(2, r1.payments)
        assertEquals(listOf(Payment("x1", "2026-08-10", 7000, "таблиця", restored = true), Payment("x2", "2026-09-01", 3000, restored = true), own), r1.ledger.payments)
        val r2 = Restore.apply(r1.ledger, withPay.copy(payments = listOf(RestoredPayment("1", "2026-08-10", 6500))))
        assertEquals(listOf(Payment("x1", "2026-08-10", 6500, restored = true), own), r2.ledger.payments)
        assertEquals(r1.ledger.payments, Restore.apply(r1.ledger, file).ledger.payments) // a file without payments leaves them alone
    }

    @Test fun reimportKeepsSupplierBalance() {
        val once = Restore.apply(Ledger(boxes), file).ledger
        val withReceipt = Boxes.setSupplierBalance(once, "2026-08", 12345L)
        val again = Restore.apply(withReceipt, file).ledger
        assertEquals(12345L, again.months.first { it.month == "2026-08" }.supplierBalanceKop)
    }
}
