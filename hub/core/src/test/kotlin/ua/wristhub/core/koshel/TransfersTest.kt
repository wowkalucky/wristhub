package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class TransfersTest {
    private val day = 86_400L
    private fun op(id: String, acc: String, t: Long, kop: Long, desc: String = "Тест", counter: String? = null, iban: String? = null) =
        BankOp(id, acc, t, "2026-11-01", kop, description = desc, counter = counter, counterIban = iban, source = Bank.MONO)
    private val t0 = 1_790_000_000L

    @Test fun oppositeAmountsPair() = assertEquals(setOf("a", "b"), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000), op("b", "p", t0 + 3600, 50000)))))
    @Test fun sameAccountNotTransfer() = assertEquals(emptySet(), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000), op("b", "m", t0, 50000)))))
    @Test fun twoDaysApartNotTransfer() = assertEquals(emptySet(), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000), op("b", "p", t0 + 2 * day, 50000)))))
    @Test fun descriptionHint() = assertEquals(setOf("a"), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000, "Переказ на свою картку")))))
    @Test fun myIbanCounter() = assertEquals(setOf("a"), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000, iban = "UA11")), settings = KSettings(myIbans = listOf("UA11")))))
    @Test fun myNameCounter() = assertEquals(setOf("a"), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, 70000, counter = "ТЕСТ Тестович")), settings = KSettings(myNames = listOf("тест тестович")))))
    @Test fun markOverrides() {
        val k = Koshel(ops = listOf(op("a", "m", t0, -50000, "Переказ на свою картку"), op("c", "m", t0, -100)), marks = listOf(OpMark("a", transfer = false), OpMark("c", transfer = true)))
        assertEquals(setOf("c"), KTransfers.ids(k))
    }
    @Test fun amountOnlyNeedsBothSides() = assertEquals(emptySet(), KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000)))))
    @Test fun eachSidePairsOnce() = assertEquals(2, KTransfers.ids(Koshel(ops = listOf(op("a", "m", t0, -50000), op("b", "p", t0, 50000), op("c", "x", t0, 50000)))).size)
}
