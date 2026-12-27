package ua.wristhub.core.koshel

import ua.wristhub.core.builds.Builds
import ua.wristhub.core.builds.Defaults
import ua.wristhub.core.builds.Obj
import ua.wristhub.core.kolesa.Kind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Vehicle
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Oseli
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** A plan moves into the app of its object and lives there; «Кошелі» only shows it back. */
class PlanMoveTest {
    private val today = "2026-12-28"
    private val ins = Plan("p1", "Страховка", "transport.mandatory", -389700, PlanKind.EVERY_N, everyMonths = 12, date = "2026-03-15", match = "страх")
    private val wash = Plan("p2", "Мийка абонемент", "transport.use", -50000, PlanKind.MONTHLY, day = 5)
    private val once = Plan("p3", "Нотаріус", "other.other", -300000, PlanKind.ONCE, date = "2027-02-10")
    private val tax = Plan("p4", "Податок на нерухомість", "tax.all", -102800, PlanKind.EVERY_N, everyMonths = 12, date = "2027-06-30")
    private val k = Koshel(plans = listOf(ins, wash, once, tax), planLinks = listOf(PlanLink("p1", "2026-03-15", "op")))

    @Test fun whereEachKindMayGo() {
        assertNull(PlanMove.refusal(wash, PlanMove.App.KOLESA)); assertNull(PlanMove.refusal(once, PlanMove.App.KOLESA))
        assertNull(PlanMove.refusal(wash, PlanMove.App.OSELI)); assertNull(PlanMove.refusal(tax, PlanMove.App.OSELI))
        assertNotNull(PlanMove.refusal(once, PlanMove.App.OSELI), "a one-off is no home charge type")
        assertNotNull(PlanMove.refusal(ins.copy(everyMonths = 6), PlanMove.App.OSELI))
        assertNull(PlanMove.refusal(once, PlanMove.App.BUILDS))
        assertNotNull(PlanMove.refusal(wash, PlanMove.App.BUILDS), "a deal has a finite list of payments")
    }

    @Test fun everyNBecomesARepeatingOpDueOnItsNextDate() {
        val out = PlanMove.toKolesa(Kolesa(vehicles = listOf(Vehicle("v", "Авто", Kind.ICE))), ins, "v", "n1", today)
        val op = out.ops.single()
        assertEquals("Страховка", op.title); assertEquals("insurance", op.catId); assertEquals(389700L, op.estimateKop)
        assertEquals(12, op.everyMonths); assertEquals("2026-03-15", op.lastDate, "next due 15.03.2027, so the last one was a year before")
    }

    @Test fun monthlyIsEveryMonthOneOffIsADueDate() {
        val kk = Kolesa(vehicles = listOf(Vehicle("v", "Авто", Kind.ICE)))
        val m = PlanMove.toKolesa(kk, wash, "v", "n2", today).ops.single()
        assertEquals("wash", m.catId); assertEquals(1, m.everyMonths); assertEquals("2026-12-05", m.lastDate, "next due 05.01")
        val o = PlanMove.toKolesa(kk, once, "v", "n3", today).ops.single()
        assertEquals("2027-02-10", o.dueDate); assertNull(o.everyMonths)
    }

    @Test fun homeGetsAFixedTypeMonthlyOrYearly() {
        val oo = Oseli(homes = listOf(Home("h", "Дім", ua.wristhub.core.oseli.Kind.FLAT)))
        val m = PlanMove.toOseli(oo, wash, "h", "t1").types.single()
        assertEquals(50000L, m.rateKop); assertEquals(5, m.payDay); assertNull(m.yearMonth)
        val y = PlanMove.toOseli(oo, tax, "h", "t2").types.single()
        assertEquals(6, y.yearMonth); assertEquals(30, y.payDay); assertEquals(102800L, y.rateKop)
    }

    @Test fun objectGetsADealWithOnePlannedPayment() {
        val r = Defaults.empty().copy(objects = listOf(Obj("f", "Квартира")))
        val d = PlanMove.toBuilds(r, once, "f", "d1").deals.single()
        assertEquals("Нотаріус", d.title); assertEquals("f", d.objId); assertEquals(300000L, d.totalKop)
        assertEquals(listOf(ua.wristhub.core.money.Planned("2027-02-10", kop = 300000)), d.planned)
        assertEquals(true, r.categories.any { it.id == d.catId })
    }

    @Test fun movedPlanLeavesKoshelWithItsLinks() {
        val left = PlanMove.drop(k, "p1")
        assertEquals(listOf("p2", "p3", "p4"), left.plans.map { it.id }); assertEquals(emptyList(), left.planLinks)
    }
}
