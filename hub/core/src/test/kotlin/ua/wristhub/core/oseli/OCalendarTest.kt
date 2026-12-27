package ua.wristhub.core.oseli

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OCalendarTest {
    private val kyiv: ZoneId = ua.wristhub.core.svitlo.OutageCalendar.KYIV
    private val home = Home("h", "Тестова", Kind.FLAT)
    private val gas = CType("g", "h", "Газ", basis = Basis.METERED, unit = "м³", readFrom = 1, readTo = 5)
    private fun o(vararg t: CType, charges: List<Charge> = emptyList(), events: List<Event> = emptyList()) =
        Oseli(homes = listOf(home), types = t.toList(), charges = charges, events = events, remindDays = 2)
    private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(kyiv)

    @Test fun readEventWindow() {
        val e = OCalendar.events(o(gas), "2026-12-24", kyiv)
        val jan = e.first { it.key == "oseli:read:g:2027-01" }
        assertEquals("Передати показники: Тестова · Газ (до 5)", jan.title)
        assertEquals(2027, at(jan.startMs).year); assertEquals(1, at(jan.startMs).dayOfMonth); assertEquals(9, at(jan.startMs).hour)
        assertEquals(2 * 1440, jan.remindMin)
        assertEquals(listOf("oseli:read:g:2027-01", "oseli:read:g:2027-02", "oseli:read:g:2027-03"), e.map { it.key })
    }

    @Test fun pastEventsNotCreated() {
        val g = gas.copy(readFrom = 20, readTo = 25)
        assertEquals(listOf("2026-12", "2027-01", "2027-02", "2027-03").drop(1).map { "oseli:read:g:$it" }, OCalendar.events(o(g), "2026-12-24", kyiv).map { it.key })
    }

    @Test fun readEventGoneWhenEntered() {
        val e = OCalendar.events(o(gas, charges = listOf(Charge("c", "g", "2027-01", 0, qty = 10.0))), "2026-12-24", kyiv)
        assertTrue(e.none { it.key == "oseli:read:g:2027-01" })
    }

    @Test fun payDayClampedFeb() {
        val net = CType("n", "h", "Інтернет", payDay = 31)
        val feb = OCalendar.events(o(net), "2027-01-15", kyiv).first { it.key == "oseli:pay:n:2027-02" }
        assertEquals(28, at(feb.startMs).dayOfMonth)
        assertEquals("Сплатити: Тестова · Інтернет", feb.title)
    }

    @Test fun noPayForIncome() {
        val rent = CType("i", "h", "Оренда (дохід)", sign = Sign.INCOME, payDay = 5)
        assertEquals(emptyList(), OCalendar.events(o(rent), "2026-12-24", kyiv))
    }

    @Test fun hiddenTypeNoEvents() = assertEquals(emptyList(), OCalendar.events(o(gas.copy(hidden = true)), "2026-12-24", kyiv))

    @Test fun repeatingEvent() {
        val ev = Event("e", "h", "Повірка лічильника", "2025-03-01", everyMonths = 12)
        val e = OCalendar.events(o(events = listOf(ev)), "2026-12-24", kyiv)
        assertEquals(listOf("oseli:ev:e:2027-03-01"), e.map { it.key })
        assertEquals("Повірка лічильника · Тестова", e.single().title)
    }

    @Test fun calendarOffEmpty() = assertEquals(emptyList(), OCalendar.events(o(gas).copy(calendar = false), "2026-12-24", kyiv))

    @Test fun yearlyPayOnlyInItsMonth() {
        val tax = CType("t", "h", "Податок на нерухомість", payDay = 30, yearMonth = 1)
        assertEquals(listOf("oseli:pay:t:2027-01"), OCalendar.events(o(tax), "2026-12-24", kyiv).map { it.key })
    }
}
