package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BatchTest {
    private val today = "2026-12-20"
    private val base = Acquisition.ensure(Remonty(objects = listOf(Obj("a", "Квартира"), Obj("b", "Комора")), categories = Defaults.categories(),
        rates = listOf(DayRate("2024-01-01", RateSource.NBU, 40.0), DayRate(today, RateSource.NBU, 42.0), DayRate(today, RateSource.IF, 42.5),
            DayRate(today, RateSource.KOLOMYIA, 42.8, manual = true))))

    // A deal is a payment stretched in time: once paid in full it is closed — its payments are plain expenses.
    @Test fun paidInFullDealIsClosed() {
        val d = Deal("d", "Меблі", objId = "a", catId = "furn", totalKop = 100_00)
        val half = base.copy(deals = listOf(d), expenses = listOf(Expense("p1", "2024-01-01", 60_00, catId = "furn", objId = "a", dealId = "d")))
        assertFalse(Money.isClosed(d, half, today))
        val full = half.copy(expenses = half.expenses + Expense("p2", "2024-02-01", 40_00, catId = "furn", objId = "a", dealId = "d"))
        assertTrue(Money.isClosed(d, full, today))
        assertFalse(Money.isClosed(d, base.copy(deals = listOf(d)), today), "nothing paid yet — open")
    }

    // Standard stages: one per standard work type the object does not have yet, over all its rooms.
    @Test fun standardStagesForAnObject() {
        val r = PlanOps.standardStages(base, "a") { "s-$it" }
        val mine = r.stages.filter { it.objId == "a" && !it.capital }
        assertEquals(Defaults.workTypes(), mine.map { it.workType })
        assertTrue(mine.all { it.roomIds.isEmpty() })
        assertEquals(0, r.stages.count { it.objId == "b" && !it.capital })
        val again = PlanOps.standardStages(r, "a") { "t-$it" }
        assertEquals(r.stages.size, again.stages.size, "nothing twice")
    }

    // «Локальний» course: each object names its local reference; the main course is НБУ or that local one.
    @Test fun localRateFollowsTheObject() {
        val r = base.copy(mainRate = RateSource.IF, objects = base.objects.map { if (it.id == "b") it.copy(localRate = RateSource.KOLOMYIA) else it })
        assertEquals(RateSource.IF, RemontyScope.view(r, "a").mainRate)
        assertEquals(RateSource.KOLOMYIA, RemontyScope.view(r, "b").mainRate)
        assertEquals(RateSource.NBU, RemontyScope.view(r.copy(mainRate = RateSource.NBU), "b").mainRate)
        assertEquals(RateSource.IF, Obj("x", "x").localRate, "Франківськ by default")
    }

    @Test fun cumulativeOfMonths() {
        assertEquals(listOf(1f, 3f, 6f), Forecast.cumulative(listOf(1f, 2f, 3f)))
    }
}
