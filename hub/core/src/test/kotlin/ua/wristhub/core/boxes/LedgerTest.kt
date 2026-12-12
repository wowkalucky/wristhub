package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LedgerTest {
    private val boxes = listOf(Box("b1", "Бокс 1", 100, "2026-09"), Box("b2", "Бокс 2", 200, "2026-09"), Box("b3", "Бокс 3", 300, "2026-09"))
    private fun sheet(m: String, total: Int, vararg r: Pair<String, Int?>) = MonthSheet(m, total, 1000.0, mapOf(*r))

    @Test fun closeAllReported() {
        val l = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to 210, "b3" to 305))), "2026-10")
        val s = l.months.single()
        assertTrue(s.closed); assertEquals(mapOf("b1" to 12, "b2" to 12, "b3" to 6), s.kwh) // deltas 10,10,5; D=5 → 2,2,1
        assertEquals(30000L, s.kop.values.sum())
    }

    @Test fun lateReportAdjusts() {
        var l = Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to 305)))
        l = Boxes.close(l, "2026-10")
        assertEquals(mapOf("b1" to 10000L, "b2" to 15000L, "b3" to 5000L), l.months[0].kop); assertEquals(setOf("b2"), l.months[0].estimated)
        l = Boxes.close(l.copy(months = l.months + sheet("2026-11", 20, "b1" to 118, "b2" to 222, "b3" to 309)), "2026-11")
        val oct = l.months[0]; val nov = l.months[1]
        assertEquals(mapOf("b1" to 10000L, "b2" to 15000L, "b3" to 5000L), oct.kop) // closed month untouched
        assertEquals(emptySet(), oct.estimated)
        assertEquals(mapOf("b1" to 8, "b2" to 8, "b3" to 4), nov.kwh) // b2: 22 kWh → Oct 13 / Nov 9; D = -1 taken back by consumption
        assertEquals(mapOf("b1" to 1000L, "b2" to -1000L), nov.adjustments.associate { it.boxId to it.kop })
        assertTrue(nov.adjustments.all { it.forMonth == "2026-10" && it.note.contains("Бокс 2") })
    }

    @Test fun twoMissingOneLate() {
        var l = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to null))), "2026-10")
        l = Boxes.close(l.copy(months = l.months + sheet("2026-11", 20, "b1" to 118, "b2" to 222, "b3" to null)), "2026-11")
        assertEquals(setOf("b3"), l.months[0].estimated)
        assertEquals(mapOf("b2" to 3000L, "b3" to -3000L), l.months[1].adjustments.associate { it.boxId to it.kop })
        assertEquals(0L, l.months[1].adjustments.sumOf { it.kop })
    }

    @Test fun lowerReadingIsInvalid() {
        val l = Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 99, "b2" to 210, "b3" to 305)))
        assertEquals(listOf("Бокс 1: показник менший за попередній (100)"), Boxes.problems(l, "2026-10"))
    }

    @Test fun yearlyTotals() {
        var l = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to 305))), "2026-10")
        l = Boxes.close(l.copy(months = l.months + sheet("2026-11", 20, "b1" to 118, "b2" to 222, "b3" to 309)), "2026-11")
        val y = Boxes.yearly(l, 2026)
        assertEquals(listOf("2026-10", "2026-11"), y.months)
        val b1 = y.rows.first { it.box.id == "b1" }
        assertEquals(18000L, b1.chargedKop); assertEquals(1000L, b1.adjustKop); assertEquals(19000L, b1.totalKop)
        assertEquals(50000L, y.rows.sumOf { it.totalKop }) // Σ bills
    }

    @Test fun codecRoundTrip() {
        val l = Boxes.close(Ledger(boxes, DiffMode.PROPORTIONAL, listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to 305))), "2026-10")
        assertEquals(l, LedgerCodec.decode(LedgerCodec.encode(l)))
    }

    @Test fun secondLateReporterDoesNotRepeatTheFirstCorrection() {
        var l = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to null))), "2026-10")
        l = Boxes.close(l.copy(months = l.months + sheet("2026-11", 20, "b1" to 118, "b2" to 222, "b3" to null)), "2026-11")
        l = Boxes.close(l.copy(months = l.months + sheet("2026-12", 10, "b1" to 120, "b2" to 226, "b3" to 312)), "2026-12")
        // October, all known in the end: b1 10, b2 13, b3 = share of 12 over Oct/Nov/Dec by totals 30/20/10 → 6; D = 30-29 = 1 → b1 gets it
        val octAdj = l.months.flatMap { it.adjustments }.filter { it.forMonth == "2026-10" }.groupBy { it.boxId }.mapValues { e -> e.value.sumOf { it.kop } }
        val charged = l.months[0].kop
        assertEquals(mapOf("b1" to 11000L, "b2" to 13000L, "b3" to 6000L), charged.mapValues { (id, k) -> k + (octAdj[id] ?: 0L) })
        assertEquals(0L, l.months.flatMap { it.adjustments }.sumOf { it.kop })
    }

    @Test fun boxThatStartsLaterIsNotInEarlierMonths() {
        val l = Ledger(boxes + Box("b4", "Бокс 4", 0, "2026-10"), months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to 210, "b3" to null)))
        val s = Boxes.close(l, "2026-10").months.single()
        assertEquals(setOf("b1", "b2", "b3"), s.kop.keys) // b4 only from November
    }

    @Test fun monthsCloseInOrder() {
        val l = Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110), sheet("2026-11", 20, "b1" to 118)))
        assertEquals(listOf("спершу закрий жовтень 2026"), Boxes.problems(l, "2026-11"))
    }

    @Test fun removedBoxKeepsZeroSumRecalculation() {
        var l = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to 305))), "2026-10")
        l = l.copy(boxes = l.boxes.filter { it.id != "b3" }) // b3 left after October
        l = Boxes.close(l.copy(months = l.months + sheet("2026-11", 20, "b1" to 118, "b2" to 222)), "2026-11")
        assertEquals(0L, l.months[1].adjustments.sumOf { it.kop })
    }

    @Test fun reopenRestoresExactlyWhatTheCloseResolved() {
        var l = Boxes.close(Ledger(boxes, months = listOf(sheet("2026-10", 30, "b1" to 110, "b2" to null, "b3" to null))), "2026-10")
        l = Boxes.close(l.copy(months = l.months + sheet("2026-11", 20, "b1" to 118, "b2" to 222, "b3" to null)), "2026-11")
        val before = l
        l = Boxes.close(l.copy(months = l.months + sheet("2026-12", 10, "b1" to 120, "b2" to 226, "b3" to 312)), "2026-12")
        val back = Boxes.reopen(l, "2026-12")
        assertEquals(before.months, back.months.filter { it.month != "2026-12" })
        assertEquals(false, back.months.last().closed)
    }
}
