package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForecastTest {
    private val today = "2027-01-10"
    private val flat = Obj("flat", "Квартира", areaM2 = 50.0, rooms = listOf(Room("bath", "Санвузол", 5.0), Room("kit", "Кухня", 15.0)), reserveKop = 1000_00)
    private val box = Obj("box", "Комора", areaM2 = 4.0)
    private fun r(stages: List<Stage> = emptyList(), expenses: List<Expense> = emptyList(), deals: List<Deal> = emptyList(),
                  rates: List<DayRate> = listOf(DayRate("2027-01-01", RateSource.NBU, 40.0)), objects: List<Obj> = listOf(flat, box)) =
        Remonty(objects = objects, categories = Defaults.categories(), stages = stages, expenses = expenses, deals = deals, rates = rates)
    private fun tile(id: String = "s1", budget: Long = 10_000_00, start: String? = "2027-01-01", end: String? = "2027-01-31", done: Boolean = false,
                     after: List<String> = emptyList(), factStart: String? = null, obj: String = "flat") =
        Stage(id, obj, "Плитка", listOf("bath", "kit"), start, end, mapOf("mat" to budget), after, factStart, null, done)
    private fun pay(kop: Long, stage: String? = "s1", date: String = "2027-01-05", cat: String = "mat", deal: String? = null, obj: String? = "flat", rooms: List<String> = emptyList()) =
        Expense("e$kop$date", date, kop, null, cat, obj, stage, rooms, "", deal)

    @Test fun expectedIsBudgetMinusPaidAndCommitted() {
        val deal = Deal("d", "Плитка", objId = "flat", stageId = "s1", catId = "mat", totalKop = 4_000_00)
        val t = Forecast.totals(r(listOf(tile()), listOf(pay(1_000_00, deal = "d"), pay(2_000_00)), listOf(deal)), "flat", today)
        assertEquals(3_000_00, t.paidKop); assertEquals(3_000_00, t.committedKop); assertEquals(4_000_00, t.expectedKop)
    }

    @Test fun doneStageSavesLeftoverIntoReserve() {
        val t = Forecast.totals(r(listOf(tile(done = true)), listOf(pay(7_000_00))), "flat", today)
        assertEquals(0, t.expectedKop); assertEquals(3_000_00, t.savedKop); assertEquals(1000_00 + 3_000_00, t.reserveLeftKop)
    }

    @Test fun overspendEatsReserve() {
        val t = Forecast.totals(r(listOf(tile()), listOf(pay(10_400_00))), "flat", today)
        assertEquals(0, t.expectedKop); assertEquals(400_00, t.overKop); assertEquals(600_00, t.reserveLeftKop)
    }

    @Test fun usdDealRemainingFloatsWithTodayRate() {
        val deal = Deal("d", "Меблі", objId = "flat", catId = "furn", totalUsdCents = 2_000_00)
        val prepaid = pay(40_000_00, stage = null, cat = "furn", deal = "d", date = "2027-01-02") // 1000 $ at 40
        val book = r(deals = listOf(deal), expenses = listOf(prepaid), rates = listOf(DayRate("2027-01-01", RateSource.NBU, 40.0), DayRate(today, RateSource.NBU, 42.0)))
        assertEquals(42_000_00, Money.dealRemainingKop(deal, book, today))
        val paidOff = book.copy(expenses = listOf(prepaid, pay(50_000_00, stage = null, cat = "furn", deal = "d", date = today)))
        assertEquals(0, Money.dealRemainingKop(deal, paidOff, today), "never negative")
    }

    @Test fun plannedPaymentsMismatchWarns() {
        val d = Deal("d", "Двері", objId = "flat", catId = "doors", totalKop = 80_000_00, planned = listOf(Planned("2027-03-01", 30_000_00)))
        assertNotNull(Money.dealWarning(d, r(deals = listOf(d)), today))
        assertNull(Money.dealWarning(d.copy(planned = listOf(Planned("2027-03-01", 80_000_00))), r(deals = listOf(d)), today))
    }

    @Test fun lateFinishShiftsDependentsKeepingDuration() {
        val a = tile("a", start = "2027-01-01", end = "2027-01-05")
        val b = tile("b", start = "2027-01-06", end = "2027-01-10", after = listOf("a"))
        val c = tile("c", start = "2027-01-11", end = "2027-01-12", after = listOf("b"), obj = "box")
        val s = Schedule.dates(listOf(a, b, c), today) // a is not finished and ends no earlier than today
        assertEquals(Span("2027-01-11", "2027-01-15", true), s["b"])
        assertEquals(Span("2027-01-16", "2027-01-17", true), s["c"], "across objects")
        assertEquals(Span("2027-01-01", "2027-01-10", false), s["a"])
    }

    @Test fun startedDependentDoesNotShift() {
        val a = tile("a", start = "2027-01-01", end = "2027-01-05")
        val b = tile("b", start = "2027-01-06", end = "2027-01-10", after = listOf("a"), factStart = "2027-01-06")
        assertEquals(Span("2027-01-06", "2027-01-10", false), Schedule.dates(listOf(a, b), today)["b"])
    }

    @Test fun predecessorWithoutDatesDoesNotShift() {
        val a = tile("a", start = null, end = null)
        val b = tile("b", start = "2027-01-06", end = "2027-01-10", after = listOf("a"))
        assertEquals(Span("2027-01-06", "2027-01-10", false), Schedule.dates(listOf(a, b), today)["b"])
    }

    @Test fun cycleIsDetected() {
        val a = tile("a", after = listOf("b")); val b = tile("b")
        assertTrue(Schedule.cycle(listOf(a, b), from = "b", to = "a")) // b after a would close a → b → a
        assertFalse(Schedule.cycle(listOf(a, b), from = "a", to = "b"))
    }

    @Test fun expectedSpreadsOverRemainingDays() {
        val st = tile(budget = 9_000_00, start = "2027-01-20", end = "2027-02-28")
        val rows = Forecast.months(r(listOf(st)), "flat", today)
        assertEquals(9_000_00, rows.sumOf { it.expectedKop })
        assertEquals(listOf("2027-01", "2027-02"), rows.filter { it.expectedKop > 0 }.map { it.month })
        assertEquals(2_700_00, rows.first { it.month == "2027-01" }.expectedKop) // 12 of 40 days
    }

    @Test fun undatedGoesToTheDashRow() {
        val rows = Forecast.months(r(listOf(tile(start = null, end = null))), "flat", today)
        assertEquals(10_000_00, rows.single { it.month == "—" }.expectedKop)
    }

    @Test fun perM2NowAndForecast() {
        val t = Forecast.totals(r(listOf(tile()), listOf(pay(2_500_00))), "flat", today)
        assertEquals(50_00, t.perM2NowKop); assertEquals(200_00, t.perM2ForecastKop)
    }

    @Test fun perM2NullWithoutArea() {
        val t = Forecast.totals(r(objects = listOf(Obj("flat", "Квартира"))), "flat", today)
        assertNull(t.perM2NowKop); assertNull(t.perM2ForecastKop)
        assertEquals(20.0, Forecast.totals(r(objects = listOf(flat.copy(areaM2 = null))), "flat", today).areaM2, "sum of rooms")
    }

    @Test fun allObjectsIncludeSharedExpenses() {
        val t = Forecast.totals(r(expenses = listOf(pay(100_00, stage = null, obj = null), pay(200_00, stage = null, obj = "box"))), null, today)
        assertEquals(300_00, t.paidKop); assertEquals(54.0, t.areaM2)
        assertEquals(0, Forecast.totals(r(expenses = listOf(pay(100_00, stage = null, obj = null))), "flat", today).paidKop)
    }

    @Test fun topDownBudgetShowsAllocated() {
        val t = Forecast.totals(r(listOf(tile()), objects = listOf(flat.copy(budgetKop = 50_000_00), box)), "flat", today)
        assertEquals(50_000_00, t.budgetKop); assertEquals(10_000_00, t.allocatedKop)
        assertEquals(11_000_00, Forecast.totals(r(listOf(tile())), "flat", today).budgetKop, "bottom-up: stages + reserve")
    }

    @Test fun roomSplitByArea() {
        val rows = Forecast.byRoom(r(listOf(tile(budget = 0)), listOf(pay(2_000_00))), "flat", today)
        assertEquals(500_00, rows.single { it.key == "bath" }.paidKop)
        assertEquals(1_500_00, rows.single { it.key == "kit" }.paidKop)
    }

    @Test fun paidInDollarsUsesEachExpenseRateAndFlagsApprox() {
        val own = Expense("x", "2027-01-05", 46_000_00, 1_000_00, "mat", "flat")
        val exact = r(expenses = listOf(own, pay(4_000_00, stage = null, date = "2027-01-01")))
        assertEquals(UsdSum(1_100_00, false), Forecast.paidUsd(exact, "flat"))
        assertEquals(UsdSum(1_100_00, true), Forecast.paidUsd(exact.copy(expenses = listOf(own, pay(4_000_00, stage = null, date = "2027-01-03"))), "flat"))
    }
}
