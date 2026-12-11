package ua.wristhub.core.svitlo

import kotlin.test.Test
import kotlin.test.assertEquals

class DayPlanTest {
    @Test fun alternatesOnAndOffAcrossTheWholeDay() {
        val p = DayPlan.of(listOf(Outage(480, 630), Outage(990, 1200)))
        assertEquals(listOf(
            Segment(0, 480, true), Segment(480, 630, false), Segment(630, 990, true),
            Segment(990, 1200, false), Segment(1200, 1440, true),
        ), p.segments)
        assertEquals(150 + 210, p.offMinutes)
    }

    @Test fun outagesAtTheEdgesLeaveNoEmptyWindows() {
        val p = DayPlan.of(listOf(Outage(0, 150), Outage(1320, 1440)))
        assertEquals(listOf(Segment(0, 150, false), Segment(150, 1320, true), Segment(1320, 1440, false)), p.segments)
        assertEquals(270, p.offMinutes)
        assertEquals(listOf(Segment(0, 1440, true)), DayPlan.of(emptyList()).segments)
    }

    @Test fun durationText() {
        assertEquals("2 год 30 хв", DayPlan.duration(150))
        assertEquals("8 год", DayPlan.duration(480))
        assertEquals("45 хв", DayPlan.duration(45))
        assertEquals("24 год", DayPlan.duration(1440))
    }
}
