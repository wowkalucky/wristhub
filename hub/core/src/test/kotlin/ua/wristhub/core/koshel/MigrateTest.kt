package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals

class MigrateTest {
    private val old = Koshel(
        manual = listOf(Manual("m", "2026-01-01", -100, "gifts.charity")),
        plans = listOf(Plan("p", "Фонд", "gifts.charity", -600000, PlanKind.MONTHLY, day = 2)),
        rules = listOf(Rule("тест-фонд", "gifts.charity")),
        marks = listOf(OpMark("o", category = "gifts.charity")),
        splits = listOf(Split("s", listOf(SplitPart("gifts.charity", 100), SplitPart("food.groceries", 50)))))

    @Test fun migratesCharityEverywhere() {
        val k = KMigrate.upgrade(old)
        assertEquals("good.deeds", k.manual[0].category); assertEquals("good.deeds", k.plans[0].category)
        assertEquals("good.deeds", k.rules[0].category); assertEquals("good.deeds", k.marks[0].category)
        assertEquals(listOf("good.deeds", "food.groceries"), k.splits[0].parts.map { it.category })
    }

    @Test fun migrateIsIdempotent() {
        val once = KMigrate.upgrade(old)
        assertEquals(once, KMigrate.upgrade(once))
        val clean = Koshel(rules = listOf(Rule("a", "fun.cafe")))
        assertEquals(clean, KMigrate.upgrade(clean))
    }

    @Test fun parentsMoveToTheirOwnGroup() {
        val k = KMigrate.upgrade(Koshel(rules = listOf(Rule("тест т", "people.parents")), marks = listOf(OpMark("o", category = "people.parents"))))
        assertEquals("parents.help", k.rules[0].category); assertEquals("parents.help", k.marks[0].category)
    }
}
