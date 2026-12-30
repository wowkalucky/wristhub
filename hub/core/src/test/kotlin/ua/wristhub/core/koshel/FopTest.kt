package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FopTest {
    private val today = "2026-12-29"
    private fun xls(n: String) = PrivatBizParse.ops(Xls.rows(javaClass.getResource("/$n")!!.readBytes()))
    private val usd = xls("fop-usd.xls"); private val uah = xls("fop-uah.xls")
    private val card = Account("c", Bank.PRIVAT, "Картка", 980)
    // The money moved from the FOP account to a card arrives the same day, as an inflow naming the FOP.
    private val cardIn = BankOp("cin", "c", uah.ops.first { it.id == "pb:R4" }.time + 600, "2026-12-07", 3_000_000, description = "Зарахування, Тест Т.Т. ФОП", source = Bank.PRIVAT)
    private val k = Koshel(ops = usd.ops + uah.ops + cardIn, accounts = usd.accounts + uah.accounts + card,
        sources = listOf(IncomeSource("rg", "Тест-джерело", "USD", payers = listOf("Тест-Клієнт", "Тест Т.Т. ФОП"))),
        statements = listOf(Statement("s1", "rg", "2026-11-30", currency = "USD", gross = 1_000_00)))
    private val en = KLife.entries(k, emptyList(), today).associateBy { it.id }

    @Test fun theClientsPaymentRealizesTheSourceNotIncome() {
        val e = en.getValue("pb:R1"); assertEquals(EntryKind.PAYOUT, e.kind); assertEquals("rg", e.sourceId)
    }

    @Test fun sellingDollarsInsideTheFopIsOwnMoney() {
        assertTrue(en.getValue("pb:R2").transfer); assertTrue(en.getValue("pb:R3").transfer)
    }

    @Test fun moneyMovedToOwnCardsIsATransferNotAPayout() {
        assertTrue(en.getValue("pb:R4").transfer); val c = en.getValue("cin")
        assertTrue(c.transfer); assertEquals(EntryKind.NORMAL, c.kind)
    }

    @Test fun taxPaidFromTheFopIsSpending() {
        val t = en.getValue("pb:R5"); assertEquals("tax.all", t.category); assertTrue(!t.transfer)
    }

    @Test fun aClientsPaymentNeverPairsWithAnEqualCardSpending() {
        val pay = usd.ops.first { it.id == "pb:R1" }
        val spend = BankOp("sp", "c", pay.time + 3600, pay.date, -pay.kop, description = "Тест-Будівельник", source = Bank.PRIVAT)
        val k2 = k.copy(ops = k.ops + spend)
        assertTrue(!KLife.entries(k2, emptyList(), today).single { it.id == "sp" }.transfer)
    }

    @Test fun aCardInflowNamingTheOwnFopIsOwnEvenWithoutAPair() {
        val late = BankOp("late", "c", 0, "2026-12-20", 1_234_00, description = "Зарахування, Тест Т.Т. ФОП", source = Bank.PRIVAT)
        val k2 = k.copy(ops = k.ops + late, settings = k.settings.copy(myNames = listOf("Тест Тест")))
        val e = KLife.entries(k2, emptyList(), today).single { it.id == "late" }
        assertTrue(e.transfer); assertEquals(EntryKind.NORMAL, e.kind)
    }

    @Test fun theStatementsClosingBalanceIsTheAccounts() {
        val a = PrivatBizParse.ops(Xls.rows(javaClass.getResource("/fop-uah.xls")!!.readBytes())).accounts.single()
        assertEquals(0L, a.balance); assertEquals("2026-12-31", a.balanceDate)
    }

    private fun fopOp(id: String, kop: Long, desc: String, counter: String) = BankOp(id, uah.accounts.single().id, 0, "2026-12-15", kop, description = desc, counter = counter, source = Bank.PRIVAT)

    @Test fun privatsLatinIAndRussianWordingsAreOwnMoneyToo() {
        val ops = listOf(fopOp("s1", 10_970_580, "Гривнi вiд продажу 3000.00 USD по курсу 36.5686", "Продаж UAH клiєнтiв"),
            fopOp("s2", 5_000_00, "Гривни от продажи 100 USD", "Продажа UAH клиента"),
            fopOp("s3", -5_000_00, "ПЕРЕРАХУВАННЯ КОШТIВ НА ВЛАСНИЙ РАХУНОК. ДЛЯ ПОПОВНЕННЯ КАРТКИ", "ТЕСТ ТЕСТ ТЕСТОВИЧ"),
            fopOp("s4", -4_280_00, "#4731000000000000 IПН 0000000000 Переказ частини власного прибутку", "ТЕСТ ТЕСТ ТЕСТОВИЧ"))
        val e = KLife.entries(k.copy(ops = k.ops + ops), emptyList(), today).associateBy { it.id }
        assertTrue(listOf("s1", "s2", "s3", "s4").all { e.getValue(it).transfer })
    }

    @Test fun quarterlyTaxesToTheTreasuryAreTaxes() {
        val ops = listOf(fopOp("t1", -3_000_00, "ЄП за 3 квартал 2024 року", "ОДВ, ГУДКСУ У ТЕСТОВІЙ ОБЛАСТI"),
            fopOp("t2", -1_000_00, "ВЗ за 3 квартал 2024 року", "ОДВ, ГУДКСУ У ТЕСТОВІЙ ОБЛАСТI"),
            fopOp("t3", -147_00, "101 ЗЕМЕЛЬНИЙ ПОДАТОК З ФIЗИЧНИХ ОСIБ", "ГОЛОВНЕ УДКСУ"))
        val e = KLife.entries(k.copy(ops = k.ops + ops), emptyList(), today).associateBy { it.id }
        assertTrue(listOf("t1", "t2", "t3").all { e.getValue(it).category == "tax.all" })
    }
}
