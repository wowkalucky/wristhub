package ua.wristhub.core.kolesa

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** A record put on the wrong vehicle moves to another; what belongs to the old one stays behind. */
class MoveRecordTest {
    private val r = Rec("r", "a", "2026-12-05", 1600_00, catId = "repair", km = 68_000, place = "Шиномонтаж", note = "диск",
        dealId = "d", opId = "o", opPrevDate = "2025-12-01", opPrevKm = 60_000)

    @Test fun movesKeepingTheMoneyDroppingTheOldVehiclesLinks() {
        val m = KOps.moveRecord(r, "b")
        assertEquals("b", m.vehicleId); assertEquals("r", m.id); assertEquals(1600_00L, m.kop); assertEquals("repair", m.catId)
        assertEquals("Шиномонтаж", m.place); assertEquals("диск", m.note)
        assertEquals(null, m.km, "the odometer was the other vehicle's"); assertEquals(null, m.dealId); assertEquals(null, m.opId)
        assertEquals(null, m.opPrevDate); assertEquals(null, m.opPrevKm)
    }

    @Test fun sameVehicleChangesNothing() = assertSame(r, KOps.moveRecord(r, "a"))

    @Test fun aDoneRecordMovedAwayTakesItsOperationBack() {
        val op = Op("o", "a", "ТО", "service", everyMonths = 12, lastDate = "2026-12-05", lastKm = 68_000)
        val k = Kolesa(vehicles = listOf(Vehicle("a", "Авто А", Kind.EV), Vehicle("b", "Авто Б", Kind.ICE)), records = listOf(r), ops = listOf(op))
        val out = KOps.moveRecordTo(k, "r", "b")
        assertEquals(listOf("b"), out.records.map { it.vehicleId })
        assertEquals("2025-12-01", out.ops.single().lastDate, "the old vehicle's operation is due again as before")
    }
}
