package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanOpsTest {
    private val today = "2027-01-10"
    private val a = Stage("a", "flat", "Плитка", listOf("bath"), "2027-01-05", "2027-01-20", mapOf("mat" to 100_00, "work" to 50_00),
        factStart = "2027-01-06", factEnd = "2027-01-18", done = true, notes = listOf(Note("2027-01-07", "старт")))
    private val b = Stage("b", "flat", "Плитка", listOf("kit"), "2027-01-02", "2027-01-25", mapOf("mat" to 30_00),
        after = listOf("x"), factStart = "2027-01-03", notes = listOf(Note("2027-01-04", "почали")))
    private val x = Stage("x", "flat", "Електрика")
    private val y = Stage("y", "flat", "Фарбування", after = listOf("b", "a"))
    private val base = Remonty(objects = listOf(Obj("flat", "Квартира", rooms = listOf(Room("bath", "Санвузол", 5.0), Room("kit", "Кухня", 15.0)))),
        categories = Defaults.categories(), stages = listOf(a, b, x, y),
        expenses = listOf(Expense("e1", "2027-01-06", 10_00, catId = "mat", stageId = "b"), Expense("e2", "2027-01-06", 20_00, catId = "mat", stageId = "b")),
        deals = listOf(Deal("d1", "Плитка", stageId = "b", catId = "mat", totalKop = 40_00)))

    @Test fun mergeUnionsRoomsSumsBudgetsMovesMoney() {
        val m = PlanOps.merge(base, "a", "b", today)
        val s = m.stages.single { it.id == "a" }
        assertNull(m.stages.firstOrNull { it.id == "b" })
        assertEquals(listOf("bath", "kit"), s.roomIds)
        assertEquals(mapOf("mat" to 130_00L, "work" to 50_00L), s.budget)
        assertTrue(m.expenses.all { it.stageId == "a" }); assertEquals("a", m.deals.single().stageId)
    }

    @Test fun mergeDatesAndFacts() {
        val s = PlanOps.merge(base, "a", "b", today).stages.single { it.id == "a" }
        assertEquals("2027-01-02", s.planStart); assertEquals("2027-01-25", s.planEnd)
        assertEquals("2027-01-03", s.factStart); assertNull(s.factEnd, "b is not finished"); assertEquals(false, s.done)
        assertEquals(listOf("2027-01-04", "2027-01-07"), s.notes.map { it.date })
    }

    @Test fun mergeRewiresDependenciesWithoutSelfLoop() {
        val m = PlanOps.merge(base, "a", "b", today)
        assertEquals(listOf("x"), m.stages.single { it.id == "a" }.after)
        assertEquals(listOf("a"), m.stages.single { it.id == "y" }.after)
    }

    @Test fun splitMovesChosenMoneyAndSharesBudget() {
        val (s, newId) = PlanOps.split(base, "b", listOf("kit"), setOf("e2"), setOf("d1"), 0.25, emptyMap(), today)
        val old = s.stages.single { it.id == "b" }; val new = s.stages.single { it.id == newId }
        assertEquals(mapOf("mat" to 22_50L), old.budget); assertEquals(mapOf("mat" to 7_50L), new.budget)
        assertEquals(emptyList(), old.roomIds); assertEquals(listOf("kit"), new.roomIds)
        assertEquals(listOf("b", newId), s.expenses.map { it.stageId }); assertEquals(newId, s.deals.single().stageId)
        assertEquals(b.planStart, new.planStart); assertEquals(listOf("x"), new.after); assertNull(new.factStart)
    }

    @Test fun splitAsksDependents() {
        val (s, newId) = PlanOps.split(base, "b", listOf("kit"), emptySet(), emptySet(), 0.5, mapOf("y" to setOf("b", "NEW")), today)
        assertEquals(listOf("b", newId, "a").sorted(), s.stages.single { it.id == "y" }.after.sorted())
    }

    @Test fun fixBaselineReplacesSnapshot() {
        val one = PlanOps.fixBaseline(base, "2027-01-01")
        val two = PlanOps.fixBaseline(one.copy(stages = one.stages.drop(1)), today)
        assertEquals("2027-01-10", two.baseline!!.date); assertEquals(3, two.baseline!!.stages.size)
    }

    @Test fun dependencyCycleRefused() {
        assertNull(PlanOps.addDependency(base, "b", "y"), "y already waits for b")
        assertNotNull(PlanOps.addDependency(base, "x", "a"))
        assertEquals(listOf("a"), PlanOps.addDependency(base, "x", "a")!!.stages.single { it.id == "x" }.after)
    }

    @Test fun everyOpLogsHistory() {
        assertEquals(1, PlanOps.merge(base, "a", "b", today).history.size)
        assertEquals(1, PlanOps.split(base, "b", listOf("kit"), emptySet(), emptySet(), 0.5, emptyMap(), today).first.history.size)
        assertEquals(1, PlanOps.fixBaseline(base, today).history.size)
        assertEquals(1, PlanOps.addDependency(base, "x", "a")!!.history.size)
    }
}
