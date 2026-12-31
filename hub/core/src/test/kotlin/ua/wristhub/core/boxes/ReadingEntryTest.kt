package ua.wristhub.core.boxes

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingEntryTest {
    @Test fun noReadingYetStartsAsNotSubmitted() = assertEquals(true, Boxes.startsAsNone(null))
    @Test fun aReadingStartsAsSubmitted() = assertEquals(false, Boxes.startsAsNone(1200))

    @Test fun theSameReadingAsBeforeIsSavedAsZero() = assertEquals(true to 1200, Boxes.readingEntry(has = false, none = false, value = 1200))
    @Test fun aPaymentAloneRecordsNoReading() = assertEquals(false to null, Boxes.readingEntry(has = false, none = true, value = 1200))
    @Test fun markingNotSubmittedClearsAReading() = assertEquals(true to null, Boxes.readingEntry(has = true, none = true, value = 1250))
    @Test fun aChangedReadingIsSaved() = assertEquals(true to 1250, Boxes.readingEntry(has = true, none = false, value = 1250))

    @Test fun zeroKwhCountsAsSubmittedWhenClosing() {
        val l = Ledger(boxes = listOf(Box("a", "Бокс 1", 1200, "2026-10"), Box("b", "Бокс 2", 500, "2026-10")),
            months = listOf(MonthSheet("2026-11", 100, 400.0, mapOf("a" to 1200, "b" to 600))))
        val m = Boxes.close(l, "2026-11").months.single()
        assertEquals(false, "a" in m.estimated); assertEquals(0, m.kwh["a"])
    }
}
