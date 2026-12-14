package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals

class RunningTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"))
    private fun closed(m: String, k1: Long, k2: Long, vararg adj: Adjustment) =
        MonthSheet(m, 1, 1000.0, emptyMap(), closed = true, kop = mapOf("b1" to k1, "b2" to k2), adjustments = adj.toList())
    private val ledger = Ledger(boxes, months = listOf(
        closed("2026-10", 10000, 5000),
        closed("2026-11", 8000, 2000, Adjustment("b1", 300, "2026-10", "пізно")),
    ), payments = listOf(Payment("b1", "2026-11-05", 10000), Payment("b1", "2026-12-02", 4000)))

    @Test fun runningTotalsAddChargesWithCorrectionsAndPaymentsMonthByMonth() {
        val r = Boxes.running(ledger, "b1", listOf("2026-10", "2026-11", "2026-12"))
        assertEquals(listOf(10000L, 18300L, 18300L), r.map { it.chargedKop })
        assertEquals(listOf(0L, 10000L, 14000L), r.map { it.paidKop })
    }

    @Test fun windowStartsFromTheHistoryBeforeIt() {
        val r = Boxes.running(ledger, "b1", listOf("2026-11"))
        assertEquals(18300L, r.single().chargedKop) // October is carried in
    }

    @Test fun openMonthPreviewCountsAsCharged() {
        val preview = MonthSheet("2026-12", 1, 1000.0, emptyMap(), kop = mapOf("b1" to 700L, "b2" to 50L))
        val r = Boxes.running(ledger, "b1", listOf("2026-11", "2026-12"), preview)
        assertEquals(listOf(18300L, 19000L), r.map { it.chargedKop })
    }
}
