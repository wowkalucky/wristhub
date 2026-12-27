package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals

class PaymentsTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"))
    private fun closed(m: String, k1: Long, k2: Long, vararg adj: Adjustment) =
        MonthSheet(m, 1, 1000.0, emptyMap(), closed = true, kop = mapOf("b1" to k1, "b2" to k2), adjustments = adj.toList())
    private val ledger = Ledger(boxes, months = listOf(
        closed("2026-10", 10000, 5000),
        closed("2026-11", 8000, 2000, Adjustment("b1", 300, "2026-10", "пізно")),
        MonthSheet("2026-12", 5, 1000.0, mapOf("b1" to 120)), // open: not charged yet
    ), payments = listOf(
        Payment("b1", "2026-11-05", 10000), Payment("b1", "2026-12-02", 4000), Payment("b2", "2027-01-10", 7000),
    ))

    @Test fun paidInMonthCountsPaymentsDatedInIt() {
        assertEquals(10000L, Boxes.paidIn(ledger, "b1", "2026-11"))
        assertEquals(4000L, Boxes.paidIn(ledger, "b1", "2026-12"))
        assertEquals(0L, Boxes.paidIn(ledger, "b2", "2026-12"))
    }

    @Test fun balanceIsChargesWithCorrectionsMinusPaymentsUpToMonthEnd() {
        // b1 by end of Nov: 10000 + 8000 + 300 charged, 10000 paid → owes 8300
        assertEquals(8300L, Boxes.balance(ledger, "b1", "2026-11"))
        assertEquals(4300L, Boxes.balance(ledger, "b1", "2026-12")) // the open month adds nothing
        assertEquals(7000L, Boxes.balance(ledger, "b2", "2026-12"))
        assertEquals(0L, Boxes.balance(ledger, "b2", "2027-01"))
    }

    @Test fun yearlyCarriesPaidAndBalance() {
        val y = Boxes.yearly(ledger, 2026)
        val r1 = y.rows.single { it.box.id == "b1" }
        assertEquals(14000L, r1.paidKop); assertEquals(4300L, r1.balanceKop)
    }

    @Test fun setPaymentEditsAndRemovesTheOneAtItsPlaceAmongTwins() {
        val twin = Payment("b2", "2026-12-20", 1500, "готівка")
        val l = Boxes.addPayment(Boxes.addPayment(ledger, twin), twin.copy(note = "переказ"))
        val l2 = Boxes.addPayment(l, twin) // two identical payments on one day
        val at = l2.payments.withIndex().filter { it.value == twin }.map { it.index }
        assertEquals(2, at.size)
        val edited = Boxes.setPayment(l2, at[1], twin.copy(kop = 2000))
        assertEquals(listOf(1500L, 1500L, 2000L), edited.payments.filter { it.boxId == "b2" && it.date == "2026-12-20" }.map { it.kop }.sorted())
        val removed = Boxes.setPayment(l2, at[1], null)
        assertEquals(2, removed.payments.count { it.boxId == "b2" && it.date == "2026-12-20" })
        assertEquals(1, removed.payments.count { it == twin })
        val added = Boxes.setPayment(ledger, null, twin)
        assertEquals(1500L, Boxes.paidIn(added, "b2", "2026-12"))
        val moved = Boxes.setPayment(added, added.payments.indexOf(twin), twin.copy(date = "2026-11-01"))
        assertEquals(listOf("2026-11-01", "2026-11-05", "2026-12-02", "2027-01-10"), moved.payments.map { it.date })
        assertEquals(ledger, Boxes.setPayment(ledger, 99, null))
    }

    @Test fun addAndRemovePayment() {
        val p = Payment("b2", "2026-12-20", 1500, "переказ")
        val l = Boxes.addPayment(ledger, p)
        assertEquals(1500L, Boxes.paidIn(l, "b2", "2026-12"))
        assertEquals(0L, Boxes.paidIn(Boxes.removePayment(l, p), "b2", "2026-12"))
    }

    @Test fun oldLedgerWithoutPaymentsDecodes() {
        val l = LedgerCodec.decode("""{"boxes":[{"id":"b1","name":"Бокс 1","startReading":1,"startMonth":"2026-01"}]}""")!!
        assertEquals(emptyList(), l.payments)
    }
}
