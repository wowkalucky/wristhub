package ua.wristhub.core.svitlo

import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PowerStateTest {
    private val d = LocalDate.of(2026, 12, 2)
    private val today = Day("2026-12-02", listOf(Outage(480, 630), Outage(990, 1200)))
    private val days = listOf(today)
    private fun ms(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 2, h, m, 0, 0, OutageCalendar.KYIV).toInstant().toEpochMilli()
    private fun at(h: Int, m: Int, fetched: Long? = ms(h, m)) = PowerState.compute(days, d, h * 60 + m, ms(h, m), fetched)

    @Test fun onWithNextOutage() {
        val s = at(11, 20)
        assertEquals("on", s.kind)
        assertEquals(Next(990, 0, false), s.next)
        assertEquals("Черга 6.2 · наступне: 16:30", PowerState.statusLine("6.2", s))
    }

    @Test fun offShowsWhenPowerReturns() {
        val s = at(17, 40)
        assertEquals("off", s.kind)
        assertEquals("Черга 6.2 · увімкнуть: 20:00", PowerState.statusLine("6.2", s))
    }

    @Test fun offPastMidnightPointsToTomorrow() {
        val late = listOf(Day("2026-12-02", listOf(Outage(1320, 1440))), Day("2026-12-03", listOf(Outage(0, 150))))
        val s = PowerState.compute(late, d, 1400, ms(23, 20), ms(23, 20))
        assertEquals(Next(150, 1, true), s.next)
        assertEquals("Черга 6.2 · увімкнуть: завтра 02:30", PowerState.statusLine("6.2", s))
    }

    @Test fun staleIsUnknownButKeepsToday() {
        val s = at(15, 0, fetched = ms(12, 59))
        assertEquals("unknown", s.kind); assertEquals("stale", s.reason); assertEquals(today, s.today)
    }

    @Test fun emptyDayAndMissingDay() {
        val e = PowerState.compute(listOf(Day("2026-12-02", emptyList())), d, 600, ms(10, 0), ms(10, 0))
        assertEquals("on", e.kind); assertEquals("empty", e.reason)
        assertEquals("відключень не заплановано", PowerState.statusLine("6.2", e))
        val m = PowerState.compute(listOf(Day("2026-12-01", emptyList())), d, 600, ms(10, 0), ms(10, 0))
        assertEquals("no-today", m.reason)
        assertEquals("немає даних", PowerState.statusLine("6.2", m))
        assertEquals("nodata", PowerState.compute(null, d, 600, ms(10, 0), ms(10, 0)).reason)
    }

    @Test fun updatedLineSameDayAndOtherDay() {
        val now = ZonedDateTime.of(2026, 12, 2, 12, 0, 0, 0, OutageCalendar.KYIV)
        assertEquals("оновлено 11:05", PowerState.updatedLine(ms(11, 5), now))
        assertEquals("оновлено 01.12 09:46", PowerState.updatedLine(ms(9, 46) - 86_400_000, now))
        assertEquals("немає даних", PowerState.updatedLine(null, now))
    }

    @Test fun codecRoundTripAndGarbage() {
        val s = DaysCodec.encode("6.2", days)
        assertEquals("6.2" to days, DaysCodec.decode(s))
        assertNull(DaysCodec.decode("nope"))
        assertNull(DaysCodec.decode(null))
    }

    @Test fun midnightReadsAsZeroHundred() {
        val late = listOf(Day("2026-12-02", listOf(Outage(1320, 1440))), Day("2026-12-03", listOf(Outage(480, 600))))
        val s = PowerState.compute(late, d, 1381, ms(23, 1), ms(23, 1))
        assertEquals("Черга 6.2 · увімкнуть: 00:00", PowerState.statusLine("6.2", s))
        assertEquals("увімкнуть 00:00", ScreenModel.build(true, "6.2", late, ms(23, 1), ZonedDateTime.of(2026, 12, 2, 23, 1, 0, 0, OutageCalendar.KYIV), false, null).short)
    }

    @Test fun nothingPublishedFresh() {
        val now = java.time.LocalDate.of(2026, 12, 24)
        val st = PowerState.compute(emptyList(), now, 720, 1_000_000L, 1_000_000L - 60_000)
        assertEquals("none", st.kind); assertEquals("unpublished", st.reason)
        assertEquals("Графіків відключень не публікують", PowerState.statusLine("6.2", st))
    }

    @Test fun nothingPublishedStale() {
        val st = PowerState.compute(emptyList(), java.time.LocalDate.of(2026, 12, 24), 720, 100_000_000L, 1L)
        assertEquals("stale", st.reason)
    }
}
