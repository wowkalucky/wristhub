package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Time analysis: the renovation's span (fact, plan, deviation) and each stage's dates and duration. */
class TimingTest {
    private val today = "2026-12-20"
    private val r = Acquisition.ensure(Remonty(objects = listOf(Obj("a", "Квартира")), categories = Defaults.categories(),
        stages = listOf(
            Stage("s1", "a", "Демонтаж", planStart = "2026-11-01", planEnd = "2026-11-10", factStart = "2026-11-01", factEnd = "2026-11-15", done = true),
            Stage("s2", "a", "Стяжка", planStart = "2026-11-16", planEnd = "2026-12-31", factStart = "2026-11-20"),
            Stage("s3", "a", "Плитка", planStart = "2027-01-10", planEnd = "2027-01-31"),
            Stage("s4", "a", "Стеля"))))

    @Test fun stagesWithDatesDurationAndDeviation() {
        val t = Timing.of(r, "a", today)
        assertEquals(listOf("Демонтаж", "Стяжка", "Плитка"), t.stages.map { it.name }, "undated stages left out")
        val d = t.stages[0]
        assertEquals("2026-11-01" to "2026-11-15", d.start to d.end); assertEquals(15, d.days); assertEquals(10, d.planDays); assertEquals(5, d.delta)
        val s = t.stages[1]
        assertEquals(1, s.state); assertEquals("2026-11-20", s.start); assertNull(s.delta, "not finished — no deviation yet")
        assertEquals(0, t.stages[2].state)
    }

    @Test fun wholeRenovationSpan() {
        val t = Timing.of(r, "a", today)
        assertEquals("2026-11-01", t.start); assertEquals("2027-01-31", t.end)
        assertEquals("2026-11-01", t.planStart); assertEquals("2027-01-31", t.planEnd)
        assertEquals(92, t.days)
        assertEquals(50, t.elapsedDays) // 01.11 → 20.12 inclusive
        assertEquals("Стяжка", t.current?.name)
        assertEquals("Плитка", t.next?.name)
    }

    @Test fun finishedRenovationFromFactsOnly() {
        val done = r.copy(stages = listOf(Stage("x", "a", "Електрика", factStart = "2023-12-15", factEnd = "2023-12-15", done = true),
            Stage("y", "a", "Меблі й кухня", factStart = "2024-08-31", factEnd = "2024-10-31", done = true)))
        val t = Timing.of(done, "a", today)
        assertEquals("2023-12-15", t.start); assertEquals("2024-10-31", t.end); assertEquals(322, t.days)
        assertNull(t.planStart); assertNull(t.current); assertNull(t.next)
        assertEquals(listOf("Меблі й кухня", "Електрика"), t.longest(2).map { it.name })
    }
}
