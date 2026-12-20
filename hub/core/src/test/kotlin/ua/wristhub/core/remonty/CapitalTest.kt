package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals

class CapitalTest {
    private val today = "2027-01-10"
    private val flat = Obj("flat", "Квартира", areaM2 = 50.0, capitalKop = 2_000_000_00, capitalUsdCents = 50_000_00, capitalDate = "2026-06-01")
    private val box = Obj("box", "Комора", areaM2 = 5.0, capitalKop = 100_000_00, capitalDate = "2026-06-01")
    private val r = Remonty(objects = listOf(flat, box), categories = Defaults.categories(),
        stages = listOf(Stage("s", "flat", "Плитка", budget = mapOf("mat" to 10_000_00))),
        expenses = listOf(Expense("e", "2027-01-05", 4_000_00, catId = "mat", objId = "flat", stageId = "s")),
        rates = listOf(DayRate("2026-06-01", RateSource.NBU, 40.0), DayRate("2027-01-05", RateSource.NBU, 40.0)))

    @Test fun capitalIsOutUnlessAsked() {
        val t = Forecast.totals(r, "flat", today)
        assertEquals(0, t.capitalKop); assertEquals(10_000_00, t.forecastKop); assertEquals(80_00, t.perM2NowKop)
    }

    @Test fun capitalJoinsTotalsAndPricePerM2() {
        val t = Forecast.totals(r, "flat", today, withCapital = true)
        assertEquals(2_000_000_00, t.capitalKop)
        assertEquals(2_010_000_00, t.forecastKop)
        assertEquals(40_080_00, t.perM2NowKop) // (2 000 000 + 4 000) / 50
        assertEquals(10_000_00, t.renovationForecastKop, "budget comparisons stay on the renovation")
    }

    @Test fun capitalNeverInflatesTheMonths() {
        assertEquals(4_000_00, Forecast.months(r, "flat", today).sumOf { it.paidKop })
    }

    @Test fun capitalDollarsOwnAmountElseRateOfItsDay() {
        assertEquals(UsdSum(50_000_00, false), Forecast.capitalUsd(r, "flat"))
        assertEquals(UsdSum(50_000_00 + 2_500_00, false), Forecast.capitalUsd(r, null)) // 100 000 ₴ at 40
    }

    @Test fun allObjectsAddUp() {
        assertEquals(2_100_000_00, Forecast.totals(r, null, today, withCapital = true).capitalKop)
    }

    @Test fun oldFilesDecodeWithoutCapital() {
        val old = RemontyCodec.encode(r.copy(objects = listOf(Obj("flat", "Квартира"))))
        assertEquals(null, RemontyCodec.decode(old)!!.objects.single().capitalKop)
    }

    private val withCapEx = r.copy(expenses = r.expenses + Expense("c", "2027-01-05", 300_000_00, catId = "docs", objId = "flat", stageId = "s", capital = true))

    @Test fun capitalExpenseIsOutOfTheRenovation() {
        val t = Forecast.totals(withCapEx, "flat", today)
        assertEquals(4_000_00, t.paidKop); assertEquals(6_000_00, t.expectedKop, "not against the stage budget")
        assertEquals(4_000_00, Forecast.months(withCapEx, "flat", today).sumOf { it.paidKop })
        assertEquals(0, Forecast.byCategory(withCapEx, "flat", today).firstOrNull { it.key == "docs" }?.paidKop ?: 0)
        assertEquals(UsdSum(100_00, false), Forecast.paidUsd(withCapEx, "flat"))
    }

    @Test fun capitalExpenseJoinsTheCapitalRow() {
        val t = Forecast.totals(withCapEx, "flat", today, withCapital = true)
        assertEquals(2_000_000_00 + 300_000_00, t.capitalKop)
        assertEquals(UsdSum(50_000_00 + 7_500_00, false), Forecast.capitalUsd(withCapEx, "flat"))
    }
}
