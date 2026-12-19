package ua.wristhub.core.boxes

import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenMonthsTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"), Box("t", "Технічне", 0, "2026-09", technical = true))
    private fun sheet(m: String, total: Int, vararg r: Pair<String, Int?>) = MonthSheet(m, total, 1000.0, mapOf(*r))
    private val dec = YearMonth.of(2026, 12)
    private val closedOct = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to 215))), "2026-10")

    @Test fun monthsAfterTheLastClosedUpToLastMonthAreOpen() {
        val l = closedOct
        assertEquals(listOf("2026-11"), OpenMonths.list(l, emptyMap(), dec).map { it.month })
        assertEquals(listOf("2026-11", "2026-12"), OpenMonths.list(l, emptyMap(), YearMonth.of(2027, 1)).map { it.month })
    }

    @Test fun theRunningMonthIsNotOpenYet() {
        assertEquals(emptyList(), OpenMonths.list(closedOct, emptyMap(), YearMonth.of(2026, 11)))
    }

    @Test fun unclosedSheetsAreOpenEvenWithoutAClosedMonth() {
        val l = Ledger(boxes, months = listOf(sheet("2026-10", -1, "b1" to 110)))
        assertEquals(listOf("2026-10", "2026-11"), OpenMonths.list(l, emptyMap(), dec).map { it.month })
    }

    @Test fun noBoxesNoOpenMonths() {
        assertEquals(emptyList(), OpenMonths.list(Ledger(emptyList()), emptyMap(), dec))
    }

    @Test fun kwhFromTheSheetElseTheCabinet() {
        val l = closedOct.copy(months = closedOct.months + sheet("2026-11", 42))
        assertEquals(42, OpenMonths.list(l, mapOf("2026-11" to 50), dec).single().kwh)
        assertEquals(50, OpenMonths.list(closedOct, mapOf("2026-11" to 50), dec).single().kwh)
        assertNull(OpenMonths.list(closedOct, emptyMap(), dec).single().kwh)
    }

    @Test fun reportedAndMissingCountOnlyLiveBoxes() {
        val l = closedOct.copy(months = closedOct.months + sheet("2026-11", 42, "b1" to 120, "b2" to null))
        val m = OpenMonths.list(l, emptyMap(), dec).single()
        assertEquals(1, m.reported); assertEquals(2, m.boxes); assertEquals(listOf("Б2"), m.missing)
        assertEquals(listOf("Б1", "Б2"), m.all)
    }

    @Test fun statusLine() {
        val waiting = OpenMonths.list(closedOct, emptyMap(), dec).single()
        assertEquals("чекаємо кВт·год з кабінету", waiting.status)
        val missing = OpenMonths.list(closedOct, mapOf("2026-11" to 40), dec).single()
        assertEquals("не подали: Б1, Б2", missing.status)
        assertFalse(missing.ready)
        val all = closedOct.copy(months = closedOct.months + sheet("2026-11", 42, "b1" to 120, "b2" to 225))
        val ready = OpenMonths.list(all, emptyMap(), dec).single()
        assertTrue(ready.ready); assertEquals("усі подали — можна закривати", ready.status)
    }

    @Test fun onlyTheOldestOpenMonthCanBeClosed() {
        val all = closedOct.copy(months = closedOct.months + sheet("2026-11", 42, "b1" to 120, "b2" to 225) + sheet("2026-12", 40, "b1" to 130, "b2" to 235))
        val (nov, decm) = OpenMonths.list(all, emptyMap(), YearMonth.of(2027, 1))
        assertTrue(nov.ready); assertFalse(decm.ready)
        assertEquals("усі подали · спершу закрий листопад 2026", decm.status)
    }

    @Test fun cabinetIsDueOnlyWhileAnOpenMonthWaitsForKwh() {
        val h = 3600_000L
        assertTrue(OpenMonths.cabinetDue(closedOct, emptyMap(), lastTryMs = 0, nowMs = 10 * h, now = dec))
        assertFalse(OpenMonths.cabinetDue(closedOct, emptyMap(), lastTryMs = 5 * h, nowMs = 10 * h, now = dec), "not twice in 6 h")
        assertTrue(OpenMonths.cabinetDue(closedOct, emptyMap(), lastTryMs = 4 * h, nowMs = 10 * h, now = dec))
        assertFalse(OpenMonths.cabinetDue(closedOct, mapOf("2026-11" to 40), lastTryMs = 0, nowMs = 10 * h, now = dec), "already known")
        assertFalse(OpenMonths.cabinetDue(closedOct, emptyMap(), lastTryMs = 0, nowMs = 10 * h, now = YearMonth.of(2026, 11)), "nothing open")
    }

    @Test fun cabinetFillsEmptyOrItsOwnTotalsOnly() {
        val l = closedOct.copy(months = closedOct.months + sheet("2026-11", -1) + sheet("2026-12", 33))
        val out = OpenMonths.applyCabinet(l, previous = mapOf("2026-12" to 30), fresh = mapOf("2026-10" to 99, "2026-11" to 40, "2026-12" to 35))
        assertEquals(30, out.months.first { it.month == "2026-10" }.totalKwh, "closed month untouched")
        assertEquals(40, out.months.first { it.month == "2026-11" }.totalKwh)
        assertEquals(33, out.months.first { it.month == "2026-12" }.totalKwh, "typed by hand stays")
        val own = OpenMonths.applyCabinet(l, previous = mapOf("2026-12" to 33), fresh = mapOf("2026-12" to 35))
        assertEquals(35, own.months.first { it.month == "2026-12" }.totalKwh)
    }

    @Test fun distributionOfAnyMonthForTheReport() {
        val l = Boxes.close(closedOct.copy(months = closedOct.months + sheet("2026-11", 42, "b1" to 120, "b2" to null)), "2026-11")
        val nov = OpenMonths.distribution(l, emptyMap(), "2026-11")
        assertEquals(42, nov.kwh); assertEquals(listOf("Б1", "Б2"), nov.all); assertEquals(listOf("Б2"), nov.missing, "closed: estimated boxes")
        val open = OpenMonths.distribution(closedOct, mapOf("2026-11" to 50), "2026-11")
        assertEquals(50, open.kwh); assertEquals(listOf("Б1", "Б2"), open.missing, "open: no readings yet")
        val restored = closedOct.copy(months = listOf(closedOct.months[0].copy(restored = true, approx = setOf("b1"))))
        assertEquals(listOf("Б1"), OpenMonths.distribution(restored, emptyMap(), "2026-10").missing, "restored: ≈ boxes")
        assertEquals(emptyList(), OpenMonths.distribution(closedOct, emptyMap(), "2026-10").missing)
    }

    @Test fun theRunningMonthCountsOnceItHasData() {
        val typed = closedOct.copy(months = closedOct.months + sheet("2026-11", 42))
        assertEquals(listOf("2026-11"), OpenMonths.list(typed, emptyMap(), YearMonth.of(2026, 11)).map { it.month }, "kWh typed in")
        val reading = closedOct.copy(months = closedOct.months + sheet("2026-11", -1, "b1" to 120))
        assertEquals(listOf("2026-11"), OpenMonths.list(reading, emptyMap(), YearMonth.of(2026, 11)).map { it.month }, "a reading in")
        val blank = closedOct.copy(months = closedOct.months + sheet("2026-11", -1, "b1" to null))
        assertEquals(emptyList(), OpenMonths.list(blank, emptyMap(), YearMonth.of(2026, 11)), "an empty sheet is not a month to chase")
    }

    @Test fun theCabinetIsNotAskedForTheRunningMonth() {
        val reading = closedOct.copy(months = closedOct.months + sheet("2026-11", -1, "b1" to 120))
        assertFalse(OpenMonths.cabinetDue(reading, emptyMap(), lastTryMs = 0, nowMs = 10 * 3600_000L, now = YearMonth.of(2026, 11)))
    }
}
