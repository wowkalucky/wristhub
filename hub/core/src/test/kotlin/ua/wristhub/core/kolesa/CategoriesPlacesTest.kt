package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CategoriesPlacesTest {
    @Test fun tiresAreNowWheels() = assertEquals("Колеса", KDefaults.categories().first { it.id == "tires" }.name)
    @Test fun oldDefaultNameUpgraded() {
        val old = Kolesa().copy(categories = Kolesa().categories.map { if (it.id == "tires") it.copy(name = "Шини") else it })
        assertEquals("Колеса", KolesaCodec.decode(KolesaCodec.encode(old))!!.categories.first { it.id == "tires" }.name)
    }
    @Test fun ownNameKept() {
        val mine = Kolesa().copy(categories = Kolesa().categories.map { if (it.id == "tires") it.copy(name = "Гума") else it })
        assertEquals("Гума", KolesaCodec.decode(KolesaCodec.encode(mine))!!.categories.first { it.id == "tires" }.name)
    }
    @Test fun addCategory() {
        val k = KOps.addCategory(Kolesa(), "Тюнінг", Group.SERVICE) { "x1" }
        val c = k.categories.last()
        assertEquals("c-x1", c.id); assertEquals("Тюнінг", c.name); assertEquals(Group.SERVICE, c.group)
    }
    @Test fun addDuplicateNameIsIgnored() = assertEquals(Kolesa().categories.size, KOps.addCategory(Kolesa(), " мийка ", Group.USE) { "x" }.categories.size)

    private fun rec(id: String, cat: String, place: String, date: String = "2027-01-0$id") = Rec(id, "v", date, 100, catId = cat, place = place)
    @Test fun placesSameCategoryFirstThenMostUsed() {
        val k = Kolesa(records = listOf(rec("1", "fuel", "WOG"), rec("2", "fuel", "OKKO"), rec("3", "fuel", "OKKO"), rec("4", "service", "СТО Схід"), rec("5", "fuel", " ")))
        assertEquals(listOf("СТО Схід", "OKKO", "WOG"), KPlaces.suggest(k, "service"))
        assertEquals(listOf("OKKO", "WOG", "СТО Схід"), KPlaces.suggest(k, "fuel"))
    }
    @Test fun placesCaseInsensitiveOnce() = assertTrue(KPlaces.suggest(Kolesa(records = listOf(rec("1", "fuel", "Okko"), rec("2", "fuel", "OKKO"))), "fuel").size == 1)
}
