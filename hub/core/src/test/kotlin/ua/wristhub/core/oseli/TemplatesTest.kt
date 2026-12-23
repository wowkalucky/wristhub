package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemplatesTest {
    private var n = 0
    private fun t(kind: Kind) = OTemplates.types("h", kind) { "id${n++}" }

    @Test fun flat() {
        val ts = t(Kind.FLAT)
        assertEquals(listOf("Світло", "Газ", "Розподіл газу", "Вода", "Каналізація", "Опалення", "Утримання будинку", "Сміття", "Інтернет"), ts.map { it.name })
        val by = ts.associateBy { it.name }
        assertEquals(Basis.METERED, by.getValue("Світло").basis); assertEquals("кВт·год", by.getValue("Світло").unit)
        assertEquals("м³", by.getValue("Газ").unit); assertEquals("м³", by.getValue("Вода").unit)
        assertEquals(Basis.PER_PERSON, by.getValue("Сміття").basis)
        assertEquals(by.getValue("Вода").id, by.getValue("Каналізація").sameQtyAs)
        assertTrue(ts.all { it.homeId == "h" })
    }

    @Test fun house() {
        val ts = t(Kind.HOUSE)
        assertEquals(listOf("Світло", "Газ", "Розподіл газу", "Вода", "Сміття", "Інтернет", "Охорона", "Утримання території", "Ремонт техніки"), ts.map { it.name })
        assertEquals(listOf("Утримання території", "Ремонт техніки"), ts.filter { it.irregular }.map { it.name })
    }

    @Test fun rentedAndOther() {
        assertEquals(listOf("Оренда", "Світло", "Газ", "Вода", "Інтернет"), t(Kind.RENTED).map { it.name })
        assertEquals(emptyList(), t(Kind.OTHER))
    }

    @Test fun catalogHasIncome() {
        val by = OTemplates.catalog.associateBy { it.name }
        assertEquals(Sign.INCOME, by.getValue("Оренда (дохід)").sign)
        assertEquals(Sign.INCOME, by.getValue("Сонячна енергія").sign); assertEquals("кВт·год", by.getValue("Сонячна енергія").unit)
    }
}
