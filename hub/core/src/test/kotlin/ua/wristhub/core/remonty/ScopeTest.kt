package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** «Ремонти» always works on one object: the remembered one, else the first. */
class ScopeTest {
    private val r = Acquisition.ensure(Remonty(objects = listOf(Obj("a", "Квартира"), Obj("b", "Комора")), categories = Defaults.categories(),
        stages = listOf(Stage("sa", "a", "Плитка"), Stage("sb", "b", "Полиці")),
        expenses = listOf(Expense("ea", "2026-01-01", 1_00, catId = "mat", stageId = "sa"), Expense("eb", "2026-01-01", 1_00, catId = "mat", objId = "b"))))

    @Test fun rememberedObjectElseFirst() {
        assertEquals("b", RemontyScope.current(r, "b"))
        assertEquals("a", RemontyScope.current(r, "gone"))
        assertEquals("a", RemontyScope.current(r, null))
        assertNull(RemontyScope.current(r.copy(objects = emptyList()), "b"))
    }

    @Test fun viewHoldsOnlyThatObject() {
        val v = RemontyScope.view(r, "a")
        assertEquals(listOf("a"), v.objects.map { it.id })
        assertEquals(setOf("sa", Acquisition.stageId("a")), v.stages.map { it.id }.toSet())
        assertEquals(listOf("ea"), v.expenses.map { it.id })
        assertEquals(r.categories, v.categories)
    }
}
