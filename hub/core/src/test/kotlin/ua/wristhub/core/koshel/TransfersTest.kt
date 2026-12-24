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

    @Test fun looseWordsAreNotTransfers() {
        val k = Koshel(ops = listOf(op("a", "m", t0, -500, "Комісія за переказ з картки"), op("b", "m", t0, 70000, "Зарахування переказу з картки іншого банку"),
            op("c", "m", t0, -10000, "Поповнення мобільного Київстар з картки"), op("d", "m", t0, -50000, "Оплата послуг з картки")))
        assertEquals(emptySet(), KTransfers.ids(k))
    }

    @Test fun monoOwnCardPhrases() {
        val k = Koshel(ops = listOf(op("a", "m", t0, -500, "З чорної картки"), op("b", "m", t0 + 9, -700, "На білу картку"), op("c", "m", t0 + 99, -900, "Переказ між своїми картками")))
        assertEquals(setOf("a", "b", "c"), KTransfers.ids(k))
    }

    @Test fun manyOpsFast() {
        val ops = (0 until 20000).map { op("x$it", if (it % 2 == 0) "m" else "p", t0 + it * 60L, if (it % 2 == 0) -(it.toLong() + 1) else (it.toLong())) }
        val started = System.currentTimeMillis()
        KTransfers.ids(Koshel(ops = ops))
        kotlin.test.assertTrue(System.currentTimeMillis() - started < 3000)
    }

    @Test fun privatOwnCategories() {
        fun p(id: String, cat: String, kop: Long) = BankOp(id, "p", t0, "2026-11-01", kop, description = "Тест", bankCategory = cat, source = Bank.PRIVAT)
        val k = Koshel(ops = listOf(p("a", "Переказ на свою картку", -1000), p("b", "Зарахування зі своєї картки", 1000), p("c", "Заощадження", -5000), p("d", "Перекази", -700)))
        assertEquals(setOf("a", "b", "c"), KTransfers.ids(k))
    }
}
