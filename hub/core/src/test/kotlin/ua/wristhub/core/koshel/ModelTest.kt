package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelTest {
    private val full = Koshel(
        ops = listOf(BankOp("o1", "a1", 1_790_000_000, "2026-09-21", -12345, 980, -300, 840, "Тест-магазин", "Тест", "UA00TEST", 5411, true, Bank.MONO)),
        manual = listOf(Manual("m1", "2026-09-01", -5000, "food.groceries", "готівка", false)),
        plans = listOf(Plan("p1", "Інтернет", "comm.internet", -30000, PlanKind.MONTHLY, day = 10)),
        rules = listOf(Rule("тест", "fun.cafe")),
        links = listOf(Link("o1", "kolesa:r1", true)),
        marks = listOf(OpMark("o1", category = "food.groceries", transfer = false)),
        accounts = listOf(Account("a1", Bank.MONO, "Чорна", 980, true, "4441**1234", true, 1_790_000_000)),
        settings = KSettings(hideIncome = true, myNames = listOf("Тест Тестович"), myIbans = listOf("UA00TEST")),
        usd = false,
    )

    @Test fun roundTrip() {
        assertEquals(full, KoshelCodec.decode(KoshelCodec.encode(full)))
        assertNull(KoshelCodec.decode("x"))
        assertEquals(Koshel(), KoshelCodec.decode("""{"future":1}"""))
    }

    @Test fun tokenNeverInData() = assertTrue("token" !in KoshelCodec.encode(full).lowercase())

    @Test fun statementsRoundTrip() {
        val k = Koshel(sources = listOf(IncomeSource("s1", "Тест-компанія", "USD", listOf("Тест ФОП"))),
            statements = listOf(Statement("2026-11", "s1", "2026-12-18", "2026-11", "USD", 500_000,
                listOf(StatementLine(LineKind.TAX, "Податок", 25_000), StatementLine(LineKind.COMPENSATION, "Спорт", 3_000, "health.sport")),
                listOf(Detail("rate", "Ставка", 30.0, "$/год")))))
        assertEquals(k, KoshelCodec.decode(KoshelCodec.encode(k)))
    }

    @Test fun oldJsonWithoutSourcesDecodes() {
        val k = KoshelCodec.decode("""{"version":1,"ops":[]}""")!!
        assertTrue(k.sources.isEmpty() && k.statements.isEmpty())
    }
}
