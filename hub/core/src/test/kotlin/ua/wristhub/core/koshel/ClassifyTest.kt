package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class ClassifyTest {
    private fun op(id: String = "o", desc: String = "Тест-крамниця", mcc: Int? = null, kop: Long = -10000, counter: String? = null) =
        BankOp(id, "a", 0, "2026-11-01", kop, description = desc, mcc = mcc, counter = counter, source = Bank.MONO)
    private val rec = AppRecord("kolesa:r", "kolesa", "2026-11-01", false, 10000, "transport.fuel", "Колеса · зарядка", false)

    @Test fun markWins() = assertEquals("gifts.all", KClassify.category(Koshel(marks = listOf(OpMark("o", category = "gifts.all"))), op(mcc = 5411), rec))
    @Test fun ruleBeatsLinkAndMcc() = assertEquals("fun.leisure", KClassify.category(Koshel(rules = listOf(Rule("тест-крамниця", "fun.leisure"))), op(mcc = 5411), rec))
    @Test fun linkedBeatsMcc() = assertEquals("transport.fuel", KClassify.category(Koshel(), op(mcc = 5411), rec))
    @Test fun mccThenText() {
        assertEquals("food.groceries", KClassify.category(Koshel(), op(mcc = 5411), null))
        assertEquals("transport.fuel", KClassify.category(Koshel(), op(desc = "WOG 15"), null))
        assertEquals("other.other", KClassify.category(Koshel(), op(desc = "незрозуміле"), null))
    }
    @Test fun incomeDefault() = assertEquals("income.other", KClassify.category(Koshel(), op(desc = "незрозуміле", kop = 500000), null))

    @Test fun learnForAllCreatesRule() {
        val k = KClassify.learn(Koshel(), op("o1", desc = "Кав'ярня Тест 42"), "fun.cafe", forAll = true)
        assertEquals("fun.cafe", KClassify.category(k, op("o2", desc = "Кав'ярня Тест 7"), null))
        val k2 = KClassify.learn(k, op("o3", desc = "Кав'ярня Тест 1"), "food.groceries", forAll = true)
        assertEquals(1, k2.rules.size); assertEquals("food.groceries", k2.rules.single().category)
    }

    @Test fun learnOnlyThisOne() {
        val k = KClassify.learn(Koshel(), op("o1"), "gifts.all", forAll = false)
        assertEquals(0, k.rules.size); assertEquals("gifts.all", KClassify.category(k, op("o1"), null))
    }

    @Test fun counterPreferredForRule() {
        val k = KClassify.learn(Koshel(), op("o1", desc = "Переказ", counter = "Іван Тест"), "transfer.people", forAll = true)
        assertEquals("transfer.people", KClassify.category(k, op("o2", desc = "Інший опис", counter = "Іван Тест"), null))
    }

    @Test fun normIgnoresCaseDigitsAndSpaces() = assertEquals(KClassify.norm("Сільпо #123  Київ"), KClassify.norm("сільпо київ"))

    @Test fun bankCategoryAfterMcc() {
        val o = BankOp("p", "a", 0, "2026-11-01", -10000, description = "ТОВ Тест", bankCategory = "Супермаркети та продукти", source = Bank.PRIVAT)
        assertEquals("food.groceries", KClassify.category(Koshel(), o, null))
        assertEquals("home.utilities", KClassify.category(Koshel(), o.copy(bankCategory = "Комуналка та Інтернет"), null))
        assertEquals("cash.withdraw", KClassify.category(Koshel(), o.copy(bankCategory = "Зняття готівки"), null))
        assertEquals("other.other", KClassify.category(Koshel(), o.copy(bankCategory = "Щось нове"), null))
    }
}
