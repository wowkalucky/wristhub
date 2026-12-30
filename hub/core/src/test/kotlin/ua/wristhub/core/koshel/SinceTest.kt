package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class SinceTest {
    private fun op(id: String, date: String, kop: Long) = BankOp(id, "c", 0, date, kop, description = "Тест-джерело", mcc = 5411, source = Bank.PRIVAT)
    private val src = IncomeSource("rg", "Тест", "UAH", payers = listOf("Тест-джерело"))

    @Test fun nothingBeforeTheStartCounts() {
        val k = Koshel(ops = listOf(op("old", "2021-12-20", -100_00), op("new", "2022-01-05", -200_00)),
            manual = listOf(Manual("m", "2021-06-01", -50_00, "food.groceries")), statements = listOf(Statement("s", "rg", "2021-11-30", currency = "UAH", gross = 1_000_00)),
            sources = listOf(src), settings = KSettings(since = "2022-01-01"))
        assertEquals(listOf("new"), KLife.entries(k, emptyList(), "2026-12-30").map { it.id })
    }

    @Test fun realizationStartsAtTheStartToo() {
        val k = Koshel(sources = listOf(src), settings = KSettings(since = "2022-01-01"),
            statements = listOf(Statement("a", "rg", "2021-12-31", currency = "UAH", gross = 1_000_00), Statement("b", "rg", "2022-01-31", currency = "UAH", gross = 1_000_00)),
            ops = listOf(op("p", "2022-02-10", 1_000_00)))
        val r = KAccruals.realize(k, "rg") { _, _ -> null }
        assertEquals(listOf("b"), r.rows.map { it.statementId }); assertEquals(0L, r.pending)
    }
}
