package ua.wristhub.core.koshel

import ua.wristhub.core.builds.Deal
import ua.wristhub.core.builds.Defaults
import ua.wristhub.core.builds.Obj
import ua.wristhub.core.kolesa.KDeal
import ua.wristhub.core.kolesa.Kind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Op
import ua.wristhub.core.kolesa.Rec
import ua.wristhub.core.kolesa.Vehicle
import ua.wristhub.core.money.Planned
import ua.wristhub.core.oseli.Basis
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.Charge
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.Sign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExpectedTest {
    private val today = "2026-12-10"
    private val ms = KExpected.months(today)
    private val car = Vehicle("v", "Седан", Kind.ICE)

    @Test fun windowIsThisAndNextTwoMonths() = assertEquals(listOf("2026-12", "2027-01", "2027-02"), ms)

    @Test fun windowCanReachSixMonths() = assertEquals(listOf("2026-12", "2027-01", "2027-02", "2027-03", "2027-04", "2027-05"), KExpected.months("2026-12-27", 6))

    @Test fun kolesaOpsOnDueDates() {
        val k = Kolesa(vehicles = listOf(car), ops = listOf(Op("o", "v", "Страховка", "insurance", dueDate = "2027-01-15", estimateKop = 5_900_00),
            Op("n", "v", "Фільтр", "parts", dueDate = "2026-12-20")))
        val l = KExpected.kolesa(k, today, ms)
        val ins = l.single { it.title.endsWith("Страховка") }
        assertEquals("2027-01-15", ins.date); assertEquals(5_900_00L, ins.kop); assertEquals("transport.mandatory", ins.category); assertTrue(!ins.average)
        assertNull(l.single { it.title.endsWith("Фільтр") }.kop)
    }
    @Test fun kolesaUsageAverageOneLineAMonth() {
        val recs = (1..3).map { Rec("f$it", "v", "2026-%02d-05".format(8 + it), 3_000_00, catId = "fuel") }
        val l = KExpected.kolesa(Kolesa(vehicles = listOf(car), records = recs), today, ms).filter { it.average }
        assertEquals(listOf("2026-12", "2027-01", "2027-02"), l.map { it.month }); assertEquals(3_000_00L, l[1].kop); assertEquals("transport.fuel", l[1].category)
        assertEquals(listOf("2026-12-31", "2027-01-31", "2027-02-28"), l.map { it.date }, "a formal day: the month's last")
    }
    @Test fun kolesaDealPaymentAndSoldSkipped() {
        val d = KDeal("d", "v", "Кредит", catId = "credit", totalKop = 10_000_00, planned = listOf(Planned("2027-01-05", kop = 10_000_00)))
        val k = Kolesa(vehicles = listOf(car, Vehicle("s", "Продана", Kind.ICE, soldOn = "2026-01-01")), deals = listOf(d),
            ops = listOf(Op("x", "s", "Олива", "service", dueDate = "2027-01-01", estimateKop = 1)))
        val l = KExpected.kolesa(k, today, ms)
        assertEquals(listOf(10_000_00L), l.map { it.kop }); assertEquals("transport.credit", l.single().category)
    }
    @Test fun oseliFixedAndAverageEnteredMonthSkipped() {
        val o = Oseli(homes = listOf(Home("h", "Тест-оселя", ua.wristhub.core.oseli.Kind.FLAT)),
            types = listOf(CType("r", "h", "Оренда", basis = Basis.FIXED, payDay = 12, rateKop = 12_000_00), CType("g", "h", "Газ", basis = Basis.METERED),
                CType("i", "h", "Здача в оренду", sign = Sign.INCOME)),
            charges = listOf(Charge("c1", "g", "2026-12", 900_00)))
        val f = listOf(ua.wristhub.core.oseli.Expected("r", "2026-12", 12_000_00, ""), ua.wristhub.core.oseli.Expected("g", "2026-12", 1_000_00, ""),
            ua.wristhub.core.oseli.Expected("g", "2027-01", 1_100_00, ""), ua.wristhub.core.oseli.Expected("i", "2027-01", -5_000_00, ""))
        val l = KExpected.oseli(o, f, ms)
        assertEquals(listOf("r:2026-12", "g:2027-01"), l.map { it.ref.substringAfter("oseli-exp:") })
        assertEquals("2026-12-12", l[0].date); assertEquals("home.rent", l[0].category); assertTrue(!l[0].average); assertTrue(l[1].average)
    }
    @Test fun oseliEveryLineHasADayYearlyOnTheThirtieth() {
        val o = Oseli(homes = listOf(Home("h", "Тест-оселя", ua.wristhub.core.oseli.Kind.FLAT)), payDay = 20,
            types = listOf(CType("w", "h", "Вода", basis = Basis.METERED), CType("t", "h", "Податок на нерухомість", yearMonth = 1)))
        val f = listOf(ua.wristhub.core.oseli.Expected("w", "2027-01", 300_00, ""), ua.wristhub.core.oseli.Expected("t", "2027-01", 1_028_00, ""))
        val l = KExpected.oseli(o, f, ms)
        assertEquals(listOf("2027-01-20", "2027-01-30"), l.map { it.date })
        assertTrue(!l.single { it.ref.contains(":t:") }.average, "a yearly sum is last year's, not an average")
    }

    @Test fun buildsPaymentsCapitalAndHidden() {
        val b = Defaults.empty().copy(objects = listOf(Obj("f", "Квартира"), Obj("h", "Схований", hidden = true)),
            deals = listOf(Deal("d1", "Внесок", objId = "f", catId = "materials", totalKop = 30_000_00, planned = listOf(Planned("2027-01-20", kop = 15_000_00))),
                Deal("d2", "Інше", objId = "h", catId = "materials", totalKop = 1_000_00, planned = listOf(Planned("2027-01-21", kop = 1_000_00))),
                Deal("d3", "Доларовий", objId = "f", catId = "materials", totalUsdCents = 1_000_00, planned = listOf(Planned("2027-02-01", usdCents = 1_000_00)))))
        val l = KExpected.builds(b, today, ms)
        assertEquals(listOf(15_000_00L, null), l.map { it.kop }); assertEquals("renovation.all", l[0].category)
    }
    @Test fun planWithinFivePercentDropsTheLine() {
        val line = ExpLine("oseli-exp:r:2026-12", "oseli", "2026-12-12", "2026-12", 12_000_00, "Оселі · Тест · Оренда", "home.rent", false, false)
        val near = KPlans.Due(Plan("p", "Оренда", "home.rent", -12_300_00, PlanKind.MONTHLY), "2026-12-12", -12_300_00, null)
        val far = near.copy(kop = -13_500_00)
        assertTrue(KExpected.withoutPlans(listOf(line), listOf(near)).isEmpty())
        assertEquals(1, KExpected.withoutPlans(listOf(line), listOf(far)).size)
        assertTrue(KExpected.withoutPlans(listOf(line), listOf(near.copy(paidBy = "op"))).isEmpty()) // paid by plan already — not expected twice
    }

    @Test fun planMatchesItsOwnThingNotAnySum() {
        val rubbish = ExpLine("oseli-exp:s:2026-12", "oseli", null, "2026-12", 290_00, "Оселі · Тест · Вивіз сміття", "home.utilities", false, false)
        val net = ExpLine("oseli-exp:n:2026-12", "oseli", null, "2026-12", 300_00, "Оселі · Тест · Інтернет", "home.utilities", false, false)
        val plan = KPlans.Due(Plan("p", "Інтернет", "comm.internet", -300_00, PlanKind.MONTHLY), "2026-12-10", -300_00, null)
        assertEquals(listOf(rubbish), KExpected.withoutPlans(listOf(rubbish, net), listOf(plan)))
        val fuel = ExpLine("kolesa-use:v:2026-12", "kolesa", null, "2026-12", 12_000_00, "Колеса · Седан · пальне й зарядка", "transport.fuel", true, false)
        val rent = ExpLine("oseli-exp:r:2026-12", "oseli", null, "2026-12", 12_000_00, "Оселі · Тест · Оренда", "home.rent", false, false)
        val rentPlan = KPlans.Due(Plan("q", "Оренда", "home.rent", -12_300_00, PlanKind.MONTHLY), "2026-12-12", -12_300_00, null)
        assertEquals(listOf(fuel), KExpected.withoutPlans(listOf(fuel, rent), listOf(rentPlan)))
    }
    @Test fun kolesaDollarDealWithoutRateListedWithoutSum() {
        val d = KDeal("d", "v", "Кредит $", catId = "credit", totalUsdCents = 1_000_00, planned = listOf(Planned("2027-01-05", usdCents = 500_00)))
        val l = KExpected.kolesa(Kolesa(vehicles = listOf(car), deals = listOf(d)), today, ms)
        assertEquals(1, l.size); assertNull(l.single().kop)
    }
    @Test fun oseliIrregularIsAnAverage() {
        val o = Oseli(homes = listOf(Home("h", "Тест-оселя", ua.wristhub.core.oseli.Kind.HOUSE)), types = listOf(CType("t", "h", "Земельний податок", basis = Basis.FIXED, irregular = true)))
        val l = KExpected.oseli(o, listOf(ua.wristhub.core.oseli.Expected("t", "2026-12", 300_00, "")), ms)
        assertTrue(l.single().average)
    }

    @Test fun oseliFactInTheMonthSkipsIt() {
        val o = Oseli(homes = listOf(Home("h", "Тест-оселя", ua.wristhub.core.oseli.Kind.FLAT)), types = listOf(CType("g", "h", "Газ")),
            charges = listOf(Charge("f", "g", "2026-12", 900_00, date = "2026-12-03"), Charge("old", "g", "2027-01", 900_00)))
        val f = listOf(ua.wristhub.core.oseli.Expected("g", "2026-12", 1_000_00, ""), ua.wristhub.core.oseli.Expected("g", "2027-01", 1_000_00, ""))
        assertEquals(listOf("g:2027-01"), KExpected.oseli(o, f, ms).map { it.ref.substringAfter("oseli-exp:") })
    }

    @Test fun startupStageDealPaymentsAreCapital() {
        val r = ua.wristhub.core.builds.Builds(objects = listOf(ua.wristhub.core.builds.Obj("o", "Тест")), categories = listOf(ua.wristhub.core.builds.Category("work", "Робота")),
            stages = listOf(ua.wristhub.core.builds.Stage("s", "o", "Перший ремонт", startup = true)),
            deals = listOf(ua.wristhub.core.builds.Deal("d", "Підрядник", stageId = "s", catId = "work", totalKop = 1_000_00,
                planned = listOf(ua.wristhub.core.money.Planned("2027-01-10", kop = 1_000_00)))))
        assertTrue(KExpected.builds(r, "2026-12-28", listOf("2027-01")).single().capital)
    }
}
