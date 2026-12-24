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
        assertEquals("нема вже 1 год 10 хв · буде через 2 год 20 хв", s.elapsed)
    }

    @Test fun elapsedAndRemainingWhileOn() {
        assertEquals("є вже 50 хв · зникне через 5 год 10 хв", build(11, 20).elapsed) // since 10:30, next 16:30
    }

    @Test fun outageFromYesterdayCountsFromItsRealStart() {
        val d = listOf(Day("2026-12-01", listOf(Outage(1320, 1440))), Day("2026-12-02", listOf(Outage(0, 120))))
        assertEquals("нема вже 3 год · буде через 1 год", build(1, 0, d = d).elapsed)
    }

    @Test fun unknownStartShowsOnlyTheCountdown() {
        // no outage earlier today and no data for yesterday: we do not know since when the power is on
        assertEquals("зникне через 1 год", build(7, 0).elapsed)
        assertEquals(null, build(15, 0, fetched = ms(12, 0)).elapsed) // stale: no confident numbers
    }

    private fun tomorrow(d: List<Day>?, fetched: Long? = ms(11, 0)) = ScreenModel.tomorrow("6.2", d, fetched, at(11, 20))

    @Test fun tomorrowRingHasNoBulbNoMarkerAndBrightArcs() {
        val d = days + Day("2026-12-03", listOf(Outage(0, 150), Outage(720, 960)), listOf(Outage(960, 990)))
        val s = tomorrow(d)
        assertEquals("none", s.bulb); assertEquals("завтра", s.stateText); assertNull(s.nowMin)
        assertEquals(listOf(Arc(0, 150, ScreenModel.OUTAGE), Arc(720, 960, ScreenModel.OUTAGE), Arc(960, 990, ScreenModel.OUTAGE, dashed = true)), s.arcs)
        assertEquals("Черга 6.2 · завтра 03.12", s.line1)
        assertEquals("перше: 00:00–02:30", s.line2)
        assertNull(s.elapsed)
    }

    @Test fun tomorrowWithoutDataOrEmptyOrStale() {
        assertEquals("розкладу ще немає", tomorrow(days).line2)
        assertEquals("відключень не заплановано", tomorrow(days + Day("2026-12-03", emptyList())).line2)
        val stale = tomorrow(days + Day("2026-12-03", listOf(Outage(0, 150))), fetched = ms(8, 0))
        assertEquals("оновлено 08:00 · дані застарілі", stale.line2); assertTrue(stale.line2Warn)
        assertTrue(stale.arcs.all { it.color == ScreenModel.GREY })
    }

    @Test fun dayWithoutOutagesGetsGreenRing() {
        val free = listOf(Day("2026-12-02", emptyList()), Day("2026-12-03", emptyList()))
        assertEquals(ScreenModel.FREE, build(10, 0, d = free).track)
        assertEquals(ScreenModel.FREE, tomorrow(free).track)
        // outages, «може не бути», no schedule yet or stale data keep the usual track
        assertEquals(ScreenModel.TRACK, build(10, 0).track)
        assertEquals(ScreenModel.TRACK, build(10, 0, d = listOf(Day("2026-12-02", emptyList(), listOf(Outage(600, 660))))).track)
        assertEquals(ScreenModel.TRACK, tomorrow(days).track)
        assertEquals(ScreenModel.TRACK_DIM, tomorrow(free, fetched = ms(8, 0)).track)
        assertEquals(ScreenModel.TRACK_DIM, build(15, 0, fetched = ms(12, 0), d = free).track)
    }

    @Test fun nothingPublishedIsCalm() {
        val s = build(12, 0, d = emptyList())
        assertEquals("none", s.bulb); assertEquals("без відключень", s.stateText); assertEquals(ScreenModel.FREE, s.track)
        assertEquals("Графіків відключень не публікують", s.line1); assertEquals("без відключень", s.short)
    }

    @Test fun tomorrowNothingPublished() = assertEquals("графіків не публікують", tomorrow(emptyList()).line2)
}
