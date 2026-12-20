package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals

/** The charts in dollars: paid at each payment's day rate, what is still to pay at today's. */
class ChartsUsdTest {
    private val today = "2026-12-20"
    private val r = Acquisition.ensure(Remonty(objects = listOf(Obj("a", "Квартира")), categories = Defaults.categories(),
        rates = listOf(DayRate("2024-01-10", RateSource.NBU, 40.0), DayRate("2024-02-10", RateSource.NBU, 50.0), DayRate(today, RateSource.NBU, 45.0)),
        expenses = listOf(Expense("e1", "2024-01-10", 400_00, catId = "mat", objId = "a"), Expense("e2", "2024-02-10", 500_00, catId = "work", objId = "a"),
            Expense("e3", "2024-02-10", 100_00, 5_00, "work", "a")),
        deals = listOf(Deal("d", "Меблі", objId = "a", catId = "furn", totalKop = 900_00, planned = listOf(Planned("2027-01-15", 900_00))))))

    @Test fun monthsInDollars() {
        val m = Forecast.monthsUsd(r, "a", today).associateBy { it.month }
        assertEquals(10_00, m.getValue("2024-01").paidKop)            // 400 ₴ at 40
        assertEquals(10_00 + 5_00, m.getValue("2024-02").paidKop)     // 500 ₴ at 50 + an expense paid in dollars
        assertEquals(20_00, m.getValue("2027-01").committedKop)       // 900 ₴ still owed, at today's 45
        assertEquals(Forecast.months(r, "a", today).map { it.month }, Forecast.monthsUsd(r, "a", today).map { it.month })
    }
}

/** «Враховувати придбання» reaches the charts too: the purchase lands in its month. */
class ChartsCapitalTest {
    private val today = "2026-12-20"
    private val buy = Acquisition.stageId("a")
    private val r = Acquisition.ensure(Remonty(objects = listOf(Obj("a", "Квартира")), categories = Defaults.categories(),
        rates = listOf(DayRate("2023-11-30", RateSource.NBU, 40.0), DayRate(today, RateSource.NBU, 45.0)),
        expenses = listOf(Expense("e", "2024-01-10", 400_00, catId = "mat", objId = "a"),
            Expense("p", "2023-11-30", 800_000_00, 20_000_00, "docs", "a", buy))))

    @Test fun purchaseInItsMonthOnlyWithTheSwitch() {
        assertEquals(listOf("2024-01"), Forecast.months(r, "a", today).map { it.month })
        val m = Forecast.months(r, "a", today, withCapital = true).associateBy { it.month }
        assertEquals(800_000_00, m.getValue("2023-11").paidKop)
        assertEquals(20_000_00, Forecast.monthsUsd(r, "a", today, withCapital = true).first { it.month == "2023-11" }.paidKop)
    }
}
