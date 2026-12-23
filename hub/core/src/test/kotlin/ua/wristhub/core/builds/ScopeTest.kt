package ua.wristhub.core.builds

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** «Ремонти» always works on one object: the remembered one, else the first. */
class ScopeTest {
    private val r = Acquisition.ensure(Builds(objects = listOf(Obj("a", "Квартира"), Obj("b", "Комора")), categories = Defaults.categories(),
        stages = listOf(Stage("sa", "a", "Плитка"), Stage("sb", "b", "Полиці")),
        expenses = listOf(Expense("ea", "2026-01-01", 1_00, catId = "mat", stageId = "sa"), Expense("eb", "2026-01-01", 1_00, catId = "mat", objId = "b"))))

    @Test fun rememberedObjectElseFirst() {
        assertEquals("b", BuildsScope.current(r, "b"))
        assertEquals("a", BuildsScope.current(r, "gone"))
        assertEquals("a", BuildsScope.current(r, null))
        assertNull(BuildsScope.current(r.copy(objects = emptyList()), "b"))
    }

    @Test fun viewHoldsOnlyThatObject() {
        val v = BuildsScope.view(r, "a")
        assertEquals(listOf("a"), v.objects.map { it.id })
        assertEquals(setOf("sa", Acquisition.stageId("a")), v.stages.map { it.id }.toSet())
        assertEquals(listOf("ea"), v.expenses.map { it.id })
        assertEquals(r.categories, v.categories)
    }
}
