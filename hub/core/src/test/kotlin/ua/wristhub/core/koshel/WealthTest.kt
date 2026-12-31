package ua.wristhub.core.koshel

import ua.wristhub.core.builds.Defaults
import ua.wristhub.core.builds.Obj
import ua.wristhub.core.kolesa.Kind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Vehicle
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Oseli
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WealthTest {
    private val today = "2026-12-27"
    private val usd = { c: Long -> c * 40 } // fictional 40 ₴/$
    private val noRate = { _: Long -> null as Long? }
    private fun w(k: Koshel, kol: Kolesa? = null, b: ua.wristhub.core.builds.Builds? = null, o: Oseli? = null, rate: (Long) -> Long? = usd) =
        KWealth.compute(k, kol, b, o, today, rate)
    private fun mono(id: String, bal: Long, limit: Long = 0, cur: Int = 980, reserve: Boolean = true, own: Boolean = true) =
        Account(id, Bank.MONO, "Моно $id", cur, own, balance = bal, creditLimit = limit, balanceAt = 1, reserve = reserve)

    @Test fun creditDebtLowersLiquid() {
        val r = w(Koshel(accounts = listOf(mono("a", 10_000_00), mono("c", 4_000_00, limit = 10_000_00))))
        assertEquals(10_000_00L - 6_000_00L, r.liquidKop)
    }
    @Test fun jarAndHandAssetCounted() {
        val k = Koshel(jars = listOf(Jar("j", "Тест-банка", balance = 2_000_00)),
            assets = listOf(Asset("s", "Готівка", AssetKind.CASH, "USD", listOf(AssetValue("2026-12-01", 100_00)))))
        assertEquals(2_000_00L + 4_000_00L, w(k).liquidKop)
    }
    @Test fun setAsideStaysInWealthNotInReserves() {
        val r = w(Koshel(accounts = listOf(mono("a", 1_000_00, reserve = false)), jars = listOf(Jar("j", "Ціль", balance = 500_00, reserve = false))))
        assertEquals(1_500_00L, r.liquidKop); assertEquals(0L, r.reserveKop); assertTrue(r.liquid.all { it.counted && !it.reserve })
    }
    @Test fun debtCountsInReservesEvenSetAside() {
        val r = w(Koshel(accounts = listOf(mono("a", 10_000_00), mono("c", 7_000_00, limit = 10_000_00, reserve = false))))
        assertEquals(7_000_00L, r.reserveKop); assertEquals(7_000_00L, r.liquidKop)
    }
    @Test fun euroAccountsAndJarsAtTheEuroRate() {
        val k = Koshel(accounts = listOf(mono("e", 100_00, cur = 978)), jars = listOf(Jar("j", "Євро-банка", 978, balance = 10_00)))
        val r = KWealth.compute(k, null, null, null, today, usd, eurKop = { c -> c * 50 })
        assertEquals(listOf(5_000_00L, 500_00L), r.liquid.map { it.kop }); assertEquals(5_500_00L, r.liquidKop)
        assertEquals(listOf("€ 100", "€ 10"), r.liquid.map { it.native }); assertEquals(0L, r.usdCents)
    }
    @Test fun eurListedWithoutRate() {
        val l = w(Koshel(accounts = listOf(mono("e", 100_00, cur = 978)))).liquid.single()
        assertNull(l.kop); assertTrue(!l.counted)
    }
    @Test fun notOwnAccountsAndPrivatCardsAreNotLiquidLines() {
        val k = Koshel(accounts = listOf(mono("x", 100_00, own = false), Account("p", Bank.PRIVAT, "Приват")))
        assertTrue(w(k).liquid.isEmpty())
    }
    @Test fun objectsByEstimate() {
        val kol = Kolesa(vehicles = listOf(Vehicle("v", "Седан", Kind.EV, estUsdCents = 10_000_00, estOn = "2026-12-01"),
            Vehicle("s", "Старий", Kind.ICE, soldOn = "2025-01-01", estKop = 1), Vehicle("h", "Схований", Kind.ICE, hidden = true, estKop = 1)))
        val o = Oseli(homes = listOf(Home("d", "Дім", ua.wristhub.core.oseli.Kind.HOUSE, estKop = 2_000_000_00, estOn = "2026-12-01"),
            Home("r", "Орендована", ua.wristhub.core.oseli.Kind.RENTED, estKop = 1)))
        val b = Defaults.empty().copy(objects = listOf(Obj("f", "Квартира", estUsdCents = 50_000_00, estOn = "2026-11-01")))
        val r = w(Koshel(), kol, b, o)
        assertEquals(setOf("Седан", "Дім", "Квартира"), r.illiquid.map { it.name }.toSet())
        assertEquals(400_000_00L + 2_000_000_00L + 2_000_000_00L, r.illiquidKop)
    }
    @Test fun noEstimateNotCounted() {
        val r = w(Koshel(), Kolesa(vehicles = listOf(Vehicle("v", "Седан", Kind.EV))))
        val l = r.illiquid.single(); assertNull(l.kop); assertTrue(!l.counted); assertEquals(0L, r.illiquidKop)
    }
    @Test fun usdEstimateWithoutRateNotCounted() {
        val r = w(Koshel(), Kolesa(vehicles = listOf(Vehicle("v", "Седан", Kind.EV, estUsdCents = 100_00, estOn = "2026-12-01"))), rate = noRate)
        assertTrue(!r.illiquid.single().counted); assertEquals(0L, r.illiquidKop)
    }
    @Test fun staleFlags() {
        val k = Koshel(assets = listOf(Asset("s", "Депозит", AssetKind.DEPOSIT, values = listOf(AssetValue("2026-09-27", 1)))))
        assertTrue(w(k).liquid.single().stale)
        assertTrue(!w(Koshel(assets = listOf(Asset("s", "Депозит", AssetKind.DEPOSIT, values = listOf(AssetValue("2026-09-28", 1)))))).liquid.single().stale)
        val kol = Kolesa(vehicles = listOf(Vehicle("v", "Седан", Kind.EV, estKop = 1, estOn = "2026-06-27")))
        assertTrue(w(Koshel(), kol).illiquid.single().stale)
    }
    @Test fun doublesAcrossApps() {
        val o = Oseli(homes = listOf(Home("g", "Тест-гараж", ua.wristhub.core.oseli.Kind.OTHER, estKop = 1)))
        val b = Defaults.empty().copy(objects = listOf(Obj("g2", "тест-гараж", estKop = 1)))
        assertEquals(setOf("тест-гараж"), w(Koshel(), null, b, o).doubles)
    }
    @Test fun snapshotReplacesOnlyCurrentMonth() {
        val k = Koshel(wealth = listOf(WealthSnap("2026-11", 1, 1), WealthSnap("2026-12", 5, 5)))
        val r = Wealth(listOf(WealthLine("x", "x", "mono", 300, "", null, false, true, true)), emptyList())
        val s = KWealth.snapshot(k, r, today).wealth
        assertEquals(listOf(WealthSnap("2026-11", 1, 1), WealthSnap("2026-12", 300, 0, basis = KWealth.BASIS)), s)
        assertEquals(listOf("2026-11", "2026-12", "2027-01"), KWealth.snapshot(Koshel(wealth = s), r, "2027-01-02").wealth.map { it.month })
    }
    @Test fun changeAgainstPreviousMonth() {
        val k = Koshel(wealth = listOf(WealthSnap("2026-11", 100, 50), WealthSnap("2026-12", 120, 80)))
        assertEquals(50L, KWealth.change(k, today)); assertNull(KWealth.change(Koshel(wealth = listOf(WealthSnap("2026-12", 1, 1))), today))
    }

    private fun atm(id: String, date: String, kop: Long, orig: Long? = null) = BankOp(id, "m", 0, date, kop, origAmount = orig, origCurrency = orig?.let { 840 },
        description = "Банкомат", mcc = 6011, source = Bank.MONO)
    private fun spent(date: String, kop: Long) = Entry("builds:$date", date.take(7), date, -kop, "renovation.all", "renovation", "builds", false, false, "Будови")

    @Test fun pocketValueFollowsInflowsAndCashSpending() {
        val k = Koshel(ops = listOf(atm("a", "2026-11-30", -500_00), atm("b", "2026-12-05", -1_000_00)), marks = listOf(OpMark("a", pocket = "p"), OpMark("b", pocket = "p")),
            assets = listOf(Asset("p", "Кишеня", AssetKind.CASH, values = listOf(AssetValue("2026-12-01", 2_000_00)))))
        val line = KWealth.compute(k, null, null, null, today, usd, fromPocket = listOf(spent("2026-12-10", 300_00), spent("2026-11-20", 50_00))).liquid.single()
        assertEquals(2_000_00L + 1_000_00L - 300_00L, line.kop)
    }

    @Test fun pocketWithoutTypedValueStartsAtZero() {
        val k = Koshel(ops = listOf(atm("a", "2026-12-05", -1_000_00)), marks = listOf(OpMark("a", pocket = "p")),
            assets = listOf(Asset("p", "Кишеня", AssetKind.CASH)))
        val line = KWealth.compute(k, null, null, null, today, usd).liquid.single()
        assertEquals(1_000_00L, line.kop); assertTrue(line.counted)
    }

    @Test fun dollarPocketTakesDollars() {
        val k = Koshel(ops = listOf(atm("a", "2026-12-05", -4_000_00, orig = -100_00)), marks = listOf(OpMark("a", pocket = "p")),
            assets = listOf(Asset("p", "Долари", AssetKind.CASH, "USD", listOf(AssetValue("2026-12-01", 50_00)))))
        val line = KWealth.compute(k, null, null, null, today, usd, fromPocket = listOf(spent("2026-12-10", 300_00))).liquid.single()
        assertEquals(150_00L * 40, line.kop)
    }

    @Test fun aHomePastItsEndIsNotInWealth() {
        val o = Oseli(homes = listOf(Home("a", "Продана", ua.wristhub.core.oseli.Kind.FLAT, until = "2026-11", estKop = 1_000_00),
            Home("b", "Ця", ua.wristhub.core.oseli.Kind.FLAT, until = "2026-12", estKop = 2_000_00)))
        assertEquals(listOf("Ця"), w(Koshel(), o = o).illiquid.map { it.name })
    }

    @Test fun creditRestIsADebtAndBuildDealsAreCommitments() {
        val kol = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.ICE)),
            deals = listOf(ua.wristhub.core.kolesa.KDeal("d", "v", "Кредит", catId = "credit", totalKop = 100_000_00)),
            records = listOf(ua.wristhub.core.kolesa.Rec("r", "v", "2026-11-01", 30_000_00, catId = "credit", dealId = "d")))
        val b = ua.wristhub.core.builds.Builds(objects = listOf(Obj("o", "Тест")), categories = listOf(ua.wristhub.core.builds.Category("work", "Робота")),
            deals = listOf(ua.wristhub.core.builds.Deal("bd", "Підрядник", objId = "o", catId = "work", totalKop = 50_000_00)))
        val r = w(Koshel(), kol = kol, b = b)
        val debt = r.liquid.single { it.ref == "kolesa-deal:d" }
        assertEquals(-70_000_00L, debt.kop); assertTrue(debt.counted)
        val dealLine = r.liquid.single { it.ref == "builds-deal:bd" }
        assertEquals(-50_000_00L, dealLine.kop); assertTrue(!dealLine.counted)
        assertEquals(-70_000_00L, r.liquidKop)
    }

    @Test fun aPaidOffCreditIsNoLine() {
        val kol = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.ICE)),
            deals = listOf(ua.wristhub.core.kolesa.KDeal("d", "v", "Кредит", catId = "credit", totalKop = 100_00)),
            records = listOf(ua.wristhub.core.kolesa.Rec("r", "v", "2026-11-01", 100_00, catId = "credit", dealId = "d")))
        assertTrue(w(Koshel(), kol = kol).liquid.none { it.ref.startsWith("kolesa-deal:") })
    }

    @Test fun aCarCreditIsOutOfTheReserves() {
        val kol = Kolesa(vehicles = listOf(Vehicle("v", "Тест-авто", Kind.ICE)),
            deals = listOf(ua.wristhub.core.kolesa.KDeal("d", "v", "Кредит", catId = "credit", totalKop = 100_000_00)))
        val r = w(Koshel(accounts = listOf(mono("a", 10_000_00))), kol = kol)
        assertEquals(10_000_00L, r.reserveKop); assertEquals(10_000_00L - 100_000_00L, r.liquidKop)
    }

    @Test fun noMonthChangeAcrossACountingChange() {
        val k = Koshel(wealth = listOf(WealthSnap("2026-11", 100_00, 0), WealthSnap("2026-12", 50_00, 0, basis = KWealth.BASIS)))
        assertNull(KWealth.change(k, today))
        val k2 = Koshel(wealth = listOf(WealthSnap("2026-11", 100_00, 0, basis = KWealth.BASIS), WealthSnap("2026-12", 50_00, 0, basis = KWealth.BASIS)))
        assertEquals(-50_00L, KWealth.change(k2, today))
    }

    @Test fun dollarLinesCarryTheirDollarsAndTheSnapshotItsRate() {
        val r = w(Koshel(accounts = listOf(mono("u", 100_00, cur = 840)), assets = listOf(Asset("s", "Долари", AssetKind.CASH, "USD", listOf(AssetValue("2026-12-01", 50_00))))))
        assertEquals(150_00L, r.usdCents)
        val snap = KWealth.snapshot(Koshel(), r, today, rate = 40.0).wealth.single()
        assertEquals(150_00L, snap.usdCents); assertEquals(40.0, snap.rate)
    }

    @Test fun monthChangeSplitsOutTheCurrency() {
        val k = Koshel(wealth = listOf(WealthSnap("2026-11", 4_000_00, 0, basis = KWealth.BASIS, usdCents = 100_00, rate = 40.0),
            WealthSnap("2026-12", 4_300_00, 0, basis = KWealth.BASIS, usdCents = 100_00, rate = 42.0)))
        assertEquals(300_00L to 200_00L, KWealth.changeSplit(k, today))
    }

    @Test fun aFopAccountsBalanceComesFromItsOperations() {
        val acc = Account("fop:UA1", Bank.PRIVAT, "ФОП ••0001 USD", 840, fop = true)
        val ops = listOf(BankOp("a", "fop:UA1", 0, "2026-12-01", 40_000_00, origAmount = 1_000_00, origCurrency = 840, description = "x", source = Bank.PRIVAT),
            BankOp("b", "fop:UA1", 0, "2026-12-02", -16_000_00, origAmount = -400_00, origCurrency = 840, description = "y", source = Bank.PRIVAT))
        val line = w(Koshel(accounts = listOf(acc), ops = ops)).liquid.single()
        assertEquals(600_00L * 40, line.kop); assertEquals(600_00L, line.usdCents)
    }
}
