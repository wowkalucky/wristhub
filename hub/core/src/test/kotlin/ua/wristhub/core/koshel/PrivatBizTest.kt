package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrivatBizTest {
    private fun rows(n: String) = Xls.rows(javaClass.getResource("/$n")!!.readBytes())

    @Test fun aDollarAccountsOperationsCarryHryvniasAndDollars() {
        val r = PrivatBizParse.ops(rows("fop-usd.xls"))
        val a = r.accounts.single()
        assertEquals("fop:UA000000000000000000000000001", a.id); assertEquals(840, a.currency); assertTrue(a.fop && a.own)
        val pay = r.ops.first { it.id == "pb:R1" }
        assertEquals("2026-12-05", pay.date); assertEquals(4_152_075L, pay.kop); assertEquals(100_050L, pay.origAmount); assertEquals(840, pay.origCurrency)
        assertEquals("Тест-Клієнт ТОВ", pay.counter); assertEquals("UA000000000000000000000000009", pay.counterIban); assertEquals(a.id, pay.accountId)
        assertEquals(-4_162_080L, r.ops.first { it.id == "pb:R2" }.kop)
        assertEquals(0, r.errors)
    }

    @Test fun aHryvniaAccount() {
        val r = PrivatBizParse.ops(rows("fop-uah.xls"))
        assertEquals(980, r.accounts.single().currency)
        val tax = r.ops.first { it.id == "pb:R5" }
        assertEquals(-250_025L, tax.kop); assertEquals(null, tax.origAmount); assertEquals("*;101;1234567890;Єдиний податок", tax.description)
        assertEquals(3, r.ops.size)
    }

    @Test fun notABusinessStatementGivesNothing() = assertTrue(PrivatBizParse.ops(listOf(listOf("Дата", "Сума"))).ops.isEmpty())
}
