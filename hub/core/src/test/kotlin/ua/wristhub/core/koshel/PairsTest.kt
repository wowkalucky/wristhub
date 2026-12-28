package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PairsTest {
    private fun op(id: String, date: String, kop: Long) = BankOp(id, "a", 0, date, kop, description = "Тест", source = Bank.MONO)
    private fun rec(ref: String, date: String, kop: Long, monthOnly: Boolean = false, capital: Boolean = false, group: String? = null) =
        AppRecord(ref, ref.substringBefore(':').substringBefore('-'), date, monthOnly, kop, "transport.fuel", "запис", capital, group)
    private val today = "2026-12-24"

    @Test fun exactPairWithin3Days() {
        val p = KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-05", -50000))), listOf(rec("kolesa:r", "2026-11-03", 50000)), today)
        assertEquals("kolesa:r", p.byOp.getValue("o").ref); assertTrue(p.unpaired.isEmpty())
    }

    @Test fun tolerance1PercentMax20() {
        assertEquals(1, KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-05", -50400))), listOf(rec("kolesa:r", "2026-11-05", 50000)), today).byOp.size)
        assertEquals(0, KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-05", -1_000_000 - 2500))), listOf(rec("kolesa:r", "2026-11-05", 1_000_000)), today).byOp.size)
    }

    @Test fun fourDaysNoPair() {
        val p = KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-09", -50000))), listOf(rec("kolesa:r", "2026-11-05", 50000)), today)
        assertTrue(p.byOp.isEmpty()); assertEquals(listOf("kolesa:r"), p.unpaired.map { it.ref })
    }

    @Test fun ambiguousGoesDoubtful() {
        val p = KPairs.pair(Koshel(ops = listOf(op("o1", "2026-11-05", -50000), op("o2", "2026-11-06", -50000))), listOf(rec("kolesa:r", "2026-11-05", 50000)), today)
        assertTrue(p.byOp.isEmpty()); assertEquals(1, p.doubtful.size); assertEquals(2, p.doubtful.single().second.size); assertTrue(p.unpaired.isEmpty())
    }

    @Test fun confirmedLinkWins() {
        val k = Koshel(ops = listOf(op("o1", "2026-11-05", -50000), op("o2", "2026-11-06", -50000)), links = listOf(Link("o2", "kolesa:r", true)))
        assertEquals("kolesa:r", KPairs.pair(k, listOf(rec("kolesa:r", "2026-11-05", 50000)), today).byOp.getValue("o2").ref)
    }

    @Test fun rejectedNeverPairs() {
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -50000)), links = listOf(Link("o", "kolesa:r", false)))
        val p = KPairs.pair(k, listOf(rec("kolesa:r", "2026-11-05", 50000)), today)
        assertTrue(p.byOp.isEmpty()); assertEquals(1, p.unpaired.size)
    }

    @Test fun unpairedAfter7Days() {
        val p = KPairs.pair(Koshel(), listOf(rec("kolesa:old", "2026-12-10", 1000), rec("kolesa:new", "2026-12-20", 1000)), today)
        assertEquals(listOf("kolesa:old"), p.unpaired.map { it.ref })
    }

    @Test fun oseliPaidNextMonth() {
        val p = KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-18", -80000))), listOf(rec("oseli:c", "2026-10-01", 80000, monthOnly = true)), today)
        assertEquals("oseli:c", p.byOp.getValue("o").ref)
    }

    @Test fun oseliUnpairedOnlyAfterNextMonth() {
        val p = KPairs.pair(Koshel(), listOf(rec("oseli:c", "2026-11-01", 80000, monthOnly = true), rec("oseli:d", "2026-10-01", 1000, monthOnly = true)), today)
        assertEquals(listOf("oseli:d"), p.unpaired.map { it.ref })
    }

    @Test fun oseliMonthGroupPairsAndMembersNotUnpaired() {
        val k = Koshel(ops = listOf(op("o", "2026-11-10", -100000)))
        val g = "oseli-month:h:2026-10"
        val recs = listOf(rec("oseli:c1", "2026-10-01", 80000, true, group = g), rec("oseli:c2", "2026-10-01", 20000, true, group = g), rec(g, "2026-10-01", 100000, true))
        val p = KPairs.pair(k, recs, today)
        assertEquals("oseli-month:h:2026-10", p.byOp.getValue("o").ref)
        assertTrue(p.unpaired.isEmpty())
    }

    @Test fun groupRecordNeverUnpaired() {
        val p = KPairs.pair(Koshel(), listOf(rec("oseli:c1", "2026-09-01", 80000, true, group = "oseli-month:h:2026-09"), rec("oseli-month:h:2026-09", "2026-09-01", 80000, true)), today)
        assertEquals(listOf("oseli:c1"), p.unpaired.map { it.ref })
    }

    @Test fun sameMonthlySumPairsInOrder() {
        val k = Koshel(ops = listOf(op("o10", "2026-10-10", -30000), op("o11", "2026-11-10", -30000), op("o12", "2026-12-10", -30000)))
        val recs = listOf(rec("oseli:oct", "2026-10-01", 30000, true), rec("oseli:nov", "2026-11-01", 30000, true))
        val p = KPairs.pair(k, recs, today)
        assertEquals("oseli:oct", p.byOp.getValue("o10").ref); assertEquals("oseli:nov", p.byOp.getValue("o11").ref)
        assertTrue(p.doubtful.isEmpty())
    }

    @Test fun doubtfulGroupMembersNotCounted() {
        val g = "oseli-month:h:2026-09"
        val k = Koshel(ops = listOf(op("o1", "2026-09-10", -100000), op("o2", "2026-10-05", -100000)))
        val recs = listOf(rec("oseli:a", "2026-09-01", 80000, true, group = g), rec("oseli:b", "2026-09-01", 20000, true, group = g), rec(g, "2026-09-01", 100000, true))
        val p = KPairs.pair(k, recs, today)
        assertTrue(p.unpaired.none { it.group == g })
    }

    private fun opD(id: String, date: String, kop: Long, desc: String) = BankOp(id, "a", 0, date, kop, description = desc, source = Bank.PRIVAT)

    @Test fun severalPaymentsMakeOneMonthlyRecord() {
        // Rent of 12 000 paid as two card transfers of 6 000 + 0.5 % fee.
        val ops = listOf(opD("x", "2026-11-17", -603000, "На картку"), opD("y", "2026-11-28", -603000, "На картку"), opD("z", "2026-11-20", -603000, "Сільпо"))
        val p = KPairs.pair(Koshel(ops = ops), listOf(rec("oseli:rent", "2026-11-01", 1_200_000, monthOnly = true)), today)
        assertEquals(setOf("x", "y"), p.byOp.keys); assertTrue(p.unpaired.isEmpty())
    }

    @Test fun paymentsOfDifferentPayeesDoNotAddUp() {
        val ops = listOf(opD("x", "2026-11-17", -600000, "На картку"), opD("y", "2026-11-28", -603000, "Сільпо"))
        assertTrue(KPairs.pair(Koshel(ops = ops), listOf(rec("oseli:rent", "2026-11-01", 1_200_000, monthOnly = true)), today).byOp.isEmpty())
    }

    @Test fun severalPaymentsOnlyForMonthlyRecords() {
        val ops = listOf(opD("x", "2026-11-05", -25000, "АЗС"), opD("y", "2026-11-05", -25000, "АЗС"))
        assertTrue(KPairs.pair(Koshel(ops = ops), listOf(rec("kolesa:r", "2026-11-05", 50000)), today).byOp.isEmpty())
    }

    @Test fun ownTransferNeverPairsWithARecord() {
        val own = BankOp("o", "a", 0, "2026-11-05", -100000, description = "На свою картку *1234", bankCategory = "Переказ на свою картку", source = Bank.PRIVAT)
        val p = KPairs.pair(Koshel(ops = listOf(own)), listOf(rec("kolesa:r", "2026-11-04", 100000)), today)
        assertTrue(p.byOp.isEmpty()); assertEquals(listOf("kolesa:r"), p.unpaired.map { it.ref })
    }

    @Test fun cashNeverPairs() {
        val r = rec("builds:e", "2026-11-05", 50000).copy(pay = ua.wristhub.core.money.Pay.CASH)
        val p = KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-05", -50000))), listOf(r), today)
        assertTrue(p.byOp.isEmpty()); assertTrue(p.unpaired.isEmpty()); assertTrue(p.doubtful.isEmpty())
        assertEquals(listOf("builds:e"), p.cash.map { it.ref })
    }

    @Test fun unpairedCardIsMissingNotSpending() {
        val r = rec("kolesa:r", "2026-11-05", 50000).copy(pay = ua.wristhub.core.money.Pay.CARD)
        val p = KPairs.pair(Koshel(), listOf(r), today)
        assertTrue(p.unpaired.isEmpty()); assertEquals(listOf("kolesa:r"), p.missing.map { it.ref })
    }

    @Test fun pairedCardIsNotMissing() {
        val r = rec("kolesa:r", "2026-11-05", 50000).copy(pay = ua.wristhub.core.money.Pay.CARD)
        val p = KPairs.pair(Koshel(ops = listOf(op("o", "2026-11-05", -50000))), listOf(r), today)
        assertEquals("kolesa:r", p.byOp.getValue("o").ref); assertTrue(p.missing.isEmpty())
    }

    @Test fun linkedCashRecordStaysPairedNotCash() {
        val r = rec("kolesa:r", "2026-11-05", 50000).copy(pay = ua.wristhub.core.money.Pay.CASH)
        val k = Koshel(ops = listOf(op("o", "2026-11-05", -50000)), links = listOf(Link("o", "kolesa:r", true)))
        val p = KPairs.pair(k, listOf(r), today)
        assertEquals("kolesa:r", p.byOp.getValue("o").ref); assertTrue(p.cash.isEmpty())
    }

    @Test fun inflowRecordPairsOnlyWithAnInflow() {
        val r = rec("kolesa-sale:v", "2026-06-10", 300_000_00).copy(inflow = true, capital = true)
        val p = KPairs.pair(Koshel(ops = listOf(op("out", "2026-06-10", -300_000_00), op("in", "2026-06-11", 300_000_00))), listOf(r), today)
        assertEquals(setOf("in"), p.byOp.keys); assertTrue(p.unpaired.isEmpty())
    }

    @Test fun unpairedInflowIsNeverSpending() {
        val r = rec("kolesa-sale:v", "2026-06-10", 300_000_00).copy(inflow = true, capital = true)
        assertTrue(KPairs.pair(Koshel(), listOf(r), today).unpaired.isEmpty())
    }

    @Test fun aFreshRecordWithoutAPairIsPendingNotHidden() {
        val r = rec("kolesa:r", "2026-12-22", 50000)
        val p = KPairs.pair(Koshel(), listOf(r), today)
        assertTrue(p.unpaired.isEmpty()); assertEquals(listOf("kolesa:r"), p.pending.map { it.ref })
    }
}
