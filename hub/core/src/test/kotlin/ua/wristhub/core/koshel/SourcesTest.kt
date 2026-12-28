package ua.wristhub.core.koshel

import ua.wristhub.core.builds.Builds
import ua.wristhub.core.builds.Category
import ua.wristhub.core.builds.Expense
import ua.wristhub.core.builds.Obj
import ua.wristhub.core.builds.Stage
import ua.wristhub.core.kolesa.Kind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Rec
import ua.wristhub.core.kolesa.Vehicle
import ua.wristhub.core.oseli.CType
import ua.wristhub.core.oseli.Charge
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Oseli
import ua.wristhub.core.oseli.Sign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SourcesTest {
    private val noUsd: (String, Long) -> Long? = { _, _ -> null }

    @Test fun kolesaCategories() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.EV, boughtOn = "2025-03-01", buyKop = 1_000_000_00)),
            records = listOf(Rec("r1", "v", "2026-11-02", 50000, catId = "charge"), Rec("r2", "v", "2026-11-03", 20000, catId = "insurance"),
                Rec("r3", "v", "2026-11-04", 900000, catId = "sell"), Rec("r4", "v", "2026-11-05", 3000, catId = "c-own")))
        val rs = KSources.kolesa(k, noUsd).associateBy { it.ref }
        assertEquals("transport.fuel", rs.getValue("kolesa:r1").category)
        assertEquals("transport.mandatory", rs.getValue("kolesa:r2").category)
        assertTrue("kolesa:r3" !in rs)
        assertEquals("transport.service", rs.getValue("kolesa:r4").category)
        val buy = rs.getValue("kolesa-buy:v"); assertTrue(buy.capital); assertEquals(1_000_000_00L, buy.kop)
    }

    @Test fun buildsAcquisitionCapital() {
        val b = Builds(objects = listOf(Obj("o", "Тест")), categories = listOf(Category("work", "Робота")),
            stages = listOf(Stage("buy-o", "o", "Придбання", capital = true), Stage("s", "o", "Стіни")),
            expenses = listOf(Expense("e1", "2026-02-28", 100_000_00, catId = "docs", stageId = "buy-o"), Expense("e2", "2026-08-01", 2000_00, catId = "work", stageId = "s")))
        val rs = KSources.builds(b, noUsd).associateBy { it.ref }
        assertTrue(rs.getValue("builds:e1").capital)
        assertEquals("renovation.all", rs.getValue("builds:e2").category); assertTrue(!rs.getValue("builds:e2").capital)
    }

    @Test fun oseliOnlyFactsReachKoshel() {
        val o = Oseli(homes = listOf(Home("h", "Тестова", ua.wristhub.core.oseli.Kind.FLAT)),
            types = listOf(CType("g", "h", "Газ"), CType("w", "h", "Вода"), CType("i", "h", "Оренда (дохід)", sign = Sign.INCOME)),
            charges = listOf(Charge("c1", "g", "2026-10", 80000), Charge("c2", "w", "2026-10", 20000), Charge("c3", "i", "2026-10", 800000),
                Charge("f1", "g", "2026-11", 81000, date = "2026-11-20", opId = "o", pay = ua.wristhub.core.money.Pay.CARD),
                Charge("f2", "w", "2026-11", 1000, date = "2026-11-05", pay = ua.wristhub.core.money.Pay.CASH)))
        val rs = KSources.oseli(o).associateBy { it.ref }
        assertEquals(setOf("oseli:f1", "oseli:f2"), rs.keys)
        val f = rs.getValue("oseli:f1")
        assertEquals("2026-11-20", f.date); assertTrue(!f.monthOnly); assertEquals("home.utilities", f.category); assertEquals(ua.wristhub.core.money.Pay.CARD, f.pay)
        assertEquals(ua.wristhub.core.money.Pay.CASH, rs.getValue("oseli:f2").pay)
    }

    @Test fun oseliCapitalIsCapitalAndTaxesAreTaxes() {
        val o = Oseli(homes = listOf(Home("g", "Гараж", ua.wristhub.core.oseli.Kind.OTHER, capital = listOf(
                ua.wristhub.core.oseli.Capital("b", "2025-02-28", ua.wristhub.core.oseli.CapWhat.BUY, 2_000_000, 50_000, "Купівля"),
                ua.wristhub.core.oseli.Capital("r", "2025-08-01", ua.wristhub.core.oseli.CapWhat.RENOVATION, 200_000)))),
            types = listOf(CType("t1", "g", "Плата за землю"), CType("t2", "g", "Податок на нерухомість")),
            charges = listOf(Charge("c1", "t1", "2026-07", 285_300, date = "2026-07-30"), Charge("c2", "t2", "2026-08", 102_800, date = "2026-08-30")))
        val rs = KSources.oseli(o).associateBy { it.ref }
        val buy = rs.getValue("oseli-cap:b")
        assertEquals("2025-02-28", buy.date); assertEquals(2_000_000L, buy.kop); assertTrue(buy.capital); assertTrue(!buy.monthOnly)
        assertEquals("home.other", buy.category); assertEquals("renovation.all", rs.getValue("oseli-cap:r").category)
        assertEquals("tax.all", rs.getValue("oseli:c1").category); assertEquals("tax.all", rs.getValue("oseli:c2").category)
    }

    @Test fun hiddenObjectsVehiclesHomesStayOut() {
        val b = Builds(objects = listOf(Obj("o", "Тест"), Obj("x", "Приклад", hidden = true)), categories = listOf(Category("work", "Робота")),
            expenses = listOf(Expense("e1", "2026-11-01", 100_000, catId = "work", objId = "o"), Expense("e2", "2026-11-02", 200_000, catId = "work", objId = "x")))
        assertEquals(setOf("builds:e1"), KSources.builds(b) { _, _ -> null }.map { it.ref }.toSet())
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.EV), Vehicle("h", "Старе", Kind.ICE, hidden = true, boughtOn = "2020-01-01", buyKop = 100)),
            records = listOf(Rec("r1", "v", "2026-11-02", 500, catId = "charge"), Rec("r2", "h", "2026-11-03", 700, catId = "service")))
        assertEquals(setOf("kolesa:r1"), KSources.kolesa(k) { _, _ -> null }.map { it.ref }.toSet())
        val o = Oseli(homes = listOf(Home("a", "Тестова", ua.wristhub.core.oseli.Kind.FLAT), Home("z", "Сховане", ua.wristhub.core.oseli.Kind.FLAT, hidden = true,
                capital = listOf(ua.wristhub.core.oseli.Capital("c", "2026-01-01", ua.wristhub.core.oseli.CapWhat.BUY, 1000)))),
            types = listOf(CType("g", "a", "Газ"), CType("w", "z", "Вода")), charges = listOf(Charge("c1", "g", "2026-10", 800, date = "2026-10-20"), Charge("c2", "w", "2026-10", 200, date = "2026-10-20")))
        assertEquals(setOf("oseli:c1"), KSources.oseli(o).map { it.ref }.toSet())
    }

    @Test fun kolesaPayAndWallets() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест-EV", Kind.EV)),
            wallets = listOf(ua.wristhub.core.kolesa.Wallet("w", "Тест-гаманець")),
            topups = listOf(ua.wristhub.core.kolesa.Topup("t", "w", "2026-11-01", 100000, pay = ua.wristhub.core.money.Pay.CARD)),
            records = listOf(Rec("r1", "v", "2026-11-02", 30000, catId = "charge", pay = ua.wristhub.core.money.Pay.WALLET, walletId = "w"),
                Rec("r2", "v", "2026-11-03", 20000, catId = "wash", pay = ua.wristhub.core.money.Pay.CASH)))
        val rs = KSources.kolesa(k, noUsd).associateBy { it.ref }
        assertTrue("kolesa:r1" !in rs)
        assertEquals(ua.wristhub.core.money.Pay.CASH, rs.getValue("kolesa:r2").pay)
        val t = rs.getValue("kolesa-topup:t")
        assertEquals(100000L, t.kop); assertEquals("transport.fuel", t.category); assertEquals("Колеса · поповнення · Тест-гаманець", t.title)
        assertEquals(ua.wristhub.core.money.Pay.CARD, t.pay); assertTrue(!t.capital); assertTrue(!t.monthOnly)
    }

    @Test fun buildsPayPassed() {
        val b = Builds(objects = listOf(Obj("o", "Тест")), categories = listOf(Category("work", "Робота")), expenses = listOf(Expense("e", "2026-08-01", 2000_00, catId = "work", objId = "o", pay = ua.wristhub.core.money.Pay.CASH)))
        assertEquals(ua.wristhub.core.money.Pay.CASH, KSources.builds(b, noUsd).single().pay)
    }

    @Test fun handTopupHasNoPayFromBankIsCard() {
        val k = Kolesa(wallets = listOf(ua.wristhub.core.kolesa.Wallet("w", "Тест")),
            topups = listOf(ua.wristhub.core.kolesa.Topup("h", "w", "2026-11-01", 100), ua.wristhub.core.kolesa.Topup("b", "w", "2026-11-01", 200, pay = ua.wristhub.core.money.Pay.CARD)))
        val rs = KSources.kolesa(k, noUsd).associateBy { it.ref }
        assertEquals(null, rs.getValue("kolesa-topup:h").pay); assertEquals(ua.wristhub.core.money.Pay.CARD, rs.getValue("kolesa-topup:b").pay)
    }

    @Test fun startupStageIsCapital() {
        val b = Builds(objects = listOf(Obj("o", "Тест")), categories = listOf(Category("work", "Робота")),
            stages = listOf(Stage("s1", "o", "Перший ремонт", startup = true), Stage("s2", "o", "Пізніше")),
            expenses = listOf(Expense("e1", "2026-02-01", 100_00, catId = "work", stageId = "s1"), Expense("e2", "2026-08-01", 100_00, catId = "work", stageId = "s2")))
        val rs = KSources.builds(b, noUsd).associateBy { it.ref }
        assertTrue(rs.getValue("builds:e1").capital); assertTrue(!rs.getValue("builds:e2").capital)
    }

    @Test fun carSaleIsACapitalInflowRecord() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.ICE, soldOn = "2026-06-10", soldKop = 300_000_00)))
        val s = KSources.kolesa(k, noUsd).single { it.ref == "kolesa-sale:v" }
        assertTrue(s.inflow && s.capital); assertEquals(300_000_00L, s.kop); assertEquals("2026-06-10", s.date)
    }

    @Test fun recordsAfterASaleStayOutOfKoshel() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.ICE, soldOn = "2026-06-10")),
            records = listOf(Rec("a", "v", "2026-06-01", 100, catId = "fuel"), Rec("b", "v", "2026-06-20", 100, catId = "fuel")))
        assertEquals(setOf("kolesa:a"), KSources.kolesa(k, noUsd).filter { it.ref.startsWith("kolesa:") }.map { it.ref }.toSet())
    }
}
