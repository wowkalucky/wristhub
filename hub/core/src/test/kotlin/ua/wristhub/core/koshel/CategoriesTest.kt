package ua.wristhub.core.koshel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CategoriesTest {
    @Test fun mccMapping() {
        assertEquals("food.groceries", KCats.fromMcc(5411))
        assertEquals("transport.fuel", KCats.fromMcc(5541)); assertEquals("transport.fuel", KCats.fromMcc(5542))
        assertEquals("fun.cafe", KCats.fromMcc(5812)); assertEquals("fun.cafe", KCats.fromMcc(5814))
        assertEquals("comm.mobile", KCats.fromMcc(4814))
        assertEquals("health.pharmacy", KCats.fromMcc(5912))
        assertEquals("cash.withdraw", KCats.fromMcc(6011))
        assertNull(KCats.fromMcc(1))
    }

    @Test fun textMapping() {
        assertEquals("food.groceries", KCats.fromText("АТБ-маркет 123")); assertEquals("food.groceries", KCats.fromText("сільпо"))
        assertEquals("transport.fuel", KCats.fromText("WOG АЗК")); assertEquals("transport.fuel", KCats.fromText("ОККО"))
        assertEquals("comm.mobile", KCats.fromText("Київстар поповнення"))
        assertEquals("food.household", KCats.fromText("Нова пошта"))
        assertEquals("comm.subs", KCats.fromText("NETFLIX.COM"))
        assertNull(KCats.fromText("щось незрозуміле"))
    }

    @Test fun everyCatHasGroup() {
        val groups = KCats.GROUPS.map { it.first }.toSet()
        assertTrue(KCats.ALL.all { it.group in groups })
        assertTrue(KCats.ALL.map { it.id }.toSet().size == KCats.ALL.size)
        assertNotNull(KCats.byId("other.other")); assertNotNull(KCats.byId("income.other"))
    }
}
