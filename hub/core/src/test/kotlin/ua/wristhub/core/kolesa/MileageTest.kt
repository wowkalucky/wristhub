package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MileageTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL)
    private fun k(vararg pts: Pair<String, Long>, v: Vehicle = car) =
        Kolesa(vehicles = listOf(v), readings = pts.mapIndexed { i, (d, km) -> Reading("m$i", v.id, d, km) })

    @Test fun speedFromLast90Days() = assertEquals(60.0, Mileage.speed(k("2027-01-01" to 10_000, "2027-03-01" to 13_540), "v", "2027-03-10"))
    @Test fun speedNeeds14Days() = assertNull(Mileage.speed(k("2027-03-01" to 10_000, "2027-03-10" to 10_500), "v", "2027-03-10"))
    @Test fun speedIgnoresBackwardsReading() =
        assertEquals(60.0, Mileage.speed(k("2027-01-01" to 10_000, "2027-02-01" to 1_200, "2027-03-01" to 13_540), "v", "2027-03-10"))
    @Test fun speedFallsBackToPurchase() {
        val v = car.copy(boughtOn = "2026-01-01", buyKm = 0)
        assertEquals(10.0, Mileage.speed(k("2026-11-07" to 3_100, v = v), "v", "2026-12-01")) // 310 days from purchase
    }
    @Test fun noSpeedWithoutPurchaseKm() = assertNull(Mileage.speed(k("2026-11-07" to 3_100, v = car.copy(boughtOn = "2026-01-01")), "v", "2026-12-01"))
    @Test fun recordsCountAsPoints() {
        val kk = Kolesa(vehicles = listOf(car), records = listOf(Rec("r1", "v", "2027-01-01", 100_00, catId = "fuel", km = 10_000),
            Rec("r2", "v", "2027-03-01", 100_00, catId = "fuel", km = 13_540)))
        assertEquals(60.0, Mileage.speed(kk, "v", "2027-03-10"))
    }
    @Test fun atInterpolatesForward() = assertEquals(14_080L, Mileage.at(k("2027-01-01" to 10_000, "2027-03-01" to 13_540), "v", "2027-03-10", "2027-03-10"))
    @Test fun atPastIsNearestEarlier() = assertEquals(10_000L, Mileage.at(k("2027-01-01" to 10_000, "2027-03-01" to 13_540), "v", "2027-02-01", "2027-03-10"))
    @Test fun atWithoutPointsIsNull() = assertNull(Mileage.at(k(), "v", "2027-03-10", "2027-03-10"))

    private fun mk(vararg p: Pair<String, Long>) = Kolesa(vehicles = listOf(Vehicle("m", "Тест-авто", Kind.EV)),
        readings = p.mapIndexed { i, (d, km) -> Reading("r$i", "m", d, km) })

    @Test fun monthlyInterpolatesBetweenPoints() {
        val ms = Mileage.monthly(mk("2025-01-01" to 10_000, "2025-03-01" to 15_900), "m", "2025-03-01")
        assertEquals(listOf("2025-01", "2025-02", "2025-03"), ms.map { it.month })
        assertEquals(3_100L, ms[0].km); assertEquals(2_800L, ms[1].km); assertEquals(5_900L, ms[0].km!! + ms[1].km!!)
    }
    @Test fun monthlyNullAfterLastWithoutSpeed() {
        val ms = Mileage.monthly(mk("2025-01-01" to 10_000, "2025-03-01" to 15_900), "m", "2025-06-10")
        assertEquals(listOf(null, null, null), ms.filter { it.month >= "2025-04" }.map { it.km })
    }
    @Test fun monthlyCurrentMonthExtrapolatedNotExact() {
        val cur = Mileage.monthly(mk("2025-05-01" to 10_000, "2025-05-31" to 13_000), "m", "2025-06-10").last()
        assertEquals("2025-06", cur.month); assertEquals(900L, cur.km); assertFalse(cur.exact)
    }
    @Test fun monthlyWithOnePointNeverThrows() {
        val ms = Mileage.monthly(mk("2025-05-10" to 10_000), "m", "2025-05-20")
        assertEquals(0L, ms.single().km)
        assertTrue(Mileage.monthly(mk(), "m", "2025-05-20").isEmpty())
    }
    @Test fun perDayUsesDaysInMonth() {
        val feb = Mileage.monthly(mk("2025-01-01" to 10_000, "2025-03-01" to 15_900), "m", "2025-03-01")[1]
        assertEquals(100.0, feb.perDay); assertTrue(feb.exact)
    }
}
