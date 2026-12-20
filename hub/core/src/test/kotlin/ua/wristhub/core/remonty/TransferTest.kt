package ua.wristhub.core.remonty

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Export a chosen set of objects; import a chosen set — each one added, or replacing the same object, the rest untouched. */
class TransferTest {
    private val a = Obj("a", "Квартира"); private val b = Obj("b", "Комора")
    private val full = Acquisition.ensure(Remonty(objects = listOf(a, b), categories = Defaults.categories(),
        stages = listOf(Stage("sa", "a", "Плитка"), Stage("sb", "b", "Полиці")),
        expenses = listOf(Expense("ea", "2026-01-01", 100_00, catId = "mat", objId = "a", stageId = "sa", dealId = "da"),
            Expense("eb", "2026-01-01", 200_00, catId = "mat", objId = "b"),
            Expense("common", "2026-01-01", 300_00, catId = "docs")),
        deals = listOf(Deal("da", "Плиточник", objId = "a", catId = "work", totalKop = 1_000_00)),
        rates = listOf(DayRate("2026-01-01", RateSource.NBU, 42.0)),
        baseline = Baseline("2026-01-01", listOf(a, b), listOf(Stage("sa", "a", "Плитка"), Stage("sb", "b", "Полиці"))),
        history = listOf(PlanChange("2026-01-02", "злито"))))

    @Test fun pickKeepsOnlyTheChosenObjects() {
        val p = RemontyTransfer.pick(full, setOf("a"), shared = false)
        assertEquals(listOf("a"), p.objects.map { it.id })
        assertEquals(setOf("sa", Acquisition.stageId("a")), p.stages.map { it.id }.toSet())
        assertEquals(listOf("ea"), p.expenses.map { it.id })
        assertEquals(listOf("da"), p.deals.map { it.id })
        assertEquals(full.rates, p.rates); assertEquals(full.categories, p.categories)
        assertEquals(listOf("a"), p.baseline!!.objects.map { it.id }); assertEquals(listOf("sa"), p.baseline!!.stages.map { it.id })
        assertTrue(p.history.isEmpty(), "plan history can name other objects — only with everything")
    }

    @Test fun pickEverythingIsTheWholeThing() {
        assertEquals(full, RemontyTransfer.pick(full, setOf("a", "b"), shared = true))
    }

    @Test fun sharedExpensesOnlyWhenAsked() {
        assertEquals(listOf("eb", "common"), RemontyTransfer.pick(full, setOf("b"), shared = true).expenses.map { it.id })
    }

    @Test fun importAddsANewObjectAndLeavesTheRest() {
        val here = RemontyTransfer.pick(full, setOf("b"), shared = false).copy(rates = listOf(DayRate("2026-02-01", RateSource.IF, 43.0)))
        val m = RemontyTransfer.merge(here, full, setOf("a"), shared = false)
        assertEquals(listOf("b", "a"), m.objects.map { it.id })
        assertEquals(setOf("eb", "ea"), m.expenses.map { it.id }.toSet())
        assertEquals(listOf("da"), m.deals.map { it.id })
        assertEquals(2, m.rates.size)
        assertEquals(setOf("a", "b"), m.baseline!!.objects.map { it.id }.toSet())
    }

    @Test fun importReplacesTheSameObjectWhole() {
        val edited = full.copy(objects = full.objects.map { if (it.id == "a") it.copy(name = "Квартира нова", areaM2 = 70.0) else it },
            expenses = full.expenses.filter { it.id != "ea" } + Expense("ea2", "2026-03-01", 500_00, catId = "mat", objId = "a"))
        val m = RemontyTransfer.merge(full, edited, setOf("a"), shared = false)
        assertEquals("Квартира нова", m.objects.single { it.id == "a" }.name)
        assertEquals(listOf("a", "b"), m.objects.map { it.id }, "keeps its place")
        assertEquals(setOf("eb", "common", "ea2"), m.expenses.map { it.id }.toSet(), "deleted there — gone here; others untouched")
        assertEquals(1, m.stages.count { it.capital && it.objId == "a" })
    }

    @Test fun sharedMergeByIdWhenChosen() {
        val there = full.copy(expenses = full.expenses.map { if (it.id == "common") it.copy(kop = 999_00) else it } +
            Expense("common2", "2026-01-05", 1_00, catId = "docs"))
        assertEquals(300_00, RemontyTransfer.merge(full, there, setOf("a"), shared = false).expenses.single { it.id == "common" }.kop)
        val m = RemontyTransfer.merge(full, there, emptySet(), shared = true)
        assertEquals(999_00, m.expenses.single { it.id == "common" }.kop)
        assertTrue(m.expenses.any { it.id == "common2" })
    }

    @Test fun missingCategoriesAreAddedOwnNamesKept() {
        val there = full.copy(categories = full.categories.map { if (it.id == "mat") it.copy(name = "Матеріали там") else it } + Category("x", "Нова"))
        val m = RemontyTransfer.merge(full, there, setOf("a"), shared = false)
        assertEquals("Матеріали", m.categories.single { it.id == "mat" }.name)
        assertEquals("Нова", m.categories.last().name)
    }

    @Test fun localBaselineStaysWhenTheFileHasNone() {
        val m = RemontyTransfer.merge(full, full.copy(baseline = null), setOf("a"), shared = false)
        assertEquals(full.baseline, m.baseline)
        assertNull(RemontyTransfer.merge(full.copy(baseline = null), full.copy(baseline = null), setOf("a"), shared = false).baseline)
    }

    @Test fun summaryOfAnObject() {
        assertEquals("1 етап · 1 витрата · 1 домовленість", RemontyTransfer.summary(full, "a"), "«Придбання» is always there — not counted")
        assertEquals("", RemontyTransfer.summary(Acquisition.ensure(full.copy(objects = full.objects + Obj("c", "Паркінг"))), "c"))
        assertEquals("1 витрата", RemontyTransfer.summary(full, null))
    }
}
