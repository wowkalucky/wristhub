package ua.wristhub.core.svitlo

import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Poltava's switching intervals («електроенергії може не бути») across state, ring, tomorrow and calendar. */
class SwitchingTest {
    // outage 09:30–12:30, switching 12:30–13:00, next outage 15:30–18:30
    private val day = Day("2026-12-12", listOf(Outage(570, 750), Outage(930, 1110)), listOf(Outage(750, 780), Outage(1110, 1140)))
    private fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 12, h, m, 0, 0, OutageCalendar.KYIV)
    private fun screen(h: Int, m: Int) = ScreenModel.build(true, "4.2", listOf(day), at(h, m).toInstant().toEpochMilli(), at(h, m), false, null)

    @Test fun duringSwitchingPowerIsComing() {
        val s = screen(12, 40)
        assertEquals("вмикають…", s.stateText); assertEquals("off", s.bulb)
        assertEquals("Черга 4.2 · світло з'явиться до 13:00", s.line1)
        assertEquals("з'явиться до 13:00", s.short)
        assertEquals(20, s.minutesToChange)
    }

    @Test fun ringDrawsSwitchingDashedOnTop() {
        val s = screen(11, 0)
        assertEquals(listOf(Arc(750, 780, ScreenModel.OUTAGE, dashed = true), Arc(1110, 1140, ScreenModel.OUTAGE, dashed = true)), s.arcs.filter { it.dashed })
        val past = screen(14, 0)
        assertEquals(Arc(750, 780, ScreenModel.PAST, dashed = true), past.arcs.first { it.dashed })
    }

    @Test fun whileOffTheMainLineKeepsTheCertainEnd() {
        assertEquals("Черга 4.2 · увімкнуть: 12:30", screen(11, 0).line1)
    }

    @Test fun tomorrowRowsCountLightFromTheEndOfSwitching() {
        val rows = DayPlan.rows(day.outages, day.maybe)
        assertEquals(OutageRow(Outage(570, 750), 180, 150, false, 780), rows[0]) // light 13:00 → 15:30
        assertEquals(OutageRow(Outage(930, 1110), 180, 300, true, 1140), rows[1])
    }

    @Test fun calendarEventRunsToTheEndOfSwitching() {
        val ev = OutageCalendar.events("4.2", listOf(day))
        assertEquals(30 * 60_000L, ev[0].endMs - at(12, 30).toInstant().toEpochMilli())
        assertTrue(ev.all { it.key.startsWith("svitlo:4.2:") })
    }

    @Test fun codecKeepsSwitching() {
        assertEquals("4.2" to listOf(day), DaysCodec.decode(DaysCodec.encode("4.2", listOf(day))))
    }
}
