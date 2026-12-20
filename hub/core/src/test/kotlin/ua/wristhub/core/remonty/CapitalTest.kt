package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Capital costs live in each object's «Придбання» stage: out of the renovation view, in «Капітальні» when counted. */
class CapitalTest {
    private val today = "2027-01-10"
    private val flat = Obj("flat", "Квартира", areaM2 = 50.0)
    private val box = Obj("box", "Комора", areaM2 = 5.0)
    private val base = Acquisition.ensure(Remonty(objects = listOf(flat, box), categories = Defaults.categories(),
        stages = listOf(Stage("s", "flat", "Плитка", budget = mapOf("mat" to 10_000_00))),
        rates = listOf(DayRate("2026-06-01", RateSource.NBU, 40.0), DayRate("2027-01-05", RateSource.NBU, 40.0))))
    private val buyFlat = Acquisition.stageId("flat")
    private val r = base.copy(
        stages = base.stages.map { if (it.id == buyFlat) it.copy(budget = mapOf("docs" to 2_100_000_00)) else it },
        expenses = listOf(
            Expense("e", "2027-01-05", 4_000_00, catId = "mat", objId = "flat", stageId = "s"),
            Expense("buy", "2026-06-01", 2_000_000_00, 50_000_00, "docs", "flat", buyFlat),
        ),
        deals = listOf(Deal("notary", "Переоформлення", objId = "flat", stageId = buyFlat, catId = "docs", totalKop = 40_000_00)),
    )

    @Test fun everyObjectHasOneAcquisitionStage() {
        assertEquals(listOf("Придбання", "Придбання"), base.stages.filter { it.capital }.map { it.workType })
        assertEquals(base, Acquisition.ensure(base), "idempotent")
        assertTrue(Acquisition.ensure(Defaults.empty()).stages.single().capital)
    }

    @Test fun renovationViewLeavesItOut() {
        val t = Forecast.totals(r, "flat", today)
        assertEquals(4_000_00, t.paidKop); assertEquals(0, t.committedKop); assertEquals(6_000_00, t.expectedKop)
        assertEquals(0, t.capitalKop); assertEquals(10_000_00, t.allocatedKop); assertEquals(80_00, t.perM2NowKop)
        assertEquals(4_000_00, Forecast.months(r, "flat", today).sumOf { it.paidKop + it.committedKop + it.expectedKop } - 6_000_00)
        assertTrue(Forecast.byCategory(r, "flat", today).none { it.key == "docs" })
        assertTrue(Forecast.byWorkType(r, "flat", today).none { it.key == "Придбання" })
    }

    @Test fun countedItIsPaidCommittedAndExpected() {
        val t = Forecast.totals(r, "flat", today, withCapital = true)
        // paid 2 000 000 + deal 40 000 + expected (2 100 000 − 2 000 000 − 40 000) = 2 100 000
        assertEquals(2_100_000_00, t.capitalKop)
        assertEquals(10_000_00, t.renovationForecastKop)
        assertEquals(2_110_000_00, t.forecastKop)
        assertEquals((2_000_000_00L + 4_000_00) / 50, t.perM2NowKop, "now: what is paid, with the purchase")
    }

    @Test fun capitalDollars() {
        // 50 000 $ paid in dollars + (40 000 + 60 000) ₴ still to come at 40
        assertEquals(UsdSum(50_000_00 + 2_500_00, true), Forecast.capitalUsd(r, "flat", today))
    }

    @Test fun acquisitionCannotBeMergedOrSplitAway() {
        assertNull(PlanOps.mergeOrNull(r, "s", buyFlat, today)); assertNull(PlanOps.mergeOrNull(r, buyFlat, "s", today))
    }

    @Test fun oldFilesGetTheStage() {
        val old = RemontyCodec.decode(RemontyCodec.encode(Remonty(objects = listOf(flat), categories = Defaults.categories())))!!
        assertEquals(1, Acquisition.ensure(old).stages.count { it.capital })
    }
}
