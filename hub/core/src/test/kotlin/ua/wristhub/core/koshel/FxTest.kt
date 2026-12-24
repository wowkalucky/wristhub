package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class FxTest {
    private val rate = { _: String, cents: Long -> cents * 45 }
    private fun op(id: String, kop: Long, orig: Long? = null, cur: Int? = null) =
        BankOp(id, "a", 0, "2026-11-01", kop, origAmount = orig, origCurrency = cur, description = "Тест", source = Bank.PRIVAT)

    @Test fun dollarCardOperationsGetHryvnias() {
        val k = KFx.uah(Koshel(ops = listOf(op("u", 0, -220000, 840), op("v", 0, 100001, 840))), rate)
        assertEquals(listOf(-9_900_000L, 4_500_045L), k.ops.map { it.kop })
    }

    @Test fun hryvniaAndKnownAmountsUntouched() {
        val ops = listOf(op("h", -5000), op("k", -9000, -200, 840), op("e", 0, -100, 978))
        assertEquals(ops, KFx.uah(Koshel(ops = ops), rate).ops)
    }

    @Test fun noRateKeepsZero() = assertEquals(0L, KFx.uah(Koshel(ops = listOf(op("u", 0, -220000, 840))), { _, _ -> null }).ops[0].kop)
}
