package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourcesModelTest {
    private val today = "2026-12-29"
    private fun op(id: String, date: String, kop: Long, desc: String) = BankOp(id, "c", 0, date, kop, description = desc, source = Bank.PRIVAT)
    private val rg = IncomeSource("rg", "Тест-роботодавець", "UAH", payers = listOf("Тест-Зарплата"))
    private val st = Statement("s", "rg", "2026-11-30", currency = "UAH", gross = 50_000_00)

    @Test fun aSourcesRuleBeatsAnIncomeCategoryOnTheOperation() {
        val o = op("o", "2026-12-03", 30_000_00, "Зарплата, Тест-Зарплата")
        val k = Koshel(ops = listOf(o), sources = listOf(rg), statements = listOf(st), marks = listOf(OpMark("o", category = "income.salary")))
        assertEquals(EntryKind.PAYOUT, KLife.entries(k, emptyList(), today).single { it.id == "o" }.kind)
    }

    @Test fun aReceiptsSourceMakesItsInflowsIncomeOfThatSource() {
        val state = IncomeSource("st", "Держава", "UAH", payers = listOf("Цільове зарахування"), mode = SourceMode.RECEIPTS)
        val e = KLife.entries(Koshel(ops = listOf(op("o", "2026-12-03", 860_00, "Цільове зарахування, допомога")), sources = listOf(state)), emptyList(), today).single()
        assertEquals(EntryKind.NORMAL, e.kind); assertEquals("st", e.sourceId); assertEquals(860_00L, e.kop)
    }

    @Test fun anOperationPutToASourceByHand() {
        val rent = IncomeSource("rent", "Оренда", "UAH", mode = SourceMode.RECEIPTS)
        val k = Koshel(ops = listOf(op("o", "2026-12-22", 7_000_00, "Тест Орендар")), sources = listOf(rent), marks = listOf(OpMark("o", source = "rent")))
        assertEquals("rent", KLife.entries(k, emptyList(), today).single().sourceId)
        val none = k.copy(sources = listOf(rent.copy(payers = listOf("Тест Орендар"))), marks = listOf(OpMark("o", source = "")))
        assertNull(KLife.entries(none, emptyList(), today).single().sourceId)
    }

    @Test fun builtInsAreAlwaysThereOnce() {
        val k = KIncome.ensureBuiltins(KIncome.ensureBuiltins(Koshel()))
        assertEquals(listOf(SourceKind.CASH, SourceKind.KIND), k.sources.map { it.kind })
    }

    @Test fun cashIncomeGoesToItsSourceAndPocket() {
        val k = KIncome.ensureBuiltins(Koshel(assets = listOf(Asset("p", "Готівка ₴", AssetKind.CASH, values = listOf(AssetValue("2026-12-01", 1_000_00))))))
            .copy(manual = listOf(Manual("m", "2026-12-10", 5_000_00, "income.other", sourceId = KIncome.CASH, pocket = "p")))
        val e = KLife.entries(k, emptyList(), today).single()
        assertEquals(KIncome.CASH, e.sourceId); assertTrue(KLife.isIncome(e))
        assertEquals(6_000_00L, KPocket.value(k, k.assets.single(), emptyList())!!.amount)
    }

    @Test fun modeFollowsTheData() {
        assertEquals(SourceMode.ACCRUALS, KIncome.mode(Koshel(statements = listOf(st)), rg)); assertEquals(SourceMode.RECEIPTS, KIncome.mode(Koshel(), rg))
    }

    @Test fun receiptsAreGroupedUnderTheirSource() {
        val state = IncomeSource("st", "Держава", "UAH", payers = listOf("Цільове зарахування"), mode = SourceMode.RECEIPTS)
        val k = Koshel(ops = listOf(op("o", "2026-11-03", 860_00, "Цільове зарахування"), op("x", "2026-11-04", 100_00, "Тест Особа")), sources = listOf(state))
        assertEquals(mapOf("st" to 860_00L, "bank" to 100_00L), KIncome.byMonthBySource(KLife.entries(k, emptyList(), today), listOf("2026-11"))["2026-11"])
    }

    @Test fun importGoesIntoTheChosenSourceNeverANewOne() {
        val f = ImportFile("Інша назва", "USD", listOf("Тест-платник"), listOf(Statement("s1", "", "2026-11-30", currency = "USD", gross = 100_00)), emptyList())
        val (k2, sum) = KIncome.mergeInto(Koshel(sources = listOf(rg)), f, "rg")
        assertEquals(listOf("rg"), k2.sources.map { it.id }); assertEquals("rg", k2.statements.single().sourceId); assertEquals(1, sum.added)
        assertTrue("Тест-платник" in k2.sources.single().payers)
    }

    @Test fun aReceiptsSourcesAccrualsAreNotIncomeToo() {
        val k = Koshel(sources = listOf(rg.copy(mode = SourceMode.RECEIPTS)), statements = listOf(st))
        assertTrue(KLife.entries(k, emptyList(), today).none { KLife.isIncome(it) })
    }

    @Test fun rulesDoNotBeatTheOwnersSpendingCategory() {
        val o = op("o", "2026-12-03", 3_000_00, "Повернення Тест-Зарплата")
        val k = Koshel(ops = listOf(o), sources = listOf(rg), statements = listOf(st), marks = listOf(OpMark("o", category = "food.groceries")))
        val e = KLife.entries(k, emptyList(), today).single { it.id == "o" }
        assertEquals(EntryKind.REDUCTION, e.kind); assertNull(e.sourceId)
    }

    @Test fun aReceiptsSourcePageShowsItsReceipts() {
        val state = IncomeSource("st", "Держава", "UAH", payers = listOf("Цільове зарахування"), mode = SourceMode.RECEIPTS)
        val k = Koshel(ops = listOf(op("o", "2026-11-03", 860_00, "Цільове зарахування")), sources = listOf(state))
        assertEquals(mapOf("2026-11" to 860_00L), KIncome.source(k, KLife.entries(k, emptyList(), today), "st", listOf("2026-11")).grossByMonth)
    }

    @Test fun theMoreExactRuleWinsBetweenSources() {
        val salary = IncomeSource("pr", "Тест-зарплата", "UAH", payers = listOf("Тест-Компанія. Коментар: Заробiтна"), mode = SourceMode.RECEIPTS)
        val gen = rg.copy(payers = listOf("Тест-Компанія"))
        val k = Koshel(sources = listOf(gen, salary), statements = listOf(st),
            ops = listOf(op("inv", "2026-12-03", 40_000_00, "Оплата згiдно Договору, Тест-Компанія"), op("sal", "2026-12-04", 16_000_00, "Зарахування, Тест-Компанія. Коментар: Заробiтна плата")))
        val e = KLife.entries(k, emptyList(), today).associateBy { it.id }
        assertEquals(EntryKind.PAYOUT, e.getValue("inv").kind); assertEquals("pr", e.getValue("sal").sourceId); assertEquals(EntryKind.NORMAL, e.getValue("sal").kind)
    }
}
