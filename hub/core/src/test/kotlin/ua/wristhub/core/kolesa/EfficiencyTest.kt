package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EfficiencyTest {
    private val car = Vehicle("v", "Тест-авто", Kind.EV)
    private fun k(readings: List<Pair<String, Long>>, vararg recs: Rec) = Kolesa(vehicles = listOf(car),
        readings = readings.mapIndexed { i, (d, km) -> Reading("r$i", "v", d, km) }, records = recs.toList())
    private val two = listOf("2025-01-01" to 10_000L, "2025-03-01" to 15_900L)

    @Test fun rollingSkipsUnknownKmMonths() {
        val r = KEfficiency.rolling(k(two, Rec("a", "v", "2025-01-10", 1_000_00, catId = "service"), Rec("b", "v", "2025-04-10", 10_000_00, catId = "service")), "v", "2025-06-10")
        assertEquals(1_000_00L / 5_900, r.last().cleanKop); assertEquals(3, r.last().months)
    }
    @Test fun rollingNullBelowMinKm() {
        val r = KEfficiency.rolling(k(listOf("2025-01-01" to 10_000L, "2025-01-20" to 10_300L), Rec("a", "v", "2025-01-10", 1_000_00, catId = "service")), "v", "2025-01-25")
        assertNull(r.last().cleanKop); assertNull(r.last().fullKop)
    }
    @Test fun rollingCountsWindowMonths() =
        assertEquals(4, KEfficiency.rolling(k(listOf("2025-01-01" to 10_000L, "2025-04-01" to 13_000L)), "v", "2025-04-01").last().months)
    @Test fun rollingCleanLeavesOwnershipOut() {
        val r = KEfficiency.rolling(k(two, Rec("a", "v", "2025-01-10", 1_000_00, catId = "service"), Rec("c", "v", "2025-02-10", 5_900_00, catId = "credit")), "v", "2025-03-01").last()
        assertEquals(1_000_00L / 5_900, r.cleanKop); assertEquals(6_900_00L / 5_900, r.fullKop)
    }
    @Test fun per100MonthlyFromConsecutiveCharges() {
        val p = KEfficiency.per100Monthly(k(emptyList(), Rec("a", "v", "2025-02-01", 500_00, catId = "charge", km = 10_000, qty = 60.0),
            Rec("b", "v", "2025-02-15", 700_00, catId = "charge", km = 10_500, qty = 85.0)), "v", "2025-02-20")
        assertEquals(17.0, p.single { it.month == "2025-02" }.kwh); assertNull(p.single { it.month == "2025-02" }.liters)
    }

    @Test fun rollingInUsdUsesRecordRates() {
        val k = k(two, Rec("a", "v", "2025-01-10", 1_000_00, usdCents = 25_00, catId = "service")).copy()
        assertEquals(25.0 / 5_900, KEfficiency.rolling(k, "v", "2025-03-01").last().cleanUsd!!, 1e-9)
    }
}
