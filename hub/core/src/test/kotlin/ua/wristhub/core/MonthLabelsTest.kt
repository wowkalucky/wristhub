package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MonthLabelsTest {
    @Test fun numberWithYearOnFirstAndJanuary() =
        assertEquals(listOf("25.11", "12", "26.1", "2"), listOf("2025-11", "2025-12", "2026-01", "2026-02").let { ms -> ms.indices.map { MonthLabels.axis(ms, it) } })
    @Test fun singleMonth() = assertEquals("26.7", MonthLabels.axis(listOf("2026-07"), 0))
    @Test fun notAMonthStaysAsIs() = assertEquals("Q1", MonthLabels.axis(listOf("Q1"), 0))
}
