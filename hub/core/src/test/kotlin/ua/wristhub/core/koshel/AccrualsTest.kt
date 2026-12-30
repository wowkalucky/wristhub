package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class AccrualsTest {
    private val today = "2026-12-29"
    private val src = IncomeSource("rg", "Тест-джерело", "USD", payers = listOf("Тест-Клієнт", "Тест-Зарплата"))
    private fun st(id: String, date: String, gross: Long, withheld: Long) =
        Statement(id, "rg", date, currency = "USD", gross = gross, lines = listOf(StatementLine(LineKind.TAX, "податок", withheld)))
    private fun usdIn(id: String, date: String, cents: Long) = BankOp(id, "fop", 0, date, cents * 40, origAmount = cents, origCurrency = 840, description = "Тест-Клієнт", source = Bank.PRIVAT)
    private fun uahIn(id: String, date: String, kop: Long) = BankOp(id, "c", 0, date, kop, description = "Тест-Зарплата", source = Bank.PRIVAT)
    private val toUsd: (String, Long) -> Long? = { _, kop -> kop / 40 }

    @Test fun payoutsRealizeTheOldestAccrualFirstInTheSourcesCurrency() {
        val k = Koshel(sources = listOf(src), statements = listOf(st("a", "2026-10-31", 1_000_00, 100_00), st("b", "2026-11-30", 1_000_00, 100_00)),
            ops = listOf(usdIn("p1", "2026-11-10", 600_00), uahIn("p2", "2026-11-12", 12_000_00), usdIn("p3", "2026-12-10", 500_00)))
        val r = KAccruals.realize(k, "rg", toUsd)
        val a = r.rows.single { it.statementId == "a" }; val b = r.rows.single { it.statementId == "b" }
        assertEquals(900_00L, a.expected); assertEquals(900_00L, a.realized); assertEquals(0L, a.pending)
        assertEquals(500_00L, b.realized); assertEquals(400_00L, b.pending)
        assertEquals(400_00L, r.pending); assertEquals(0L, r.surplus)
    }

    @Test fun moreThanExpectedIsSaidAsSurplus() {
        val k = Koshel(sources = listOf(src), statements = listOf(st("a", "2026-10-31", 100_00, 0)), ops = listOf(usdIn("p1", "2026-11-10", 150_00)))
        val r = KAccruals.realize(k, "rg", toUsd)
        assertEquals(0L, r.pending); assertEquals(50_00L, r.surplus)
    }

    @Test fun aTransitInflowRealizesNothing() {
        val k = Koshel(sources = listOf(src), statements = listOf(st("a", "2026-10-31", 1_000_00, 0)), ops = listOf(usdIn("p1", "2026-11-10", 600_00)),
            marks = listOf(OpMark("p1", transit = true)))
        assertEquals(0L, KAccruals.realize(k, "rg", toUsd).rows.single().realized)
        assertEquals(EntryKind.NORMAL, KLife.entries(k, emptyList(), today).single { it.id == "p1" }.kind)
    }
}
