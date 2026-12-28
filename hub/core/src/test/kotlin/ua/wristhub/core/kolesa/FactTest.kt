package ua.wristhub.core.kolesa

import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FactTest {
    private val car = Vehicle("v", "Тест-авто", Kind.EV, boughtOn = "2025-01-10", buyUsdCents = 20_000_00, buyKm = 10_000)
    private val rates = listOf(DayRate("2025-01-01", RateSource.NBU, 40.0))
    private fun rec(id: String, date: String, kop: Long, cat: String = "charge") = Rec(id, "v", date, kop, catId = cat)
    private fun k(vararg r: Rec) = Kolesa(vehicles = listOf(car), rates = rates, records = r.toList())

    @Test fun monthsAreContinuousFromFirstRecord() {
        val ms = KFact.months(k(rec("a", "2025-02-03", 100_00), rec("b", "2025-05-03", 100_00)), "v", "2025-06-15", false)
        assertEquals(listOf("2025-02", "2025-03", "2025-04", "2025-05", "2025-06"), ms.map { it.month })
        assertEquals(0L, ms[1].total.kop)
    }
    @Test fun groupsSplitByCategoryGroup() {
        val m = KFact.months(k(rec("a", "2025-02-03", 1_000_00), rec("i", "2025-02-04", 4_000_00, "insurance")), "v", "2025-02-20", false).single()
        assertEquals(1_000_00L, m.groups[Group.USE]?.kop); assertEquals(4_000_00L, m.groups[Group.MANDATORY]?.kop)
        assertEquals(5_000_00L, m.total.kop); assertEquals(125_00L, m.total.usdCents)
    }
    @Test fun capitalOffLeavesPurchaseOut() {
        val ms = KFact.months(k(rec("a", "2025-02-03", 100_00), rec("b", "2025-02-05", 8_000_00, "buy")), "v", "2025-02-20", false)
        assertEquals(listOf("2025-02"), ms.map { it.month }); assertEquals(SumUsd(0, 0, 0), ms.single().capital)
        assertEquals(100_00L, ms.single().total.kop)
    }
    @Test fun capitalOnAddsPurchaseAndBuyRecords() {
        val ms = KFact.months(k(rec("a", "2025-02-03", 100_00), rec("b", "2025-02-05", 8_000_00, "buy")), "v", "2025-02-20", true)
        assertEquals(listOf("2025-01", "2025-02"), ms.map { it.month })
        assertEquals(20_000_00L, ms[0].capital.usdCents); assertEquals(800_000_00L, ms[0].capital.kop)
        assertEquals(200_00L, ms[1].capital.usdCents); assertEquals(8_100_00L, ms[1].total.kop)
    }
    @Test fun usdOnlyNoRateCountsUnknown() {
        val m = KFact.months(k(rec("a", "2024-12-20", 100_00)), "v", "2024-12-25", false).single()
        assertEquals(1, m.total.noRate); assertEquals(0L, m.total.usdCents)
    }
    @Test fun headerAverageIsSpendingOnly() {
        val recs = (1..12).map { rec("m$it", "2025-%02d-05".format(it), 1_200_00) } + rec("b", "2025-06-01", 50_000_00, "buy") + rec("now", "2026-01-03", 300_00)
        val h = KFact.header(k(*recs.toTypedArray()), "v", "2026-01-20")
        assertEquals(300_00L, h.thisMonth.kop); assertEquals(1_200_00L, h.avg12?.kop)
    }
    @Test fun headerAvgOverFewerMonths() {
        val h = KFact.header(k(rec("a", "2025-10-05", 600_00), rec("b", "2025-12-05", 300_00)), "v", "2026-01-10")
        assertEquals(150_00L, h.avg12?.kop) // October started on the 5th — partial; Nov..Dec: (0 + 300) / 2
    }
    @Test fun headerAvgNullWithoutFullMonths() = assertNull(KFact.header(k(rec("a", "2025-02-03", 100_00)), "v", "2025-02-20").avg12)
    @Test fun emptyWithoutRecords() = assertTrue(KFact.months(k(), "v", "2025-02-20", false).isEmpty())
    @Test fun allMeansMonthsOfOwnershipHiddenNowhere() {
        val sold = Vehicle("s", "Седан", Kind.ICE, soldOn = "2025-03-01")
        val hidden = Vehicle("h", "Приклад", Kind.ICE, hidden = true)
        val kk = Kolesa(vehicles = listOf(car, sold, hidden), rates = rates, records = listOf(rec("a", "2025-02-03", 100_00), Rec("x", "s", "2025-02-04", 900_00, catId = "fuel"),
            Rec("late", "s", "2025-03-05", 50_00, catId = "fuel"), Rec("hid", "h", "2025-02-05", 7_00, catId = "fuel")))
        assertEquals(1_000_00L, KFact.months(kk, null, "2025-02-20", false).single().total.kop)
        assertEquals(listOf(1_000_00L, 0L), KFact.months(kk, null, "2025-03-20", false).map { it.total.kop })
        assertEquals(900_00L, KFact.months(kk, "s", "2025-02-20", false).single().total.kop)
    }
    @Test fun clipAtIsThreeMedians() {
        assertEquals(600L, KFact.clipAt(listOf(50, 100, 200, 300, 0, 10_000)))
        assertNull(KFact.clipAt(listOf(100, 0)))
    }

    @Test fun aPartialFirstMonthIsNotInTheAverage() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест", Kind.ICE)),
            records = listOf(Rec("a", "v", "2026-10-25", 100_00, catId = "fuel"), Rec("b", "v", "2026-11-10", 300_00, catId = "fuel")))
        assertEquals(300_00L, KFact.header(k, "v", "2026-12-28").avg12!!.kop)
    }

    @Test fun aSoldVehiclesPurchaseIsNotInAllsCapital() {
        val sold = Vehicle("s", "Седан", Kind.ICE, boughtOn = "2025-01-10", buyKop = 100_000_00, soldOn = "2025-03-01")
        val kk = Kolesa(vehicles = listOf(car, sold), rates = rates, records = listOf(Rec("x", "s", "2025-02-04", 900_00, catId = "fuel")))
        assertEquals(20_000_00L * 40, KFact.months(kk, null, "2025-03-20", true).sumOf { it.capital.kop }) // only the car still owned
        assertEquals(100_000_00L, KFact.months(kk, "s", "2025-03-20", true).sumOf { it.capital.kop })
    }
}
