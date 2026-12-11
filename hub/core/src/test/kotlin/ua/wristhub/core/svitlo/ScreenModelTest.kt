package ua.wristhub.core.svitlo

import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScreenModelTest {
    private val days = listOf(Day("2026-12-02", listOf(Outage(480, 630), Outage(990, 1200))))
    private fun at(h: Int, m: Int) = ZonedDateTime.of(2026, 12, 2, h, m, 0, 0, OutageCalendar.KYIV)
    private fun ms(h: Int, m: Int) = at(h, m).toInstant().toEpochMilli()
    private fun build(h: Int, m: Int, fetched: Long? = ms(h, m), d: List<Day>? = days, settings: Boolean = true, error: String? = null) =
        ScreenModel.build(settings, "6.2", d, fetched, at(h, m), false, error)

    @Test fun powerOnDimsPastAndPointsToNext() {
        val s = build(11, 20)
        assertEquals("on", s.bulb); assertEquals("світло є", s.stateText); assertEquals(ScreenModel.ON, s.stateColor)
        assertEquals(listOf(Arc(480, 630, ScreenModel.PAST), Arc(990, 1200, ScreenModel.OUTAGE)), s.arcs)
        assertEquals(680, s.nowMin)
        assertEquals("Черга 6.2 · наступне: 16:30", s.line1); assertEquals("оновлено 11:20", s.line2)
        assertEquals("наступне 16:30", s.short)
        assertEquals(990 - 680, s.minutesToChange)
    }

    @Test fun powerOffSplitsCurrentOutage() {
        val s = build(17, 40)
        assertEquals("off", s.bulb); assertEquals("немає світла", s.stateText)
        assertEquals(listOf(Arc(990, 1060, ScreenModel.PAST), Arc(1060, 1200, ScreenModel.OUTAGE)), s.arcs.drop(1))
        assertEquals("увімкнуть 20:00", s.short)
        assertEquals(1200 - 1060, s.minutesToChange)
    }

    @Test fun staleIsGreyWithoutMarker() {
        val s = build(15, 0, fetched = ms(12, 0))
        assertEquals("unknown", s.bulb); assertEquals("стан невідомий", s.stateText); assertNull(s.nowMin)
        assertTrue(s.arcs.all { it.color == ScreenModel.GREY })
        assertEquals("оновлено 12:00 · дані застарілі", s.line2); assertTrue(s.line2Warn)
        assertEquals("дані застарілі", s.short)
    }

    @Test fun placeholders() {
        assertEquals("немає налаштувань", build(10, 0, settings = false).stateText)
        assertEquals("налаштуй у WristHub", build(10, 0, settings = false).short)
        val none = build(10, 0, fetched = null, d = null, error = "network")
        assertEquals("немає даних", none.stateText); assertEquals("Немає мережі — спробую пізніше", none.line1)
        assertEquals("немає даних", none.short); assertNull(none.minutesToChange)
    }

    @Test fun emptyDayAndTomorrowNext() {
        val d = listOf(Day("2026-12-02", emptyList()), Day("2026-12-03", listOf(Outage(60, 120))))
        val s = build(10, 0, d = d)
        assertEquals("наступне завтра 01:00", s.short)
        assertEquals(1440 - 600 + 60, s.minutesToChange)
        assertEquals("без відключень", build(10, 0, d = listOf(Day("2026-12-02", emptyList()))).short)
    }

    @Test fun elapsedAndRemainingWhileOff() {
        val s = build(17, 40) // outage 16:30–20:00
        assertEquals("без світла 1 год 10 хв · увімкнуть через 2 год 20 хв", s.elapsed)
    }

    @Test fun elapsedAndRemainingWhileOn() {
        assertEquals("світло є 50 хв · вимкнуть через 5 год 10 хв", build(11, 20).elapsed) // since 10:30, next 16:30
    }

    @Test fun outageFromYesterdayCountsFromItsRealStart() {
        val d = listOf(Day("2026-12-01", listOf(Outage(1320, 1440))), Day("2026-12-02", listOf(Outage(0, 120))))
        assertEquals("без світла 3 год · увімкнуть через 1 год", build(1, 0, d = d).elapsed)
    }

    @Test fun unknownStartShowsOnlyTheCountdown() {
        // no outage earlier today and no data for yesterday: we do not know since when the power is on
        assertEquals("вимкнуть через 1 год", build(7, 0).elapsed)
        assertEquals(null, build(15, 0, fetched = ms(12, 0)).elapsed) // stale: no confident numbers
    }
}
