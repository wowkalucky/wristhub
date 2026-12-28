package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DuesTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL)
    private val oil = Op("o", "v", "Олива", "service", everyKm = 10_000, everyMonths = 12, lastDate = "2027-01-01", lastKm = 10_000)
    private fun k(op: Op, vararg pts: Pair<String, Long>, v: Vehicle = car) =
        Kolesa(vehicles = listOf(v), ops = listOf(op), readings = pts.mapIndexed { i, (d, km) -> Reading("m$i", v.id, d, km) })
    private val speed60 = arrayOf("2027-01-01" to 10_000L, "2027-03-01" to 13_540L)

    @Test fun kmDueBeatsTime() {
        val d = Dues.of(k(oil, *speed60), oil, "2027-03-10")
        assertEquals("2027-06-17", d.date); assertEquals(DueBy.KM, d.by); assertEquals(5_920L, d.kmLeft); assertEquals(DueState.LATER, d.state)
    }
    @Test fun timeDueBeatsKm() {
        val slow = arrayOf("2027-01-01" to 10_000L, "2027-03-01" to 10_590L) // 10 km/day
        val d = Dues.of(k(oil, *slow), oil, "2027-03-10")
        assertEquals("2028-01-01", d.date); assertEquals(DueBy.TIME, d.by)
    }
    @Test fun overdueByKm() = assertEquals(DueState.OVERDUE, Dues.of(k(oil, "2027-01-01" to 10_000L, "2027-03-01" to 20_100L), oil, "2027-03-10").state)
    @Test fun overdueByDate() = assertEquals(DueState.OVERDUE, Dues.of(k(oil), oil, "2028-01-02").state)
    @Test fun soonWithin1000km() =
        assertEquals(DueState.SOON, Dues.of(k(oil.copy(everyMonths = null), "2027-01-01" to 10_000L, "2027-03-01" to 19_100L), oil.copy(everyMonths = null), "2027-03-01").state)
    @Test fun soonWithin30Days() = assertEquals(DueState.SOON, Dues.of(k(oil), oil, "2027-12-10").state)
    @Test fun kmOnlyWithoutSpeedHasNoDate() {
        val op = oil.copy(everyMonths = null)
        val d = Dues.of(k(op, "2027-01-01" to 12_000L), op, "2027-03-10")
        assertNull(d.date); assertEquals(8_000L, d.kmLeft); assertEquals(DueState.LATER, d.state)
    }
    @Test fun oneOffByDate() {
        val op = Op("x", "v", "Страховка", "insurance", dueDate = "2027-05-14")
        assertEquals("2027-05-14", Dues.of(k(op), op, "2027-03-10").date)
    }
    @Test fun nextListsAllWithinHorizon() {
        val wipers = Op("w", "v", "Двірники", "parts", everyMonths = 6, lastDate = "2027-01-01")
        assertEquals(listOf("2027-07-01", "2028-01-01"), Dues.next(k(wipers), wipers, "2027-03-10", "2028-03-01"))
    }
    @Test fun nextOverdueCountsToday() {
        val wipers = Op("w", "v", "Двірники", "parts", everyMonths = 6, lastDate = "2026-01-01")
        assertEquals("2027-03-10", Dues.next(k(wipers), wipers, "2027-03-10", "2027-12-31").first())
    }
    @Test fun upcomingSkipsSoldAndOff() {
        val sold = Vehicle("s", "Продане", Kind.ICE, soldOn = "2027-01-01")
        val kk = Kolesa(vehicles = listOf(car, sold), ops = listOf(oil, oil.copy(id = "off", on = false), oil.copy(id = "s1", vehicleId = "s")))
        assertEquals(listOf("o"), Dues.upcoming(kk, null, "2027-03-10").map { it.op.id })
    }
    @Test fun upcomingOverdueFirst() {
        val late = Op("l", "v", "Гальма", "service", dueDate = "2027-03-01")
        val kk = k(oil).copy(ops = listOf(oil, late))
        assertEquals(listOf("l", "o"), Dues.upcoming(kk, "v", "2027-03-10").map { it.op.id })
    }

    @Test fun monthlyFromThe31stStaysAtMonthEnd() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест", Kind.ICE)), ops = listOf(Op("o", "v", "Мийка", "wash", everyMonths = 1, lastDate = "2026-12-31")))
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31"), Dues.next(k, k.ops.single(), "2027-01-02", "2027-04-15"))
    }

    @Test fun overdueByKmWithoutSpeedIsToday() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест", Kind.ICE)), readings = listOf(Reading("r", "v", "2026-12-01", 20_000)),
            ops = listOf(Op("o", "v", "Ремінь", "service", dueKm = 15_000)))
        assertEquals(listOf("2026-12-29"), Dues.next(k, k.ops.single(), "2026-12-29", "2027-03-29"))
    }

    @Test fun overdueByKmWithAMonthIntervalIsStillToday() {
        val k = Kolesa(vehicles = listOf(Vehicle("v", "Тест", Kind.ICE)), readings = listOf(Reading("r", "v", "2026-12-01", 20_000)),
            ops = listOf(Op("o", "v", "Олива", "service", everyKm = 10_000, everyMonths = 12, lastDate = "2026-06-01", lastKm = 9_000)))
        assertEquals("2026-12-29", Dues.next(k, k.ops.single(), "2026-12-29", "2027-03-29").first())
    }
}
