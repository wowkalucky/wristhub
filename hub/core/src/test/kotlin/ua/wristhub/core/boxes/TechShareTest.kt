package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals

class TechShareTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"), Box("b3", "Бокс 3", 300, "2026-09"))
    private fun sheet(m: String, total: Int, vararg r: Pair<String, Int?>) = MonthSheet(m, total, 1000.0, mapOf(*r))

    @Test fun closingMarksEachBoxShareOfTheMeterDifference() {
        val s = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to 210, "b3" to 305))), "2026-10").months.single()
        // deltas 10, 10, 5; difference 5 → 2, 2, 1 (equal, largest remainder)
        assertEquals(mapOf("b1" to 2, "b2" to 2, "b3" to 1), s.techKwh)
        assertEquals(mapOf("b1" to 2000L, "b2" to 2000L, "b3" to 1000L), s.techKop)
    }

    @Test fun noTechnicalShareWhenSomeoneDidNotReport() {
        val s = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to 305))), "2026-10").months.single()
        assertEquals(emptyMap(), s.techKwh); assertEquals(emptyMap(), s.techKop)
    }

    @Test fun restoredMonthsCarryTheirTechnicalShare() {
        val f = RestoredFile(months = listOf(RestoredMonth("2026-08", 20, 1000.0, mapOf("1" to 410), mapOf("1" to 12, "2" to 8),
            mapOf("1" to 12000L, "2" to 8000L, "tech" to 300L), techKwh = mapOf("1" to 2, "2" to 2), techKop = mapOf("1" to 2000L, "2" to 2000L))))
        val l = Restore.apply(Ledger(listOf(Box("x1", "Бокс 1", 0, "2026-01"), Box("x2", "Бокс 2", 0, "2026-01"))), f).ledger
        val m = l.months.single()
        assertEquals(mapOf("x1" to 2000L, "x2" to 2000L), m.techKop)
        assertEquals(mapOf("x1" to 2, "x2" to 2), m.techKwh)
        assertEquals(4000L, Boxes.yearly(l, 2026).rows.filter { !it.box.technical }.sumOf { it.techKop })
    }

    @Test fun openMonthShowsExpectedLossesWhenSomeoneIsMissing() {
        // 0.1 kWh/day × 31 days ≈ 3 kWh of losses; remainder 30 − 15 = 15 → 1 each, the other 12 to b2
        val l = Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to 305)), lossKwhPerDay = 0.1)
        val s = Boxes.close(l, "2026-10").months.single()
        assertEquals(mapOf("b1" to 1, "b2" to 1, "b3" to 1), s.techKwh)
        assertEquals(mapOf("b1" to 11, "b2" to 13, "b3" to 6), s.kwh)
    }

    @Test fun importSetsTheLossRate() {
        val l = Restore.apply(Ledger(boxes), RestoredFile(months = emptyList(), lossKwhPerDay = 0.169)).ledger
        assertEquals(0.169, l.lossKwhPerDay)
    }
}
