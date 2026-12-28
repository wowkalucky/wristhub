package ua.wristhub.core.koshel

import ua.wristhub.core.money.Pay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CashTest {
    private val today = "2026-12-24"
    private fun atm(id: String, date: String, kop: Long) =
        BankOp(id, "m", java.time.LocalDate.parse(date).toEpochDay() * 86400, date, kop, description = "Банкомат", mcc = 6011, source = Bank.MONO)
    private fun cash(ref: String, date: String, kop: Long, cat: String = "renovation.all") =
        AppRecord(ref, "builds", date, false, kop, cat, "Будови · Тест · Робота", false, pay = Pay.CASH)
    private fun life(k: Koshel, recs: List<AppRecord>) = KLife.analyse(k, recs, today)
    private fun total(l: Life) = l.entries.sumOf { KLife.cost(it) }

    @Test fun cashRecordRefinesNearestEarlierWithdrawal() {
        val l = life(Koshel(ops = listOf(atm("a", "2026-10-01", -300000), atm("b", "2026-11-01", -200000))), listOf(cash("builds:e", "2026-11-10", 50000)))
        assertEquals(500000L, total(l))
        val byId = l.entries.associateBy { it.id }
        assertEquals(-150000L, byId.getValue("b").kop); assertEquals(-300000L, byId.getValue("a").kop)
        val part = byId.getValue("builds:e@b")
        assertEquals("renovation.all", part.category); assertEquals("2026-11-01", part.date); assertEquals(-50000L, part.kop)
        assertTrue(l.fromPocket.isEmpty())
    }

    @Test fun spillsToTheNextWithdrawalThenPocket() {
        val l = life(Koshel(ops = listOf(atm("a", "2026-10-20", -30000), atm("b", "2026-11-01", -20000))), listOf(cash("builds:e", "2026-11-10", 70000)))
        val byId = l.entries.associateBy { it.id }
        assertTrue("b" !in byId && "a" !in byId)
        assertEquals(-20000L, byId.getValue("builds:e@b").kop); assertEquals(-30000L, byId.getValue("builds:e@a").kop)
        val rest = byId.getValue("builds:e"); assertEquals(-20000L, rest.kop); assertEquals("2026-11-10", rest.date)
        assertEquals(listOf("builds:e"), l.fromPocket.map { it.id })
        assertEquals(70000L, total(l))
    }

    @Test fun olderThan60DaysIsNotUsed() {
        val l = life(Koshel(ops = listOf(atm("a", "2026-08-01", -30000))), listOf(cash("builds:e", "2026-11-10", 10000)))
        assertEquals(-30000L, l.entries.single { it.id == "a" }.kop)
        assertEquals(-10000L, l.entries.single { it.id == "builds:e" }.kop)
    }

    @Test fun laterWithdrawalIsNotUsed() {
        val l = life(Koshel(ops = listOf(atm("a", "2026-11-20", -30000))), listOf(cash("builds:e", "2026-11-10", 10000)))
        assertEquals(-30000L, l.entries.single { it.id == "a" }.kop)
    }

    @Test fun onlyTheRemainderOfAHandSplit() {
        val k = Koshel(ops = listOf(atm("a", "2026-11-01", -30000)), splits = listOf(Split("a", listOf(SplitPart("food.groceries", 25000)))))
        val l = life(k, listOf(cash("builds:e", "2026-11-10", 10000)))
        val byId = l.entries.associateBy { it.id }
        assertEquals(-5000L, byId.getValue("builds:e@a").kop); assertEquals(-5000L, byId.getValue("builds:e").kop)
        assertTrue("a" !in byId)
    }

    @Test fun pocketWithdrawalIsNotSpendingNorRefined() {
        val k = Koshel(ops = listOf(atm("a", "2026-11-01", -30000)), marks = listOf(OpMark("a", pocket = "p")))
        val l = life(k, listOf(cash("builds:e", "2026-11-10", 10000)))
        val a = l.entries.single { it.id == "a" }
        assertTrue(a.transfer); assertEquals("cash.pocket", a.category); assertEquals(-30000L, a.kop)
        assertEquals(10000L, total(l)); assertEquals(listOf("builds:e"), l.fromPocket.map { it.id })
    }
}
