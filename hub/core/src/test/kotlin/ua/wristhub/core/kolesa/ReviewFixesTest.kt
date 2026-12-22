package ua.wristhub.core.kolesa

import java.time.LocalDate
import java.time.LocalTime
import ua.wristhub.core.svitlo.OutageCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fixes from the branch review. */
class ReviewFixesTest {
    private val car = Vehicle("v", "Тест-авто", Kind.ICE, Fuel.PETROL)
    private val oil = Op("o", "v", "Олива", "service", everyKm = 10_000, everyMonths = 12, lastDate = "2027-01-01", lastKm = 10_000)
    private val k = Kolesa(vehicles = listOf(car), ops = listOf(oil), readings = listOf(Reading("m1", "v", "2027-01-01", 10_000), Reading("m2", "v", "2027-03-01", 13_540)))

    // 1. An estimated odometer is a hint, never a stored reading.
    @Test fun prefillLeavesKmEmpty() = assertNull(KOps.prefill(k, "o", "2027-03-10").km)

    // 3. Removing or editing the record of «Виконано» takes the operation back.
    @Test fun removingDoneRecordRestoresOperation() {
        val done = KOps.done(k, "o", Rec("r", "v", "2027-03-20", 3_000_00, catId = "service", km = 15_000))
        val back = KOps.removeRecord(done, "r")
        assertEquals("2027-01-01", back.ops[0].lastDate); assertEquals(10_000L, back.ops[0].lastKm); assertTrue(back.records.isEmpty())
    }
    @Test fun removingDoneOneOffSwitchesItBackOn() {
        val kk = k.copy(ops = listOf(Op("x", "v", "Гальма", "service", dueDate = "2027-04-01")))
        val done = KOps.done(kk, "x", Rec("r", "v", "2027-03-20", 1_000_00, catId = "service"))
        assertTrue(KOps.removeRecord(done, "r").ops[0].on)
    }
    @Test fun editingDoneRecordMovesOperation() {
        val done = KOps.done(k, "o", Rec("r", "v", "2027-03-20", 3_000_00, catId = "service", km = 15_000))
        val edited = KOps.saveRecord(done, done.records[0].copy(date = "2027-03-18", km = 14_900))
        assertEquals("2027-03-18", edited.ops[0].lastDate); assertEquals(14_900L, edited.ops[0].lastKm)
    }
    @Test fun plainRecordSaveKeepsOperation() = assertEquals(oil, KOps.saveRecord(k, Rec("f", "v", "2027-03-05", 100_00, catId = "fuel", km = 13_800)).ops[0])

    // 4. A km far above the expected one is said too.
    @Test fun warnKmFarAboveExpected() = assertTrue(KOps.warnKm(k, "v", "2027-03-10", 140_800)!!.startsWith("більше, ніж очікувано"))
    @Test fun warnKmAboveLaterReading() = assertTrue(KOps.warnKm(k, "v", "2027-02-01", 14_000)!!.startsWith("більше, ніж 01.03"))
    @Test fun noWarnForNormalKm() = assertNull(KOps.warnKm(k, "v", "2027-03-10", 14_100))

    // 2. A changed reminder updates the event.
    @Test fun reminderChangeUpdates() {
        val ev = KCalendar.events(k, "2027-03-10").single()
        val start = LocalDate.parse("2027-03-10").atStartOfDay(OutageCalendar.KYIV).toInstant().toEpochMilli()
        val ops = KCalendar.diff(listOf(ev), listOf(KExisting(5, ev.key, ev.startMs, ev.title, remindMin = 1440)), start)
        assertEquals(listOf(5L to ev), ops.update)
    }

    // 7. Operations with no sum are counted in the windows, not silently 0.
    @Test fun windowCountsUnknownOps() {
        val kk = Kolesa(vehicles = listOf(car), ops = listOf(Op("w", "v", "Двірники", "parts", everyMonths = 6, lastDate = "2026-09-20")))
        assertEquals(1, KForecast.unknownIn(kk, "v", "2027-03-10", 30)); assertEquals(0, KForecast.unknownIn(kk.copy(ops = emptyList()), "v", "2027-03-10", 30))
    }

    // 8. Templates on a vehicle with no purchase date count from today.
    @Test fun templateWithoutPurchaseStartsToday() =
        assertEquals("2027-03-10", Templates.apply(Templates.of(Kind.ICE, Fuel.PETROL).first { it.title == "Страховка" }, car, "2027-03-10") { "x" }.lastDate)

    // 6. Two payments of one deal on one date keep separate events.
    @Test fun samedayPaymentsSeparate() {
        val kk = Kolesa(vehicles = listOf(car), deals = listOf(KDeal("d", "v", "Лізинг", catId = "credit", totalKop = 2_000_00,
            planned = listOf(ua.wristhub.core.money.Planned("2027-04-01", kop = 1_000_00), ua.wristhub.core.money.Planned("2027-04-01", kop = 1_000_00)))))
        assertEquals(2, KCalendar.events(kk, "2027-03-10").map { it.key }.distinct().size)
    }
}
