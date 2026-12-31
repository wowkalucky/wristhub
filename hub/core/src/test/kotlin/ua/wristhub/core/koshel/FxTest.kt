package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class FxTest {
    private val rate = { cur: Int, _: String, cents: Long -> if (cur == 840) cents * 45 else cents * 50 } // fictional ₴/$ 45, ₴/€ 50
    private fun op(id: String, kop: Long, orig: Long? = null, cur: Int? = null) =
        BankOp(id, "a", 0, "2026-11-01", kop, origAmount = orig, origCurrency = cur, description = "Тест", source = Bank.PRIVAT)

    @Test fun dollarCardOperationsGetHryvnias() {
        val k = KFx.uah(Koshel(ops = listOf(op("u", 0, -220000, 840), op("v", 0, 100001, 840))), rate)
        assertEquals(listOf(-9_900_000L, 4_500_045L), k.ops.map { it.kop })
    }

    @Test fun hryvniaAndKnownAmountsUntouched() {
        val ops = listOf(op("h", -5000), op("k", -9000, -200, 840), op("e", -6000, -100, 978))
        assertEquals(ops, KFx.uah(Koshel(ops = ops), rate).ops)
    }

    @Test fun noRateKeepsZero() = assertEquals(0L, KFx.uah(Koshel(ops = listOf(op("u", 0, -220000, 840))), { _, _, _ -> null }).ops[0].kop)

    @Test fun euroCardOperationsGetHryvniasAtTheEuroRate() =
        assertEquals(listOf(-5_000L), KFx.uah(Koshel(ops = listOf(op("e", 0, -100, 978))), rate).ops.map { it.kop })

    @Test fun euroDatesApart() {
        val k = Koshel(ops = listOf(op("e", 0, -100, 978), BankOp("u", "a", 0, "2026-11-05", 0, origAmount = -1, origCurrency = 840, description = "x", source = Bank.MONO)))
        assertEquals(listOf("2026-11-01"), KFx.dates(k, 978)); assertEquals(listOf("2026-11-05"), KFx.dates(k))
    }

    @Test fun datesThatNeedARate() {
        val k = Koshel(ops = listOf(BankOp("a", "u", 0, "2026-11-02", 0, origAmount = -10_00, origCurrency = 840, description = "x", source = Bank.MONO),
            BankOp("b", "u", 0, "2026-11-03", -400_00, origAmount = -10_00, origCurrency = 840, description = "x", source = Bank.MONO)),
            statements = listOf(Statement("s", "src", "2026-10-31", currency = "USD", gross = 100_00)))
        assertEquals(listOf("2026-10-31", "2026-11-02"), KFx.dates(k))
    }

    @Test fun aDollarOperationWithNoRateIsMarkedNotZero() {
        val k = Koshel(ops = listOf(BankOp("a", "u", 0, "2026-11-02", 0, origAmount = -10_00, origCurrency = 840, description = "x", mcc = 5411, source = Bank.MONO)))
        assertEquals(EntryKind.NO_RATE, KLife.entries(k, emptyList(), "2026-12-29").single().kind)
    }
}
