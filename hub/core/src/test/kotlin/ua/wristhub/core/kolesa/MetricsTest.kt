package ua.wristhub.core.kolesa

import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class MetricsTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL, boughtOn = "2025-01-01", buyUsdCents = 10_000_00, buyKm = 10_000)
    private val rates = listOf(DayRate("2025-01-01", RateSource.NBU, 40.0))
    private fun fill(i: Int, date: String, km: Long) = Rec("f$i", "v", date, 2_000_00, catId = "fuel", km = km, qty = 40.0)

    @Test fun spentExcludesPurchase() {
        val k = Kolesa(vehicles = listOf(car), rates = rates, records = listOf(fill(1, "2025-02-01", 10_400),
            Rec("b", "v", "2025-02-02", 100_000_00, catId = "buy")))
        assertEquals(SumUsd(2_000_00, 50_00, 0), Metrics.spent(k, "v", null, null))
    }
    @Test fun usdOnlyWithoutRateCountsUnknown() {
        val k = Kolesa(vehicles = listOf(car), records = listOf(Rec("r", "v", "2025-02-01", 1_000_00, catId = "wash")))
        assertEquals(SumUsd(1_000_00, 0, 1), Metrics.spent(k, "v", null, null))
    }
    @Test fun spentInPeriod() {
        val k = Kolesa(vehicles = listOf(car), rates = rates, records = listOf(fill(1, "2025-02-01", 10_400), fill(2, "2025-03-01", 10_800)))
        assertEquals(2_000_00L, Metrics.spent(k, "v", "2025-03-01", "2025-03-31").kop)
    }
    @Test fun byGroupSplits() {
        val k = Kolesa(vehicles = listOf(car), rates = rates, records = listOf(fill(1, "2025-02-01", 10_400), Rec("i", "v", "2025-02-01", 4_000_00, catId = "insurance")))
        val g = Metrics.byGroup(k, "v", null, null)
        assertEquals(2_000_00L, g[Group.USE]?.kop); assertEquals(4_000_00L, g[Group.MANDATORY]?.kop); assertNull(g[Group.SERVICE])
    }
    @Test fun costPerKmNeeds500() {
        val k = Kolesa(vehicles = listOf(car), rates = rates, records = listOf(fill(1, "2025-02-01", 10_400)))
        assertNull(Metrics.costPerKmKop(k, "v", "2025-03-01"))
        val k2 = k.copy(records = k.records + fill(2, "2025-03-01", 11_000))
        assertEquals(400L, Metrics.costPerKmKop(k2, "v", "2025-03-05")) // 4 000 ₴ / 1 000 km = 4 ₴
    }
    @Test fun cleanCostPerKmLeavesOutAccessoriesAndCredit() {
        val base = Kolesa(vehicles = listOf(car), rates = rates)
        val k = base.copy(categories = base.categories + KCategory("acc", "Аксесуари", Group.OWNERSHIP), records = listOf(
            fill(1, "2025-02-01", 10_000), fill(2, "2025-03-01", 11_000),                  // 4 000 ₴ of fuel over 1 000 km
            Rec("i", "v", "2025-02-10", 1_000_00, catId = "insurance"), Rec("s", "v", "2025-02-11", 1_000_00, catId = "service"),
            Rec("a", "v", "2025-02-12", 3_000_00, catId = "acc"), Rec("c", "v", "2025-02-13", 1_000_00, catId = "credit")))
        assertEquals(600L, Metrics.cleanCostPerKmKop(k, "v", "2025-03-05"))   // fuel + insurance + service = 6 000 ₴
        assertEquals(1000L, Metrics.costPerKmKop(k, "v", "2025-03-05"))       // full: + accessories + credit = 10 000 ₴
        assertNull(Metrics.cleanCostPerKmKop(k.copy(records = listOf(fill(1, "2025-02-01", 10_400))), "v", "2025-03-05"))
    }
    @Test fun per100FromQtyOver90Days() {
        val k = Kolesa(vehicles = listOf(car), rates = rates, records = listOf(fill(1, "2025-02-01", 10_000), fill(2, "2025-02-15", 10_400), fill(3, "2025-03-01", 10_800)))
        val p = Metrics.per100(k, "v", "2025-03-05")
        assertEquals(10.0, p.liters); assertNull(p.kwh); assertEquals(500_00L, p.moneyKop)
    }
    @Test fun per100HybridSplitsUnits() {
        val h = car.copy(kind = Kind.HYBRID)
        val k = Kolesa(vehicles = listOf(h), records = listOf(fill(1, "2025-02-01", 10_000), fill(2, "2025-03-01", 10_800),
            Rec("c1", "v", "2025-02-02", 300_00, catId = "charge", km = 10_100, qty = 10.0), Rec("c2", "v", "2025-02-20", 300_00, catId = "charge", km = 10_600, qty = 15.0)))
        val p = Metrics.per100(k, "v", "2025-03-05")
        assertEquals(5.0, p.liters); assertEquals(3.0, p.kwh) // 40 l / 800 km; 15 kWh / 500 km
    }
    @Test fun per100NeedsTwoRecords() = assertNull(Metrics.per100(Kolesa(vehicles = listOf(car), records = listOf(fill(1, "2025-02-01", 10_000))), "v", "2025-03-05").liters)
    @Test fun ownershipBuyPlusSpentMinusSale() {
        val sold = car.copy(soldOn = "2027-01-01", soldUsdCents = 7_000_00, soldKm = 50_000)
        val k = Kolesa(vehicles = listOf(sold), rates = rates + DayRate("2027-01-01", RateSource.NBU, 40.0),
            records = listOf(Rec("r", "v", "2026-01-01", 40_000_00, 1_000_00, catId = "repair")))
        val o = Metrics.ownership(k, "v")!!
        assertEquals(4_000_00L, o.total.usdCents); assertEquals(160_000_00L, o.total.kop); assertEquals(24, o.months)
        assertEquals(166_67L, o.perMonth.usdCents); assertEquals(40_000L, o.km); assertEquals(400L, o.perKmKop)
    }
    @Test fun noOwnershipWhileOwned() = assertNull(Metrics.ownership(Kolesa(vehicles = listOf(car)), "v"))

    private val cap = Vehicle("c", "Седан", Kind.ICE, Fuel.PETROL, boughtOn = "2025-01-01", buyKop = 400_000_00, buyKm = 10_000,
        estKop = 360_000_00, estOn = "2026-01-01")
    private fun capK(v: Vehicle = cap, km: Long = 30_000) = Kolesa(vehicles = listOf(v), rates = rates,
        records = listOf(Rec("s", "c", "2025-06-01", 20_000_00, catId = "service")), readings = listOf(Reading("r", "c", "2026-01-10", km)))

    @Test fun capitalKmUsesEstimate() {
        val c = Metrics.capitalPerKmKop(capK(), "c", "2026-01-10")
        assertEquals(300L, c.perKmKop); assertEquals("2026-01-01", c.estOn); assertNull(c.gap)
    }
    @Test fun capitalKmCountsBuyRecords() {
        val k = capK().let { it.copy(records = it.records + Rec("b", "c", "2025-01-05", 20_000_00, catId = "buy")) }
        assertEquals(400L, Metrics.capitalPerKmKop(k, "c", "2026-01-10").perKmKop)
    }
    @Test fun capitalKmWithoutEstimate() {
        val c = Metrics.capitalPerKmKop(capK(cap.copy(estKop = null, estOn = null)), "c", "2026-01-10")
        assertNull(c.perKmKop); assertEquals(CapitalGap.NO_ESTIMATE, c.gap)
    }
    @Test fun capitalKmFewKm() = assertEquals(CapitalGap.FEW_KM, Metrics.capitalPerKmKop(capK(km = 10_300), "c", "2026-01-10").gap)
    @Test fun capitalKmFallsBackToFirstPoint() {
        val v = cap.copy(buyKm = null, buyKop = 100_000_00, estKop = 98_000_00)
        val k = Kolesa(vehicles = listOf(v), rates = rates, readings = listOf(Reading("a", "c", "2025-02-01", 5_000), Reading("b", "c", "2025-06-01", 7_000)))
        assertEquals(100L, Metrics.capitalPerKmKop(k, "c", "2025-06-01").perKmKop)
    }
    @Test fun capitalKmSoldUsesOwnership() {
        val v = cap.copy(soldOn = "2026-01-10", soldKop = 350_000_00, soldKm = 30_000)
        val k = capK(v)
        val c = Metrics.capitalPerKmKop(k, "c", "2026-02-01")
        assertEquals(CapitalGap.SOLD, c.gap); assertEquals(Metrics.ownership(k, "c")!!.perKmKop, c.perKmKop)
    }
    @Test fun estimateStaleAfterSixMonths() {
        assertTrue(Metrics.estimateStale(cap, "2026-07-02")); assertFalse(Metrics.estimateStale(cap, "2026-06-30"))
        assertFalse(Metrics.estimateStale(cap.copy(estOn = null), "2027-01-01"))
    }

    // Final review: $ figures use historic rates, never ₴ converted at today's.
    @Test fun capitalKmInUsdUsesHistoricRates() {
        val v = Vehicle("u", "Седан", Kind.ICE, boughtOn = "2025-01-01", buyUsdCents = 20_000_00, buyKm = 0, estUsdCents = 15_000_00, estOn = "2026-01-01")
        val r = listOf(DayRate("2025-01-01", RateSource.NBU, 25.0), DayRate("2026-01-01", RateSource.NBU, 50.0))
        val k = Kolesa(vehicles = listOf(v), rates = r, records = listOf(Rec("s", "u", "2025-06-01", 50_000_00, catId = "service")),
            readings = listOf(Reading("m", "u", "2026-01-01", 50_000)))
        val c = Metrics.capitalPerKmKop(k, "u", "2026-01-01")
        assertEquals(0.14, c.usdPerKm!!, 0.0001) // (20 000 + 2 000 − 15 000) $ / 50 000 km
        assertEquals(0, c.noRate)
    }
    @Test fun pairFallsBackToNbuWhenMainRateMissing() {
        val v = Vehicle("u", "Седан", Kind.ICE, boughtOn = "2025-01-01", buyUsdCents = 10_000_00, buyKm = 0, estKop = 0, estOn = "2026-01-01")
        val k = Kolesa(vehicles = listOf(v), mainRate = RateSource.KHARKIV, rates = listOf(DayRate("2025-01-01", RateSource.NBU, 40.0)),
            readings = listOf(Reading("m", "u", "2026-01-01", 10_000)))
        assertEquals(400_000_00L / 10_000, Metrics.capitalPerKmKop(k, "u", "2026-01-01").perKmKop)
    }
    @Test fun capitalKmSaysMissingRate() {
        val v = Vehicle("u", "Седан", Kind.ICE, boughtOn = "2024-01-01", buyUsdCents = 10_000_00, buyKm = 0, estKop = 100_000_00, estOn = "2026-01-01")
        val k = Kolesa(vehicles = listOf(v), rates = listOf(DayRate("2025-06-01", RateSource.NBU, 40.0)), readings = listOf(Reading("m", "u", "2026-01-01", 10_000)))
        assertEquals(1, Metrics.capitalPerKmKop(k, "u", "2026-01-01").noRate)
    }
    @Test fun cleanAndFullPerKmInUsd() {
        val k = Kolesa(vehicles = listOf(car), rates = rates, records = listOf(fill(1, "2025-02-01", 10_400), fill(2, "2025-03-01", 11_000)))
        assertEquals(100.0 / 1_000, Metrics.costPerKmUsd(k, "v", "2025-03-01")!!, 0.0001) // 2 × 50 $ over 1 000 km
        assertEquals(100.0 / 1_000, Metrics.cleanCostPerKmUsd(k, "v", "2025-03-01")!!, 0.0001)
    }

    @Test fun dollarsBecomeHryvniasAtTheNbuOfTheirDay() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест", Kind.ICE)), mainRate = ua.wristhub.core.money.RateSource.IF,
            rates = listOf(ua.wristhub.core.money.DayRate("2026-03-01", ua.wristhub.core.money.RateSource.IF, 41.90), ua.wristhub.core.money.DayRate("2026-03-01", ua.wristhub.core.money.RateSource.NBU, 41.50)))
        val p = Metrics.pair(k, "2026-03-01", null, 10_000_00)
        assertEquals(415_000_00L, p.kop); assertEquals(10_000_00L, p.usdCents)
        // The app's own $ view of hryvnias stays at its main rate.
        assertEquals(Math.round(419_000_00 / 41.90), Metrics.pair(k, "2026-03-01", 419_000_00, null).usdCents)
    }
}
