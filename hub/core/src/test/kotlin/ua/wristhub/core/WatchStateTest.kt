package ua.wristhub.core

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchStateTest {
    private val kyiv = ua.wristhub.core.svitlo.OutageCalendar.KYIV
    private val now = ZonedDateTime.of(2026, 12, 16, 17, 0, 0, 0, kyiv).toInstant().toEpochMilli()

    @Test fun okWithExchangeToday() {
        val s = WatchState(auth = true, device = "HUAWEI WATCH FIT 4 Pro-1A2", connected = true, appInstalled = true,
            lastExchangeMs = ZonedDateTime.of(2026, 12, 16, 16, 36, 0, 0, kyiv).toInstant().toEpochMilli())
        assertEquals("HUAWEI WATCH FIT 4 Pro · на зв'язку", s.line())
        assertEquals("останній обмін 16:36", s.exchangeLine(now, kyiv))
        assertFalse(s.problem); assertFalse(s.needsAuth)
    }

    @Test fun exchangeOnAnotherDayShowsDate() {
        val s = WatchState(true, "W", true, true, ZonedDateTime.of(2026, 12, 14, 9, 5, 0, 0, kyiv).toInstant().toEpochMilli())
        assertEquals("останній обмін 14.12 09:05", s.exchangeLine(now, kyiv))
        assertEquals("обміну ще не було", s.copy(lastExchangeMs = null).exchangeLine(now, kyiv))
    }

    @Test fun problemsInOrder() {
        val unauth = WatchState(auth = false)
        assertEquals("Wear Engine не дозволено", unauth.line()); assertTrue(unauth.problem); assertTrue(unauth.needsAuth)
        val unknown = WatchState()
        assertEquals("годинник ще не перевірено", unknown.line()); assertFalse(unknown.needsAuth)
        assertEquals("годинника немає в Huawei Health", WatchState(auth = true).line())
        val away = WatchState(auth = true, device = "HUAWEI WATCH FIT 4 Pro-1A2", connected = false)
        assertEquals("HUAWEI WATCH FIT 4 Pro · не на зв'язку — Bluetooth увімкнено?", away.line()); assertTrue(away.problem)
        val noApp = WatchState(auth = true, device = "W", connected = true, appInstalled = false)
        assertEquals("W · «Світло» на годиннику не встановлено", noApp.line()); assertTrue(noApp.problem)
    }

    @Test fun storedFormRoundTrips() {
        val s = WatchState(true, "W-1A2", false, null, 123L)
        assertEquals(s, WatchState.decode(s.encode()))
        assertEquals(WatchState(), WatchState.decode(null))
        assertEquals(WatchState(), WatchState.decode("garbage"))
    }

    @Test fun otherWatchAppsHaveTheirOwnInstalledMark() {
        val s = WatchState(auth = true, device = "W", connected = true, appInstalled = true, others = mapOf("boxes" to false))
        assertFalse(s.problem, "Svitlo is fine"); assertTrue(s.problemFor("boxes")); assertFalse(s.problemFor("svitlo"))
        assertFalse(s.copy(others = mapOf("boxes" to true)).problemFor("boxes"))
        assertTrue(s.copy(connected = false, others = mapOf("boxes" to true)).problemFor("boxes"), "the watch away is a problem for every app")
        assertEquals(s, WatchState.decode(s.encode()))
    }
}
