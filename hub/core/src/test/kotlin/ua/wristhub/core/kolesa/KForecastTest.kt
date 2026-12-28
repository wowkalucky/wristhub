package ua.wristhub.core.kolesa

import ua.wristhub.core.money.Planned
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KForecastTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL)
    private val today = "2027-03-10"
    private fun m(k: Kolesa, month: String, id: String? = "v") = KForecast.months(k, id, today).first { it.month == month }
    private val wipers = Op("w", "v", "Двірники", "parts", everyMonths = 6, lastDate = "2026-11-01", estimateKop = 500_00)

    @Test fun eighteenMonths() {
        val ms = KForecast.months(Kolesa(vehicles = listOf(car)), "v", today).map { it.month }
        assertEquals(18, ms.size); assertEquals("2026-09", ms.first()); assertEquals("2027-03", ms[6]); assertEquals("2028-02", ms.last())
    }
    @Test fun opsLandInDueMonths() = assertEquals(500_00L, m(Kolesa(vehicles = listOf(car), ops = listOf(wipers)), "2027-05").opsKop)
    @Test fun repeatingOpCountedEachDue() = assertEquals(500_00L, m(Kolesa(vehicles = listOf(car), ops = listOf(wipers)), "2027-11").opsKop)
    @Test fun unknownOpSumCounted() {
        val k = Kolesa(vehicles = listOf(car), ops = listOf(wipers.copy(estimateKop = null)))
        assertEquals(0L, m(k, "2027-05").opsKop); assertEquals(1, m(k, "2027-05").unknownOps)
    }
    @Test fun lastAmountWhenNoEstimate() {
        val k = Kolesa(vehicles = listOf(car), ops = listOf(wipers.copy(estimateKop = null)), records = listOf(Rec("r", "v", "2026-11-01", 450_00, catId = "parts", opId = "w")))
        assertEquals(450_00L, m(k, "2027-05").opsKop)
    }
    private fun fuel(date: String, kop: Long) = Rec("f$date", "v", date, kop, catId = "fuel")

    @Test fun usageNeedsAMonth() = assertNull(KForecast.usageMonthly(Kolesa(vehicles = listOf(car), records = listOf(fuel("2027-02-20", 1_000_00))), "v", today))
    @Test fun usageAverages3FullMonths() {
        val k = Kolesa(vehicles = listOf(car), records = listOf(fuel("2026-11-05", 3_000_00), fuel("2026-12-05", 6_000_00), fuel("2027-01-05", 3_000_00),
            fuel("2027-02-05", 3_000_00), fuel("2027-03-05", 9_999_00)))
        assertEquals(4_000_00L, KForecast.usageMonthly(k, "v", today)) // Dec + Jan + Feb
        assertEquals(4_000_00L, m(k, "2027-06").usageKop)
        assertEquals(9_999_00L, m(k, "2027-03").factKop)
    }
    @Test fun usageWithOnlyOneFullMonth() =
        assertEquals(2_000_00L, KForecast.usageMonthly(Kolesa(vehicles = listOf(car), records = listOf(fuel("2027-02-01", 2_000_00))), "v", today))
    @Test fun dealPaymentsOnTheirDates() {
        val k = Kolesa(vehicles = listOf(car), deals = listOf(KDeal("d", "v", "Лізинг", catId = "credit", totalKop = 3_000_00,
            planned = listOf(Planned("2027-04-01", kop = 1_000_00), Planned("2027-05-01", kop = 1_000_00), Planned("2027-06-01", kop = 1_000_00)))),
            records = listOf(Rec("p", "v", "2027-02-01", 1_000_00, catId = "credit", dealId = "d")))
        assertEquals(1_000_00L, m(k, "2027-05").dealsKop); assertEquals(1_000_00L, m(k, "2027-06").dealsKop); assertEquals(0L, m(k, "2027-04").dealsKop)
    }
    @Test fun allSumsUnsoldOnly() {
        val two = car.copy(id = "v2", name = "Мото"); val sold = car.copy(id = "s", soldOn = "2027-01-01")
        val k = Kolesa(vehicles = listOf(car, two, sold), ops = listOf(wipers, wipers.copy(id = "w2", vehicleId = "v2"), wipers.copy(id = "w3", vehicleId = "s")))
        assertEquals(1_000_00L, m(k, "2027-05", null).opsKop)
    }
    @Test fun soldVehicleLeavesForecast() {
        val k = Kolesa(vehicles = listOf(car.copy(soldOn = "2027-01-01")), ops = listOf(wipers))
        assertEquals(0L, m(k, "2027-05").opsKop); assertEquals(0L, KForecast.window(k, null, today, 365))
    }
    @Test fun windowSumsOpsUsageDeals() {
        val k = Kolesa(vehicles = listOf(car), ops = listOf(wipers), records = listOf(fuel("2027-01-05", 3_000_00), fuel("2027-02-05", 3_000_00)))
        // usage 3 000 ₴ a month (Jan, Feb — Dec before the first record) → 30 days ≈ 3 000; wipers due 2027-05-01 out of 30 days
        assertEquals(3_000_00L, KForecast.window(k, "v", today, 30))
        assertEquals(3_000_00L * 365 / 30 + 2 * 500_00, KForecast.window(k, "v", today, 365))
    }
    @Test fun soonOverdueFirst() {
        val late = Op("l", "v", "Гальма", "service", dueDate = "2027-03-01")
        val k = Kolesa(vehicles = listOf(car), ops = listOf(wipers, late), deals = listOf(KDeal("d", "v", "Лізинг", catId = "credit", totalKop = 1_000_00,
            planned = listOf(Planned("2027-04-01", kop = 1_000_00)))))
        val s = KForecast.soon(k, "v", today)
        assertEquals(listOf("2027-03-01", "2027-04-01", "2027-05-01"), s.map { it.date })
        assertEquals(true, s[0] is Soon.OpDue); assertEquals(true, s[1] is Soon.Payment)
    }

    private val qd = "2026-12-24"
    private fun q(vararg ops: Op, deals: List<KDeal> = emptyList()) = KForecast.quarter(Kolesa(vehicles = listOf(car), ops = ops.toList(), deals = deals), "v", qd)

    @Test fun quarterPlacesOpsOnDueDays() {
        val r = q(Op("a", "v", "Фільтр", "parts", dueDate = "2027-01-13", estimateKop = 700_00))
        assertEquals(700_00L, r.days["2027-01-13"]?.kop); assertEquals(1, r.events); assertEquals(700_00L, r.sumKop)
    }
    @Test fun quarterOverdueLandsOnToday() {
        val r = q(Op("a", "v", "Фільтр", "parts", dueDate = "2026-12-01", estimateKop = 700_00))
        assertEquals(true, r.days[qd]?.overdue); assertEquals(700_00L, r.days[qd]?.kop)
    }
    @Test fun quarterCountsUndated() {
        val r = q(Op("a", "v", "Ремінь", "parts", dueKm = 90_000, estimateKop = 700_00))
        assertEquals(1, r.undated); assertEquals(0, r.events); assertEquals(true, r.days.isEmpty())
    }
    @Test fun quarterUnknownSum() {
        val r = q(Op("a", "v", "Фільтр", "parts", dueDate = "2027-01-05"))
        assertEquals(1, r.days["2027-01-05"]?.unknown); assertEquals(1, r.unknown); assertEquals(0L, r.days["2027-01-05"]?.kop)
    }
    @Test fun quarterIncludesPayments() {
        val d = KDeal("d", "v", "Кредит", catId = "credit", totalKop = 1_000_00, planned = listOf(Planned("2027-01-20", kop = 1_000_00)))
        val r = q(deals = listOf(d))
        assertEquals(1_000_00L, r.days["2027-01-20"]?.kop); assertEquals(1, r.events)
    }
    @Test fun quarterStartsOnMonday() = assertEquals("2026-12-21", q().start)
    @Test fun aheadHasNoFact() {
        val k = Kolesa(vehicles = listOf(car), ops = listOf(wipers), records = listOf(fuel("2027-03-01", 1_000_00)))
        val a = KForecast.ahead(k, "v", today)
        assertEquals("2027-03", a.first().month); assertEquals(true, a.all { it.factKop == 0L && it.month >= "2027-03" })
    }

    @Test fun quarterKmOverdueWithFutureDateLandsOnToday() {
        val k = Kolesa(vehicles = listOf(car), readings = listOf(Reading("r", "v", "2026-01-01", 61_000)),
            ops = listOf(Op("o", "v", "Олива", "service", everyKm = 10_000, everyMonths = 12, lastDate = "2026-03-01", lastKm = 50_000, estimateKop = 2_000_00)))
        val r = KForecast.quarter(k, "v", qd)
        assertEquals(true, r.days[qd]?.overdue); assertEquals(2_000_00L, r.days[qd]?.kop); assertEquals(1, r.events)
        assertEquals(null, r.days["2027-03-01"])
    }

    @Test fun quarterSaysWhereItsWindowEndsAndWhatIsBeyond() {
        val far = Op("f", "v", "Двірники", "parts", dueDate = java.time.LocalDate.parse(qd).plusDays(95).toString(), estimateKop = 46000)
        val x = q(far)
        assertEquals(java.time.LocalDate.parse(qd).plusDays(90).toString(), x.end)
        assertEquals(0, x.events)
        assertEquals(listOf(true), x.nearest.map { x.beyond(it) }, "the nearest one lies past the 90 days")
    }
}
