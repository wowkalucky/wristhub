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

    // Review fixes.
    private fun opAt(date: String, kop: Long, desc: String) = BankOp("b$date", "m", 0, date, kop, description = desc, source = Bank.MONO)

    @Test fun aDueAlreadyPaidIsNotOwedAgainAfterTheMove() {
        val rent = Plan("r", "Оренда", "home.rent", -150000, PlanKind.MONTHLY, day = 5, match = "оренда")
        val kk = Koshel(ops = listOf(opAt("2026-12-05", -150000, "Оренда за грудень")), plans = listOf(rent))
        val last = PlanMove.lastDue(kk, rent, today)
        assertEquals("2026-12-05", last?.date); assertNotNull(last?.paidBy)
        val oo = PlanMove.toOseli(Oseli(homes = listOf(Home("h", "Дім", ua.wristhub.core.oseli.Kind.FLAT))), rent, "h", "t", last, kk.ops.single().copy(date = "2026-12-06", kop = -151000))
        assertEquals(listOf("2026-12" to 151000L), oo.charges.map { it.month to it.kop }, "the paying operation becomes its fact")
        val f = oo.charges.single(); assertEquals("2026-12-06", f.date); assertEquals(ua.wristhub.core.oseli.Expect.PLAN, oo.types.single().expect); assertEquals(last!!.paidBy, f.opId)
        assertEquals(listOf(Link(last.paidBy!!, "oseli:t-paid", true)), PlanMove.linkPaid(kk, last, "t").links)
        val car = PlanMove.toKolesa(Kolesa(vehicles = listOf(Vehicle("v", "Авто", Kind.ICE))), rent, "v", "n", today, last).ops.single()
        assertEquals("2026-12-05", car.lastDate, "paid on the 5th: next one in January")
    }

    @Test fun anUnpaidPastDueStaysOverdueInKolesa() {
        val rent = Plan("r", "Оренда", "home.rent", -150000, PlanKind.MONTHLY, day = 5)
        val last = PlanMove.lastDue(Koshel(plans = listOf(rent)), rent, today)
        val op = PlanMove.toKolesa(Kolesa(vehicles = listOf(Vehicle("v", "Авто", Kind.ICE))), rent, "v", "n", today, last).ops.single()
        assertEquals("2026-11-05", op.lastDate, "due 05.12 not paid — still overdue")
    }

    @Test fun refusedWhenPaidOneOffEndingOrUndated() {
        val paid = PlanMove.lastDue(Koshel(ops = listOf(opAt("2026-12-10", -300000, "Нотаріус")), plans = listOf(once.copy(date = "2026-12-10", match = "нотаріус"))), once.copy(date = "2026-12-10", match = "нотаріус"), today)
        assertNotNull(PlanMove.refusal(once.copy(date = "2026-12-10"), PlanMove.App.KOLESA, paid), "a paid one-off has nothing left to move")
        assertNotNull(PlanMove.refusal(wash.copy(until = "2027-03-31"), PlanMove.App.KOLESA), "an end date can't live in the app")
        assertNotNull(PlanMove.refusal(ins.copy(date = null), PlanMove.App.OSELI))
        assertNotNull(PlanMove.refusal(ins.copy(date = null), PlanMove.App.KOLESA))
    }

    @Test fun monthlyWithoutADayKeepsTheFirst() =
        assertEquals(1, PlanMove.toOseli(Oseli(homes = listOf(Home("h", "Дім", ua.wristhub.core.oseli.Kind.FLAT))), wash.copy(day = null), "h", "t").types.single().payDay)

    @Test fun movedPlanIsNotSuggestedAgain() {
        val net = (9..12).map { opAt("2026-%02d-03".format(it), -19900, "TEST STREAM") }
        val kk = Koshel(ops = net, plans = listOf(Plan("s", "TEST STREAM", "comm.subs", -19900, PlanKind.MONTHLY, day = 3)))
        assertEquals(emptyList(), KPlans.suggestions(PlanMove.drop(kk, "s"), today))
    }
}
