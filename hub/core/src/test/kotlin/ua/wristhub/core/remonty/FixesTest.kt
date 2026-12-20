package ua.wristhub.core.remonty

import java.io.File
import ua.wristhub.core.SafeJsonFile
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Final-review fixes: each test reproduces one finding. */
class FixesTest {
    private val today = "2027-02-10"
    private fun base(expenses: List<Expense> = emptyList(), deals: List<Deal> = emptyList(), rates: List<DayRate> = listOf(DayRate("2027-01-01", RateSource.NBU, 40.0)), stages: List<Stage> = emptyList()) =
        Remonty(objects = listOf(Obj("flat", "Квартира", rooms = listOf(Room("k", "Кухня", 10.0), Room("b", "Санвузол", 5.0)))), categories = Defaults.categories(),
            stages = stages, expenses = expenses, deals = deals, rates = rates)

    // 1. An undecodable file is never replaced with empty data.
    @Test fun undecodableFileIsKeptAndSavesRefused() {
        val dir = Files.createTempDirectory("remonty").toFile()
        val f = File(dir, "remonty.json").apply { writeText("{\"objects\": [ broken") }
        val s = SafeJsonFile(f)
        assertNull(s.read()); assertTrue(s.broken)
        assertFalse(s.write("{}"), "refuses to overwrite")
        assertEquals("{\"objects\": [ broken", f.readText())
        assertTrue(dir.listFiles()!!.any { it.name.startsWith("remonty-unreadable-") })
        val ok = SafeJsonFile(File(dir, "other.json"))
        assertTrue(ok.write("x")); assertEquals("x", ok.read())
    }

    // 2. Payments already made consume the earliest planned lines.
    @Test fun partlyPaidScheduleConsumesEarliestLines() {
        val d = Deal("d", "Кухня", objId = "flat", catId = "furn", totalKop = 100_000_00,
            planned = listOf(Planned("2027-01-15", 50_000_00), Planned("2027-03-15", 50_000_00)))
        val r = base(expenses = listOf(Expense("p", "2027-01-15", 50_000_00, catId = "furn", objId = "flat", dealId = "d")), deals = listOf(d))
        assertEquals(listOf(Planned("2027-03-15", 50_000_00)), Money.openPlanned(d, r, today).map { it.first })
        assertNull(Money.dealWarning(d, r, today))
        val months = Forecast.months(r, "flat", today)
        assertEquals(50_000_00, months.single { it.month == "2027-03" }.committedKop)
        assertEquals(0, months.firstOrNull { it.month == "2027-02" }?.committedKop ?: 0)
    }

    // 3. No rate → unknown, never a made-up zero.
    @Test fun usdDealWithoutRateIsUnknown() {
        val d = Deal("d", "Меблі", objId = "flat", catId = "furn", totalUsdCents = 1_000_00)
        assertNull(Money.dealRemaining(d, base(deals = listOf(d), rates = emptyList()), today))
        val early = Expense("p", "2026-12-01", 4_000_00, catId = "furn", objId = "flat", dealId = "d") // before any rate
        assertNull(Money.dealRemaining(d, base(expenses = listOf(early), deals = listOf(d)), today))
        assertTrue(Forecast.totals(base(deals = listOf(d), rates = emptyList()), "flat", today).unknownRate)
        assertFalse(Forecast.totals(base(deals = listOf(d)), "flat", today).unknownRate)
    }

    // 4. НБУ is fetched for older expense and payment dates that have no rate of their own.
    @Test fun missingNbuDatesCoverOldExpenses() {
        val r = base(expenses = listOf(Expense("a", "2026-11-03", 1, catId = "mat"), Expense("b", "2027-01-01", 1, catId = "mat"),
            Expense("c", "2026-11-03", 1, catId = "mat"), Expense("u", "2026-10-01", 1, 5, catId = "mat")))
        assertEquals(listOf("2026-11-03"), RatesNeeded.nbuDates(r))
    }

    // 5. Merging must not close a dependency loop through another stage.
    @Test fun mergeRefusesLoopThroughAnotherStage() {
        val a = Stage("a", "flat", "Плитка", after = listOf("x")); val x = Stage("x", "flat", "Сантехніка", after = listOf("b")); val b = Stage("b", "flat", "Плитка")
        assertNull(PlanOps.mergeOrNull(base(stages = listOf(a, x, b)), "a", "b", today))
        assertNotNull(PlanOps.mergeOrNull(base(stages = listOf(a.copy(after = emptyList()), x, b)), "a", "b", today))
    }

    // 6. Hidden categories keep their budget when a stage is edited.
    @Test fun editingBudgetKeepsHiddenCategories() {
        val s = Stage("s", "flat", "Плитка", budget = mapOf("mat" to 100L, "tools" to 50L))
        assertEquals(mapOf("mat" to 70L, "tools" to 50L), PlanOps.editBudget(s, typed = mapOf("mat" to 70L), hiddenIds = setOf("tools")).budget)
    }

    // 7. Rooms typed as lines keep their ids by position, so a rename keeps every link.
    @Test fun roomRenameKeepsId() {
        val old = listOf(Room("k", "Кухня", 10.0), Room("b", "Санвузол", 5.0))
        var n = 0
        val out = Input.rooms("Кухня-вітальня 22,5\nСанвузол 5\nКомора", old) { "new${++n}" }
        assertEquals(listOf(Room("k", "Кухня-вітальня", 22.5), Room("b", "Санвузол", 5.0), Room("new1", "Комора", null)), out)
    }

    // 9. Today's dollars say «≈» when today's rate is an earlier day's.
    @Test fun todayRateCarriesApprox() {
        val book = RateBook(listOf(DayRate("2027-02-07", RateSource.NBU, 41.0)))
        assertEquals(41.0 to "≈ курс за 07.02", book.todayWithNote(RateSource.NBU, today))
        assertNull(RateBook(emptyList()).todayWithNote(RateSource.NBU, today))
    }

    // 10. The fixed plan's budget, to compare the forecast with.
    @Test fun baselineBudget() {
        val st = Stage("s", "flat", "Плитка", budget = mapOf("mat" to 300L))
        val r = PlanOps.fixBaseline(base(stages = listOf(st)).copy(objects = listOf(Obj("flat", "Квартира", reserveKop = 100L))), "2027-01-01")
        assertEquals(400L, Forecast.baselineBudget(r.copy(stages = listOf(st.copy(budget = mapOf("mat" to 900L)))), "flat"))
        assertNull(Forecast.baselineBudget(base(), "flat"))
    }
}
