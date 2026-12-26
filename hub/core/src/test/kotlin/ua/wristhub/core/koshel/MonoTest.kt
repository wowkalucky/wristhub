package ua.wristhub.core.koshel

import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MonoTest {
    private fun res(name: String) = javaClass.classLoader.getResource(name)!!.readText()
    private class Fake(vararg r: Pair<Int, String>) : HttpTransport {
        val reqs = mutableListOf<HttpReq>(); private val q = ArrayDeque(r.toList())
        override fun execute(req: HttpReq): Pair<Int, String> { reqs += req; return q.removeFirst() }
    }

    @Test fun clientInfoParses() {
        val f = Fake(200 to res("mono-client-info.json"))
        val c = MonoApi(f) { "tkn" }.clientInfo()
        assertEquals("Тест Тестович", c.name)
        assertEquals(listOf("accBlack", "accCredit", "accUsd"), c.accounts.map { it.id })
        assertEquals("444111******1234", c.accounts[0].mask); assertEquals(980, c.accounts[0].currency)
        assertTrue(c.accounts[0].sync); assertTrue(!c.accounts[2].sync) // non-hryvnia accounts start off
        assertEquals("https://api.monobank.ua/personal/client-info", f.reqs.single().url)
        assertEquals("tkn", f.reqs.single().headers["X-Token"])
    }

    @Test fun statementParsesSignsAndMcc() {
        val f = Fake(200 to res("mono-statement.json"))
        val ops = MonoApi(f) { "t" }.statement("accBlack", 1789900000, 1790100000)
        assertEquals("https://api.monobank.ua/personal/statement/accBlack/1789900000/1790100000", f.reqs.single().url)
        val o1 = ops.first { it.id == "op1" }
        assertEquals(-12345L, o1.kop); assertEquals(5411, o1.mcc); assertEquals("accBlack", o1.accountId); assertEquals(Bank.MONO, o1.source)
        assertEquals("2026-09-21", o1.date)
        val o2 = ops.first { it.id == "op2" }
        assertTrue(o2.hold); assertEquals(-1000L, o2.origAmount); assertEquals(840, o2.origCurrency); assertEquals(-41000L, o2.kop)
        val o3 = ops.first { it.id == "op3" }
        assertEquals("ТЕСТ ПЕРЕКАЗ", o3.counter); assertEquals("UA000000000000000000000000009", o3.counterIban); assertNull(o1.origCurrency)
    }

    @Test fun errors() {
        assertTrue(assertFailsWith<MonoError> { MonoApi(Fake(429 to "")) { "t" }.clientInfo() }.rateLimited)
        assertTrue(assertFailsWith<MonoError> { MonoApi(Fake(403 to "")) { "t" }.clientInfo() }.auth)
    }

    @Test fun windowsSplit31Days() {
        val w = MonoPlan.windows(0, 2_682_000L * 2 + 10)
        assertEquals(listOf(0L to 2_682_000L, 2_682_000L to 5_364_000L, 5_364_000L to 5_364_010L), w)
    }

    @Test fun pageWhen500() {
        val ops = (0 until 500).map { BankOp("x$it", "a", 1000L + it, "2026-01-01", -1, description = "", source = Bank.MONO) }
        assertEquals(0L to 999L, MonoPlan.next(ops, 0L to 5000L))
        assertNull(MonoPlan.next(ops.take(10), 0L to 5000L))
    }

    @Test fun mergeUpdatesHoldSameId() {
        val held = BankOp("op2", "a", 1, "2026-01-01", -41000, description = "Test", hold = true, source = Bank.MONO)
        val k = KMerge.ops(Koshel(ops = listOf(held)), listOf(held.copy(hold = false, kop = -41200), BankOp("n", "a", 2, "2026-01-01", -5, description = "", source = Bank.MONO)))
        assertEquals(2, k.ops.size); assertEquals(-41200L, k.ops.first { it.id == "op2" }.kop); assertTrue(!k.ops.first { it.id == "op2" }.hold)
    }

    @Test fun limiterWaits() {
        assertEquals(61_000L, Limiter.waitMs(10_000, 10_000))
        assertEquals(1_000L, Limiter.waitMs(10_000, 70_000))
        assertEquals(0L, Limiter.waitMs(10_000, 80_000))
        assertEquals(0L, Limiter.waitMs(0, 80_000))
    }

    @Test fun cancelledHoldDisappears() {
        val held = BankOp("h", "a", 100, "2026-01-01", -5000, description = "Готель", hold = true, source = Bank.MONO)
        val keep = BankOp("k", "a", 150, "2026-01-01", -100, description = "Кава", source = Bank.MONO)
        val other = BankOp("x", "b", 120, "2026-01-01", -7000, description = "Інше", hold = true, source = Bank.MONO)
        val k = KMerge.window(Koshel(ops = listOf(held, keep, other)), "a", 0, 1000, listOf(keep))
        assertEquals(setOf("k", "x"), k.ops.map { it.id }.toSet())
    }

    @Test fun clientInfoParsesBalancesAndJars() {
        val c = MonoApi(Fake(200 to res("mono-client-info.json"))) { "tkn" }.clientInfo()
        val credit = c.accounts.single { it.id == "accCredit" }
        assertEquals(5_000_000L, credit.balance); assertEquals(10_000_000L, credit.creditLimit); assertTrue(credit.balanceAt != null)
        val jar = c.jars.single(); assertEquals("Тест-банка", jar.title); assertEquals(1_234_500L, jar.balance); assertEquals(980, jar.currency)
    }
    @Test fun mergeBalancesKeepsOwnerFlags() {
        val k = Koshel(accounts = listOf(Account("accBlack", Bank.MONO, "Моно чорна", sync = false, reserve = false)), jars = listOf(Jar("jar1", "Стара", balance = 1, reserve = false)))
        val client = MonoClient("Т", listOf(Account("accBlack", Bank.MONO, "Інша назва", balance = 700, creditLimit = 0, balanceAt = 9)), listOf(Jar("jar1", "Тест-банка", balance = 500, at = 9), Jar("jar2", "Нова", balance = 300, at = 9)))
        val m = KMerge.balances(k, client, 9)
        val a = m.accounts.single(); assertEquals(700L, a.balance); assertEquals("Моно чорна", a.name); assertTrue(!a.sync); assertTrue(!a.reserve)
        assertEquals(listOf(500L, 300L), m.jars.map { it.balance }); assertTrue(!m.jars[0].reserve); assertTrue(m.jars[1].reserve); assertEquals("Тест-банка", m.jars[0].title)
    }

    @Test fun jarGoneFromTheBankIsEmptied() {
        val k = Koshel(jars = listOf(Jar("old", "Закрита", balance = 50_000_00, at = 1)))
        val m = KMerge.balances(k, MonoClient("Т", emptyList(), emptyList()), 9)
        assertEquals(0L, m.jars.single().balance); assertEquals(9L, m.jars.single().at)
    }
}
