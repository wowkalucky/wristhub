package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

/** «Плани»: plans and the apps' expectations as one list — panel, six month bars, a month's days, the list shown. */
class PlanViewTest {
    private val net = Plan("p1", "Інтернет", "comm.subs", -30000, PlanKind.MONTHLY, day = 5)
    private val ins = Plan("p2", "Страховка", "other.other", -120000, PlanKind.ONCE, date = "2027-02-10")
    private val dues = listOf(
        KPlans.Due(net, "2026-12-05", -30000, paidBy = "op1"),
        KPlans.Due(net, "2027-01-05", -30000, paidBy = null),
        KPlans.Due(ins, "2027-02-10", -120000, paidBy = null),
    )
    private val lines = listOf(
        ExpLine("k1", "kolesa", "2026-12-20", "2026-12", 210000, "Колеса · ОСЦПВ", "transport.mandatory", average = false, capital = false),
        ExpLine("k2", "kolesa", null, "2026-12", 150000, "Колеса · пальне", "transport.fuel", average = true, capital = false),
        ExpLine("b1", "builds", "2027-01-15", "2027-01", null, "Будови · плитка", "renovation.x", average = false, capital = true),
        ExpLine("o1", "oseli", "2027-07-01", "2027-07", 99900, "поза вікном", "home.x", average = false, capital = false),
    )
    private val today = "2026-12-27"
    private val months = KPlanView.months(today)
    private val items = KPlanView.items(dues, lines)

    @Test fun sixMonthsFromThisOne() = assertEquals(listOf("2026-12", "2027-01", "2027-02", "2027-03", "2027-04", "2027-05"), months)

    @Test fun itemsByDateUndatedAtTheMonthEndSumsPositive() {
        assertEquals(listOf("Інтернет", "Колеса · ОСЦПВ", "Колеса · пальне", "Інтернет", "Будови · плитка", "Страховка", "поза вікном"), items.map { it.title })
        val first = items.first()
        assertEquals(30000L, first.kop); assertEquals(true, first.paid); assertEquals("p1", first.planId); assertEquals(false, first.manual)
        assertEquals(true, KPlanView.items(listOf(dues[0].copy(manual = true)), emptyList()).single().manual)
        assertEquals("kolesa", items[1].app); assertEquals(null, items[1].planId)
    }

    @Test fun barsSplitPaidAndDueOverTheWindow() {
        val b = KPlanView.bars(items, months)
        assertEquals(6, b.size)
        assertEquals(PlanMonth("2026-12", 30000, 360000), b[0])
        assertEquals(PlanMonth("2027-01", 0, 30000), b[1], "a sum unknown counts nothing")
        assertEquals(PlanMonth("2027-02", 0, 120000), b[2])
        assertEquals(0L, b[5].dueKop, "outside the window — not counted")
    }

    @Test fun daysCarryDatedSumsOnly() =
        assertEquals(mapOf("2026-12-05" to 30000L, "2026-12-20" to 210000L), KPlanView.days(items, "2026-12"))

    @Test fun panelThisMonthAndSix() {
        val p = KPlanView.panel(items, months)
        assertEquals(PlanPanel(monthKop = 390000, paidKop = 30000, leftKop = 360000, totalKop = 540000, avgKop = 90000), p)
    }

    @Test fun shownAllMonthOrDay() {
        assertEquals(6, KPlanView.shown(items, months, null, null).size, "all six months, the one outside left out")
        assertEquals(listOf("Інтернет", "Будови · плитка"), KPlanView.shown(items, months, "2027-01", null).map { it.title })
        assertEquals(listOf("Колеса · ОСЦПВ"), KPlanView.shown(items, months, "2026-12", "2026-12-20").map { it.title })
    }

    @Test fun daysAndUndatedAddUpToTheMonth() {
        val m = "2026-12"
        val total = KPlanView.bars(items, months).first().let { it.paidKop + it.dueKop }
        val undated = KPlanView.undated(items, m)
        assertEquals(listOf("Колеса · пальне"), undated.map { it.title })
        assertEquals(total, KPlanView.days(items, m).values.sum() + undated.sumOf { it.kop ?: 0 })
    }

    @Test fun appItemsCarryTheirRefPlansTheirId() {
        assertEquals("k1", items.single { it.title == "Колеса · ОСЦПВ" }.ref)
        assertEquals(null, items.first { it.planId == "p1" }.ref)
    }

    @Test fun laterHoldsPlansWithNothingInTheWindowAndNotEnded() {
        val yearly = Plan("p3", "Річна", "other.other", -500000, PlanKind.ONCE, date = "2027-09-01")
        val ended = Plan("p4", "Стара", "other.other", -100, PlanKind.MONTHLY, day = 1, until = "2026-10-31")
        val past = Plan("p5", "Минула", "other.other", -100, PlanKind.ONCE, date = "2026-11-01")
        assertEquals(listOf("p3"), KPlanView.later(listOf(net, ins, yearly, ended, past), dues, today).map { it.id })
    }
}
