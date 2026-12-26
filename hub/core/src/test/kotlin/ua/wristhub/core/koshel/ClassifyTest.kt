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

    private fun bop(id: String, desc: String, mcc: Int? = null, bank: String? = null) =
        BankOp(id, "a", 0, "2026-11-01", -10000, description = desc, mcc = mcc, bankCategory = bank, source = Bank.MONO)

    @Test fun marketplacesAreShoppingEvenWhenPaidAsTransfer() {
        assertEquals("shopping.all", KClassify.category(Koshel(), bop("a", "OLX", bank = "Перекази"), null))
        assertEquals("shopping.all", KClassify.category(Koshel(), bop("b", "Платіж monoбазар", mcc = 4829), null))
    }

    @Test fun someoneElsesJarIsCharityOwnJarIsNot() {
        val mine = bop("m", "Поповнення «Моя банка»", mcc = 4829)
        val k = Koshel(ops = listOf(mine, BankOp("p", "a", 0, "2026-11-02", 500000, description = "Виплата банки «Моя банка»", source = Bank.MONO)))
        assertEquals("army.help", KClassify.category(k, bop("f", "Поповнення «На FPV»", mcc = 4829), null))
        assertEquals("people.transfer", KClassify.category(k, mine, null))
    }

    @Test fun peopleSplitAndTechnology() {
        assertEquals("Дружині", KCats.byId("people.wife")?.name)
        assertEquals("Іншим людям", KCats.byId("people.transfer")?.name); assertEquals("people", KCats.byId("people.wife")?.group)
        assertEquals("Техніка", KCats.groupName("tech")); assertEquals("tech", KCats.byId("tech.all")?.group)
        assertEquals("Покупки", KCats.groupName("shopping"))
        assertEquals("tech.all", KClassify.category(Koshel(), bop("t", "Фокстрот", bank = "Побутова техніка"), null))
    }

    @Test fun insuranceElectronicsShopsAndDelivery() {
        assertEquals("transport.mandatory", KClassify.category(Koshel(), bop("i", "EASYPAY*PZU", bank = "Страхування"), null))
        assertEquals("tech.all", KClassify.category(Koshel(), bop("e", "Техно-крамниця", mcc = 5732), null))
        assertEquals("shopping.all", KClassify.category(Koshel(), bop("a", "AliExpress", bank = "Інтернет-магазини"), null))
        assertEquals("shopping.all", KClassify.category(Koshel(), bop("t", "TEMU.COM", mcc = 5964), null))
        assertEquals("food.household", KClassify.category(Koshel(), bop("n", "NovaPay", bank = "Послуги"), null))
    }

    @Test fun foreignJarArmyOrGood() {
        assertEquals("army.help", KClassify.category(Koshel(), bop("a", "Поповнення «Тест-бригада на дрони»", mcc = 4829), null))
        assertEquals("good.deeds", KClassify.category(Koshel(), bop("g", "Поповнення «Лікування Тест»", mcc = 4829), null))
    }

    @Test fun foundationKoloIsArmy() {
        assertEquals("army.help", KClassify.category(Koshel(), bop("k", "KOLO, ID платежу: 1", bank = "Фонди та організації"), null))
        assertEquals("good.deeds", KClassify.category(Koshel(), bop("t", "Тест-фонд", bank = "Фонди та організації"), null))
    }

    @Test fun charityGoneGroupsExist() {
        assertEquals(null, KCats.byId("gifts.charity"))
        assertEquals("Допомога армії", KCats.groupName("army")); assertEquals("Добрі справи", KCats.groupName("good"))
        assertEquals("army", KCats.byId("army.help")?.group); assertEquals("good", KCats.byId("good.deeds")?.group)
    }

    @Test fun militaryWordsAreWholeWords() {
        for (d in listOf("Поповнення «Притулок для тварин»", "Поповнення «На потреби Марійки»", "Поповнення «Колосок»", "Поповнення «Навколо світу»"))
            assertEquals("good.deeds", KClassify.category(Koshel(), bop("g", d, mcc = 4829), null), d)
        for (d in listOf("Поповнення «На РЕБ для бригади»", "Поповнення «Фонд Притули»", "Поповнення «Збір на мавік»", "Поповнення «KOLO»"))
            assertEquals("army.help", KClassify.category(Koshel(), bop("a", d, mcc = 4829), null), d)
    }

    @Test fun safetyIsItsOwnGroup() {
        assertEquals("Безпека", KCats.groupName("safety")); assertEquals("safety", KCats.byId("safety.all")?.group)
        assertEquals("Безпека", KCats.byId("safety.all")?.name)
    }

    @Test fun parentsHobbyKidsDevPocketChildBenefit() {
        assertEquals("Допомога батькам", KCats.groupName("parents")); assertEquals("parents", KCats.byId("parents.help")?.group)
        assertEquals(null, KCats.byId("people.parents"))
        assertEquals("Хобі", KCats.groupName("hobby")); assertEquals("hobby", KCats.byId("hobby.all")?.group)
        assertEquals("Розвиток дітей", KCats.byId("kids.dev")?.name); assertEquals("Кишенькові", KCats.byId("kids.pocket")?.name)
        assertEquals("Допомога на дітей", KCats.byId("income.child")?.name); assertEquals("income", KCats.byId("income.child")?.group)
        assertEquals("Техніка", KCats.groupName("tech"))
    }

    @Test fun toolsInHobby() { assertEquals("Інструменти", KCats.byId("hobby.tools")?.name); assertEquals("hobby", KCats.byId("hobby.tools")?.group) }

    @Test fun toolShopsAreTools() {
        assertEquals("hobby.tools", KClassify.category(Koshel(), bop("d", "Днiпро-М", bank = "Дім та ремонт"), null))
        assertEquals("hobby.tools", KClassify.category(Koshel(), bop("e", "DNIPRO-M, KYIV", mcc = 5251), null))
        assertEquals("renovation.all", KClassify.category(Koshel(), bop("f", "Тест-будмаркет", bank = "Дім та ремонт"), null))
    }

    @Test fun radioPartsShopsAreHobby() {
        for (d in listOf("RADIOMAG LVIV", "Радіомаг", "VORON.UA", "РКС Компоненти"))
            assertEquals("hobby.all", KClassify.category(Koshel(), bop("h", d, bank = "Інтернет-магазини"), null), d)
    }

    @Test fun sternenkoIsArmyArduinoIsHobby() {
        assertEquals("army.help", KClassify.category(Koshel(), bop("s", "Base Sternenko Fund", bank = "Інше"), null))
        assertEquals("army.help", KClassify.category(Koshel(), bop("t", "БФ \"СПІЛЬНОТА СТЕРНЕНКА\"", bank = "Фонди та організації"), null))
        assertEquals("hobby.all", KClassify.category(Koshel(), bop("a", "MyArduino", bank = "Інтернет-магазини"), null))
    }

    @Test fun goToUChargingYstokClothes() {
        assertEquals("transport.fuel", KClassify.category(Koshel(), bop("g", "GO TO-U SOLUTIO, ID платежу: 1", bank = "Послуги"), null))
        assertEquals("clothes.all", KClassify.category(Koshel(), bop("y", "yStok", bank = "Інше"), null))
    }

    @Test fun hotelsFlowersEducationByBankCategory() {
        assertEquals("travel.all", KClassify.category(Koshel(), bop("h", "Тест-готель", bank = "Готелі"), null))
        assertEquals("gifts.all", KClassify.category(Koshel(), bop("f", "Тест-квіти", bank = "Квіти"), null))
        assertEquals("kids.dev", KClassify.category(Koshel(), bop("e", "Тест-школа", bank = "Освіта"), null))
    }

    // An insurance belongs where it insures: the car, a trip; one that names neither is left for the owner («Інше»).
    @Test fun insuranceGoesWhereItInsures() {
        assertEquals("transport.mandatory", KClassify.category(Koshel(), bop("a", "Тест ПЗУ Україна СК", bank = "Страхування"), null))
        assertEquals("transport.mandatory", KClassify.category(Koshel(), bop("b", "EASYPAYASSURANCE, KIEV", bank = "Страхування"), null))
        assertEquals("travel.all", KClassify.category(Koshel(), bop("c", "Туристичне страхування Тест", bank = "Страхування"), null))
        assertEquals("other.other", KClassify.category(Koshel(), bop("d", "Щомісячний платіж за страховку", bank = "Страхування"), null))
        assertEquals("other.other", KClassify.category(Koshel(), bop("e", "Захист на кожен день", bank = "Страхування"), null))
    }
}
