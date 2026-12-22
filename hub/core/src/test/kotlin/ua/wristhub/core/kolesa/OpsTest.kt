package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpsTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL)
    private val oil = Op("o", "v", "Олива", "service", everyKm = 10_000, everyMonths = 12, lastDate = "2027-01-01", lastKm = 10_000)
    private val k = Kolesa(vehicles = listOf(car), ops = listOf(oil), readings = listOf(Reading("m1", "v", "2027-01-01", 10_000), Reading("m2", "v", "2027-03-01", 13_540)))

    @Test fun doneResetsReference() {
        val kk = KOps.done(k, "o", Rec("r", "v", "2027-03-20", 3_000_00, catId = "service", km = 15_000))
        assertEquals("2027-03-20", kk.ops[0].lastDate); assertEquals(15_000L, kk.ops[0].lastKm); assertEquals("o", kk.records[0].opId)
    }
    @Test fun doneWithoutKmTakesOdometer() =
        assertEquals(14_740L, KOps.done(k, "o", Rec("r", "v", "2027-03-21", 3_000_00, catId = "service")).ops[0].lastKm)
    @Test fun doneOneOffSwitchesOff() {
        val kk = k.copy(ops = listOf(Op("x", "v", "Гальма", "service", dueDate = "2027-04-01")))
        assertFalse(KOps.done(kk, "x", Rec("r", "v", "2027-03-20", 1_000_00, catId = "service")).ops[0].on)
    }
    @Test fun prefillUsesLastAmount() {
        val kk = k.copy(records = listOf(Rec("r", "v", "2026-01-01", 2_500_00, catId = "service", opId = "o")))
        val p = KOps.prefill(kk, "o", "2027-03-10")
        assertEquals(2_500_00L, p.kop); assertEquals("service", p.catId); assertEquals(14_080L, p.km); assertEquals("o", p.opId)
    }
    @Test fun prefillUsesEstimateFirst() =
        assertEquals(3_100_00L, KOps.prefill(k.copy(ops = listOf(oil.copy(estimateKop = 3_100_00))), "o", "2027-03-10").kop)
    @Test fun warnKmBelowEarlier() = assertEquals("менше, ніж 01.03: 13 540 км", KOps.warnKm(k, "v", "2027-03-05", 1_354))
    @Test fun noWarnWhenAbove() = assertNull(KOps.warnKm(k, "v", "2027-03-05", 13_600))
    @Test fun sellClosesHistory() {
        val s = KOps.sell(k, "v", "2027-06-01", null, 7_000_00, 20_000).vehicles[0]
        assertTrue(s.sold); assertEquals(7_000_00L, s.soldUsdCents); assertEquals(20_000L, s.soldKm)
    }
    @Test fun removeVehicleTakesEverything() {
        val kk = KOps.removeVehicle(k.copy(records = listOf(Rec("r", "v", "2027-01-01", 1, catId = "fuel")), deals = listOf(KDeal("d", "v", "Лізинг", catId = "credit"))), "v")
        assertTrue(kk.vehicles.isEmpty() && kk.ops.isEmpty() && kk.records.isEmpty() && kk.readings.isEmpty() && kk.deals.isEmpty())
    }
}
