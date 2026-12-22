package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.LocalTime
import ua.wristhub.core.money.Planned
import ua.wristhub.core.svitlo.OutageCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KCalendarTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL)
    private val today = "2027-03-10"
    private fun at9(d: String) = LocalDate.parse(d).atTime(LocalTime.of(9, 0)).atZone(OutageCalendar.KYIV).toInstant().toEpochMilli()
    private val todayStart = LocalDate.parse(today).atStartOfDay(OutageCalendar.KYIV).toInstant().toEpochMilli()
    private val wipers = Op("w", "v", "Двірники", "parts", everyMonths = 6, lastDate = "2026-11-01")
    private val k = Kolesa(vehicles = listOf(car), ops = listOf(wipers))

    @Test fun eventAt9OnDueDate() {
        val e = KCalendar.events(k, today).single()
        assertEquals(at9("2027-05-01"), e.startMs); assertEquals(at9("2027-05-01") + 30 * 60_000, e.endMs)
        assertEquals("Двірники · Тест-авто", e.title); assertEquals(7 * 1440, e.remindMin)
    }
    @Test fun ownReminderDays() = assertEquals(2 * 1440, KCalendar.events(k.copy(ops = listOf(wipers.copy(remindDays = 2))), today).single().remindMin)
    @Test fun overdueEventToday() {
        val e = KCalendar.events(k.copy(ops = listOf(wipers.copy(lastDate = "2026-01-01"))), today).single()
        assertEquals(at9(today), e.startMs); assertTrue(e.title.startsWith("прострочено · "))
    }
    @Test fun kmDueSaysKm() {
        val oil = Op("o", "v", "Олива", "service", everyKm = 10_000, lastDate = "2027-01-01", lastKm = 10_000)
        val kk = k.copy(ops = listOf(oil), readings = listOf(Reading("a", "v", "2027-01-01", 10_000), Reading("b", "v", "2027-03-01", 13_540)))
        assertEquals("Олива · Тест-авто (≈ 20 000 км)", KCalendar.events(kk, today).single().title)
    }
    @Test fun noEventWithoutDate() =
        assertTrue(KCalendar.events(k.copy(ops = listOf(Op("o", "v", "Олива", "service", everyKm = 10_000, lastKm = 10_000))), today).isEmpty())
    @Test fun beyondAYearLeftOut() = assertTrue(KCalendar.events(k.copy(ops = listOf(wipers.copy(everyMonths = 24))), today).isEmpty())
    @Test fun calendarOffWantsNothing() = assertTrue(KCalendar.events(k.copy(calendar = false), today).isEmpty())
    @Test fun soldVehicleEventsRemoved() {
        val ev = KCalendar.events(k, today).single()
        val ops = KCalendar.diff(KCalendar.events(k.copy(vehicles = listOf(car.copy(soldOn = today))), today), listOf(KExisting(5, ev.key, ev.startMs, ev.title)), todayStart)
        assertEquals(listOf(5L), ops.delete)
    }
    @Test fun movedDueUpdatesInPlace() {
        val ev = KCalendar.events(k, today).single()
        val ops = KCalendar.diff(listOf(ev), listOf(KExisting(5, ev.key, at9("2027-04-20"), ev.title)), todayStart)
        assertEquals(listOf(5L to ev), ops.update); assertTrue(ops.insert.isEmpty() && ops.delete.isEmpty())
    }
    @Test fun unchangedDoesNothing() {
        val ev = KCalendar.events(k, today).single()
        val ops = KCalendar.diff(listOf(ev), listOf(KExisting(5, ev.key, ev.startMs, ev.title)), todayStart)
        assertTrue(ops.insert.isEmpty() && ops.update.isEmpty() && ops.delete.isEmpty())
    }
    @Test fun pastEventsUntouched() {
        val ops = KCalendar.diff(emptyList(), listOf(KExisting(5, "kolesa:op:w:2026-05-01", at9("2026-11-01"), "Двірники · Тест-авто")), todayStart)
        assertTrue(ops.delete.isEmpty())
    }
    @Test fun doneStartsNewKey() {
        val before = KCalendar.events(k, today).single().key
        val after = KCalendar.events(KOps.done(k, "w", Rec("r", "v", today, 500_00, catId = "parts")), today).single().key
        assertTrue(before != after)
    }
    @Test fun paymentEvents() {
        val kk = k.copy(ops = emptyList(), deals = listOf(KDeal("d", "v", "Лізинг", catId = "credit", totalKop = 2_000_00,
            planned = listOf(Planned("2027-04-01", kop = 1_000_00), Planned("2027-05-01", kop = 1_000_00)))))
        val es = KCalendar.events(kk, today)
        assertEquals(listOf("kolesa:pay:d:2027-04-01", "kolesa:pay:d:2027-05-01"), es.map { it.key })
        assertEquals("Платіж: Лізинг · Тест-авто — 1 000 ₴", es[0].title)
    }
}
