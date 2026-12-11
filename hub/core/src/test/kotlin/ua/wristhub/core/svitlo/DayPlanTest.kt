package ua.wristhub.core.svitlo

import kotlin.test.Test
import kotlin.test.assertEquals

class DayPlanTest {
    @Test fun rowPerOutageWithLightUntilTheNextOne() {
        val rows = DayPlan.rows(listOf(Outage(480, 630), Outage(990, 1200)))
        assertEquals(listOf(OutageRow(Outage(480, 630), 150, 360, false), OutageRow(Outage(990, 1200), 210, 240, true)), rows)
        assertEquals(OutageRow(Outage(1320, 1440), 120, 0, true), DayPlan.rows(listOf(Outage(1320, 1440))).single())
    }

    @Test fun hoursWithOneDecimal() {
        assertEquals("2.5", DayPlan.hours(150))
        assertEquals("6.0", DayPlan.hours(360))
        assertEquals("0.8", DayPlan.hours(45))
    }
}
