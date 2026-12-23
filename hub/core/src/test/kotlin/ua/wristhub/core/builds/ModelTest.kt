package ua.wristhub.core.builds

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModelTest {
    @Test fun defaultsHaveTheAgreedCategories() {
        val c = Defaults.categories()
        assertEquals(listOf("Електрика", "Освітлення", "Опалення", "Кондиціонування й вентиляція", "Сантехніка", "Слабкострум",
            "Робота", "Документи", "Дизайн і нагляд", "Виконроб", "Матеріали", "Двері й вікна", "Меблі", "Побутова техніка", "Текстиль і декор",
            "Доставка, вантажники, вивіз сміття", "Інструмент"), c.map { it.name })
        assertEquals(6, c.count { it.engineering })
        assertEquals(c.size, c.map { it.id }.toSet().size)
        assertEquals(listOf("Квартира"), Defaults.empty().objects.map { it.name })
    }

    @Test fun codecRoundTrips() {
        val r = Defaults.empty().let { e ->
            e.copy(
                stages = listOf(Stage("s1", e.objects[0].id, "Плитка", listOf(), "2027-01-10", "2027-02-01", mapOf("mat" to 100_00), listOf())),
                expenses = listOf(Expense("e1", "2027-01-12", 500_00, 11_00, "mat", e.objects[0].id, "s1")),
                deals = listOf(Deal("d1", "Двері", "", e.objects[0].id, null, "doors", null, 2000_00, listOf(Planned("2027-03-01", null, 1000_00)))),
                rates = listOf(DayRate("2027-01-12", RateSource.NBU, 45.25, false)),
            )
        }
        assertEquals(r, BuildsCodec.decode(BuildsCodec.encode(r)))
    }

    @Test fun unknownFieldsAreIgnored() {
        val text = BuildsCodec.encode(Defaults.empty()).replaceFirst("{", """{"future":42,""")
        assertEquals(Defaults.empty().objects, BuildsCodec.decode(text)!!.objects)
    }

    @Test fun garbageIsNull() {
        assertNull(BuildsCodec.decode("nope")); assertNull(BuildsCodec.decode(null))
    }

    @Test fun defaultWorkTypes() {
        val w = Defaults.workTypes()
        assertEquals("Демонтаж", w.first()); assertEquals(w.size, w.toSet().size)
        // Coarse stages, in the order work usually goes.
        assertEquals(listOf("Демонтаж", "Стяжка", "Електрика", "Сантехніка", "Опалення й вентиляція", "Вікна й двері", "Стіни", "Стеля", "Плитка",
            "Підлога", "Меблі й кухня", "Прибирання"), w)
    }
}
