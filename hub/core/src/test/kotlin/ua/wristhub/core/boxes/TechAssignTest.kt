package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals

class TechAssignTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"), Box("b3", "Бокс 3", 300, "2026-09"),
        Box("t", "Технічний", 0, "2026-09", technical = true))
    private val dec = MonthSheet("2026-10", 1, 1000.0, emptyMap(), closed = true, kop = mapOf("b1" to 1000L, "b2" to 500L, "b3" to 0L, "t" to 10001L))
    private val ledger = Ledger(boxes, months = listOf(dec), payments = listOf(Payment("b1", "2026-10-20", 5000)))

    @Test fun nothingFallsOnBoxesUntilAssigned() {
        assertEquals(1000L, Boxes.charge(dec, "b1"))
        assertEquals(10001L, Boxes.charge(dec, "t"))
        assertEquals(-4000L, Boxes.balance(ledger, "b1", "2026-10"))
    }

    @Test fun assignedTechnicalChargeIsSplitEquallyAndLeavesTheTechnicalBox() {
        val l = Boxes.assignTech(ledger, "2026-10", setOf("b1", "b3"))
        val m = l.months.single()
        assertEquals(mapOf("b1" to 5001L, "b3" to 5000L, "t" to -10001L), m.techAssign)
        assertEquals(6001L, Boxes.charge(m, "b1")); assertEquals(5000L, Boxes.charge(m, "b3")); assertEquals(0L, Boxes.charge(m, "t"))
        assertEquals(1000L + 500L + 10001L, l.boxes.sumOf { Boxes.charge(m, it.id) }) // the garage total stays the bill
        assertEquals(1001L, Boxes.balance(l, "b1", "2026-10"))
        assertEquals(listOf(6001L), Boxes.running(l, "b1", listOf("2026-10")).map { it.chargedKop })
        assertEquals(6001L, Boxes.yearly(l, 2026).rows.single { it.box.id == "b1" }.chargedKop)
        assertEquals(dec, Boxes.assignTech(l, "2026-10", emptySet()).months.single().copy(techAssign = emptyMap()))
        assertEquals(emptyMap(), Boxes.assignTech(l, "2026-10", emptySet()).months.single().techAssign)
    }

    @Test fun reimportKeepsTheAssignment() {
        val l = Restore.apply(Ledger(boxes.filter { !it.technical }), RestoredFile(months = listOf(
            RestoredMonth("2026-10", 1, 1000.0, kwh = mapOf("1" to 1), kop = mapOf("1" to 1000L, "2" to 0L, "3" to 0L, "tech" to 300L))))).ledger
        val a = Boxes.assignTech(l, "2026-10", setOf("b2"))
        val again = Restore.apply(a, RestoredFile(months = listOf(
            RestoredMonth("2026-10", 1, 1000.0, kwh = mapOf("1" to 1), kop = mapOf("1" to 1000L, "2" to 0L, "3" to 0L, "tech" to 300L))))).ledger
        assertEquals(300L, again.months.single().techAssign["b2"])
    }
}
