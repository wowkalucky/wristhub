package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LifeCostTest {
    private val today = "2026-12-24"
    private var n = 0
    private fun op(date: String, kop: Long, mcc: Int? = 5411, acc: String = "m", desc: String = "Тест", src: Bank = Bank.MONO) =
        BankOp("o${n++}", acc, java.time.LocalDate.parse(date).toEpochDay() * 86400, date, kop, description = desc, mcc = mcc, source = src)
    private fun e(k: Koshel, recs: List<AppRecord> = emptyList()) = KLife.entries(k, recs, today)

    @Test fun windowTwelveFullMonths() {
        val w = KLife.window(today)
        assertEquals(12, w.size); assertEquals("2025-12", w.first()); assertEquals("2026-11", w.last())
    }

    @Test fun transfersAndCapitalExcluded() {
        val a = op("2026-11-02", -50000, acc = "m"); val b = op("2026-11-02", 50000, acc = "p")
        val cap = op("2026-11-03", -1_000_000)
        val k = Koshel(ops = listOf(a, b, cap, op("2026-11-04", -10000)), marks = listOf(OpMark(cap.id, capital = true)))
        val s = KLife.summary(e(k), KLife.window(today), today)
        assertEquals(10000L, s.avg); assertEquals(1_000_000L, s.capitalYear)
    }

    @Test fun pairedCountedOnce() {
        val o = op("2026-11-05", -50000, mcc = null)
        val r = AppRecord("kolesa:r", "kolesa", "2026-11-04", false, 50000, "transport.fuel", "Колеса · зарядка", false)
        val en = e(Koshel(ops = listOf(o)), listOf(r))
        assertEquals(1, en.size); assertEquals("transport.fuel", en.single().category); assertEquals("Колеса · зарядка", en.single().title)
    }

    @Test fun unpairedAppRecordCounted() {
        val r = AppRecord("kolesa:r", "kolesa", "2026-10-04", false, 30000, "transport.fuel", "Колеса · готівка", false)
        val en = e(Koshel(), listOf(r))
        assertEquals(listOf(-30000L), en.map { it.kop }); assertEquals("kolesa", en.single().source)
    }

    @Test fun pairedCapitalFollowsRecord() {
        val o = op("2026-11-05", -1_000_000, mcc = null)
        val r = AppRecord("builds:e", "builds", "2026-11-05", false, 1_000_000, "renovation.all", "Будови · придбання", true)
        assertTrue(e(Koshel(ops = listOf(o)), listOf(r)).single().capital)
    }


    @Test fun averageFromTheFirstMonthWithDataEmptyMonthsAreZero() {
        val k = Koshel(ops = listOf(op("2026-09-10", -30000), op("2026-11-10", -10000)))
        assertEquals(13333L, KLife.summary(e(k), KLife.window(today), today).avg)
    }

    @Test fun thisMonthVsAverage() {
        val k = Koshel(ops = listOf(op("2026-10-10", -10000), op("2026-11-10", -10000), op("2026-12-10", -15000)))
        val s = KLife.summary(e(k), KLife.window(today), today)
        assertEquals(15000L, s.thisMonth); assertEquals(50, s.vsAvgPct)
    }

    @Test fun incomeSeparate() {
        val k = Koshel(ops = listOf(op("2026-11-01", 3_000_000, mcc = null, desc = "Зарплата"), op("2026-11-02", -10000)))
        val s = KLife.summary(e(k), KLife.window(today), today)
        assertEquals(10000L, s.avg); assertEquals(3_000_000L, s.incomeAvg)
    }

    @Test fun manualCounted() {
        val k = Koshel(manual = listOf(Manual("m", "2026-11-03", -4000, "food.groceries")))
        assertEquals(listOf("manual"), e(k).map { it.source })
    }

    @Test fun groupsAndShares() {
        val k = Koshel(ops = listOf(op("2026-11-01", -30000, mcc = 5411), op("2026-11-02", -10000, mcc = 5541)))
        assertEquals(mapOf("food" to 30000L, "transport" to 10000L), KLife.byGroup(e(k), KLife.window(today)))
    }

    @Test fun grewFindsRise() {
        val k = Koshel(ops = listOf(op("2026-10-01", -10000, mcc = 5812), op("2026-11-01", -40000, mcc = 5812), op("2026-11-02", -10000, mcc = 5411), op("2026-10-02", -10000, mcc = 5411)))
        assertEquals("fun.cafe", KLife.grew(e(k), "2026-11", KLife.window(today)).first().first)
    }

    @Test fun biggestOfMonth() {
        val k = Koshel(ops = listOf(op("2026-11-01", -100), op("2026-11-02", -900), op("2026-11-03", -500)))
        assertEquals(listOf(-900L, -500L), KLife.biggest(e(k), "2026-11", 2).map { it.kop })
    }

    @Test fun coveragePerBank() {
        val k = Koshel(ops = listOf(op("2026-10-01", -1, src = Bank.PRIVAT, acc = "p"), op("2026-11-01", -1, src = Bank.PRIVAT, acc = "p"), op("2026-11-01", -1)))
        assertEquals(mapOf(Bank.PRIVAT to 2, Bank.MONO to 1), KLife.coverage(k))
    }

    @Test fun categoryAverageOverAllMonthsWithData() {
        val k = Koshel(ops = listOf(op("2026-10-01", -10000, mcc = 5411), op("2026-11-01", -10000, mcc = 5411), op("2026-11-02", -19900, mcc = 4899)))
        val en = e(k)
        assertEquals(KLife.byGroup(en, KLife.window(today))["comm"], KLife.byCategory(en, "comm", KLife.window(today)).values.sum())
    }

    @Test fun ignoredStaysListedButNotCounted() {
        val o = op("2026-11-05", -1000)
        val en = e(Koshel(ops = listOf(o), marks = listOf(OpMark(o.id, ignored = true))))
        assertEquals(1, en.size); assertTrue(en.single().ignored)
        assertEquals(0L, KLife.summary(en, KLife.window(today), today).avg)
    }

    @Test fun cashWithdrawalIsItsOwnGroupAndCounted() {
        val k = Koshel(ops = listOf(op("2026-11-05", -100000, mcc = 6011), op("2026-11-06", -10000, mcc = 5411)))
        val g = KLife.byGroup(e(k), KLife.window(today))
        assertEquals(100000L, g["cash"]); assertEquals(110000L, KLife.summary(e(k), KLife.window(today), today).avg)
    }

    @Test fun fundSplitMovesPartsOutOfTheFund() {
        val cash = op("2026-11-05", -100000, mcc = 4829, desc = "Переказ дружині")
        val k = Koshel(ops = listOf(cash), splits = listOf(Split(cash.id, listOf(SplitPart("kids.all", 20000, "гурток"), SplitPart("food.groceries", 30000)))))
        val en = e(k)
        assertEquals(setOf(-50000L, -20000L, -30000L), en.map { it.kop }.toSet())
        val g = KLife.byGroup(en, KLife.window(today))
        assertEquals(50000L, g["people"]); assertEquals(20000L, g["kids"]); assertEquals(30000L, g["food"])
        assertEquals(100000L, KLife.summary(en, KLife.window(today), today).avg)
        assertTrue(en.any { it.title.contains("гурток") })
    }

    @Test fun splitNeverExceedsTheOperation() {
        val o = op("2026-11-05", -10000, mcc = 6011)
        val k = Koshel(ops = listOf(o), splits = listOf(Split(o.id, listOf(SplitPart("kids.all", 25000)))))
        assertEquals(10000L, KLife.summary(e(k), KLife.window(today), today).avg)
        assertTrue(e(k).none { it.kop > 0 })
    }

    // Performance: one pass gives the entries and the pairing the screens also need (no second KPairs.pair).
    @Test fun analyseGivesEntriesAndPairing() {
        val o = op("2026-11-05", -50000, mcc = null)
        val r = AppRecord("kolesa:r", "kolesa", "2026-11-04", false, 50000, "transport.fuel", "Колеса · зарядка", false)
        val k = Koshel(ops = listOf(o, op("2026-11-06", -700)))
        val a = KLife.analyse(k, listOf(r), today)
        assertEquals(e(k, listOf(r)), a.entries)
        assertEquals(KPairs.pair(k, listOf(r), today), a.pairing)
    }

    @Test fun grossAddsCapitalNetOfSales() {
        val spend = op("2026-11-04", -10000)
        val buy = op("2026-10-03", -1_000_000, mcc = null); val sale = op("2026-11-10", 400_000, mcc = null)
        val k = Koshel(ops = listOf(spend, buy, sale), marks = listOf(OpMark(buy.id, capital = true), OpMark(sale.id, capital = true)))
        val s = KLife.summary(e(k), KLife.window(today), today)
        assertEquals(1_000_000L, s.capitalYear); assertEquals(400_000L, s.capitalIn); assertEquals(0L, s.incomeAvg)
        assertEquals(10000L + 1_000_000L - 400_000L, s.grossYear)
    }

    @Test fun aShopRefundLowersItsCategoryAndIsNoIncome() {
        val buy = op("2026-11-04", -50000, mcc = 5411); val refund = op("2026-11-06", 20000, mcc = 5411)
        val en = e(Koshel(ops = listOf(buy, refund)))
        val r = en.single { it.id == refund.id }
        assertEquals(EntryKind.REDUCTION, r.kind); assertEquals("food", r.group)
        val s = KLife.summary(en, KLife.window(today), today)
        assertEquals(30000L, s.avg); assertEquals(0L, s.incomeAvg)
    }

    @Test fun moneyFromPeopleStaysIncome() {
        val gift = op("2026-11-06", 20000, mcc = 4829)
        assertEquals(20000L, KLife.summary(e(Koshel(ops = listOf(gift, op("2026-11-04", -100, mcc = 5411)))), KLife.window(today), today).incomeAvg)
    }

    @Test fun ownJarTopUpIsATransfer() {
        val top = op("2026-11-06", -100000, mcc = 4829, desc = "Поповнення «Відпустка»")
        val k = Koshel(ops = listOf(top), jars = listOf(Jar("j", "Відпустка")))
        val en = e(k).single()
        assertTrue(en.transfer); assertEquals("transfer.own", en.category)
    }

    @Test fun transitInflowAndItsPaymentLeaveTheCounts() {
        val inc = op("2026-11-06", 500000, mcc = 4829); val out = op("2026-11-07", -450000, mcc = 4829); val food = op("2026-11-08", -10000, mcc = 5411)
        val k = Koshel(ops = listOf(inc, out, food), marks = listOf(OpMark(inc.id, transit = true), OpMark(out.id, transitFor = inc.id)))
        val en = e(k)
        assertTrue(en.filter { it.id != food.id }.all { it.transfer && it.category == "transfer.transit" })
        val s = KLife.summary(en, KLife.window(today), today)
        assertEquals(10000L, s.avg); assertEquals(0L, s.incomeAvg)
    }

    @Test fun aPairedCarSaleIsCapitalNotARefund() {
        val sale = op("2026-11-10", 400_000, mcc = 4829)
        val rec = AppRecord("kolesa-sale:v", "kolesa", "2026-11-10", false, 400_000, "transport.service", "Колеса · продаж", true, inflow = true)
        val en = e(Koshel(ops = listOf(sale, op("2026-11-04", -10000))), listOf(rec))
        val s = KLife.summary(en, KLife.window(today), today)
        assertEquals(10000L, s.avg); assertEquals(400_000L, s.capitalIn); assertEquals(10000L - 400_000L, s.grossYear)
    }

    @Test fun anInflowNamedLikeAShopWithoutItsCodeStaysIncome() {
        val payout = op("2026-11-06", 20000, mcc = null, desc = "OLX виплата")
        val k = Koshel(ops = listOf(payout, op("2026-11-04", -100, mcc = 5411)), rules = listOf(Rule(KClassify.norm("OLX виплата"), "shopping.all")))
        assertEquals(20000L, KLife.summary(e(k), KLife.window(today), today).incomeAvg)
    }

    @Test fun anOwnJarPayoutIsATransfer() {
        val out = op("2026-11-06", 100000, mcc = 4829, desc = "Виплата банки «Відпустка»")
        assertTrue(e(Koshel(ops = listOf(out))).single().transfer)
    }

    @Test fun theOwnersUnmarkBeatsAJarTransfer() {
        val top = op("2026-11-06", -100000, mcc = 4829, desc = "Поповнення «Відпустка»")
        val k = Koshel(ops = listOf(top), jars = listOf(Jar("j", "Відпустка")), marks = listOf(OpMark(top.id, transfer = false)))
        assertTrue(!e(k).single().transfer)
    }

    @Test fun aPaymentOfAnUnmarkedTransitCountsAgain() {
        val inc = op("2026-11-06", 500000, mcc = 4829); val out = op("2026-11-07", -450000, mcc = 4829)
        val k = Koshel(ops = listOf(inc, out), marks = listOf(OpMark(out.id, transitFor = inc.id)))
        assertTrue(!e(k).single { it.id == out.id }.transfer)
    }
}
