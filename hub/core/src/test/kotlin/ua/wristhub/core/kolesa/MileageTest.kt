package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
