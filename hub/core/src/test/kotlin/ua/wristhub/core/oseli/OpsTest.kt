package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OpsTest {
    private var n = 0
    private val id = { "x${n++}" }

    @Test fun addHomeUsesTemplate() {
        val o = OOps.addHome(Oseli(), "Тестова", Kind.FLAT, id)
        assertEquals(1, o.homes.size)
        assertEquals(9, o.types.size); assertTrue(o.types.all { it.homeId == o.homes[0].id })
    }

    @Test fun removeHomeCascades() {
        var o = OOps.addHome(OOps.addHome(Oseli(), "А", Kind.FLAT, id), "Б", Kind.RENTED, id)
        val a = o.homes[0].id; val t = o.types.first { it.homeId == a }.id
        o = OOps.saveCharge(o, Charge("c1", t, "2026-11", 100))
        o = o.copy(events = listOf(Event("e", a, "Повірка", "2027-01-01")))
        val r = OOps.removeHome(o, a)
        assertEquals(listOf("Б"), r.homes.map { it.name })
        assertTrue(r.types.none { it.homeId == a }); assertTrue(r.charges.isEmpty()); assertTrue(r.events.isEmpty())
    }

    @Test fun saveChargeReplacesById() {
        var o = OOps.saveCharge(Oseli(), Charge("c", "t", "2026-11", 100))
        o = OOps.saveCharge(o, Charge("c", "t", "2026-11", 200))
        assertEquals(listOf(200L), o.charges.map { it.kop })
    }

    @Test fun removeChargeKeepsOthersAndNextQtyUntouched() {
        val o = Oseli(charges = listOf(Charge("a", "g", "2026-10", 1, reading = 100.0), Charge("b", "g", "2026-11", 1, qty = 50.0, reading = 150.0)))
        val r = OOps.removeCharge(o, "a")
        assertEquals(listOf(Charge("b", "g", "2026-11", 1, qty = 50.0, reading = 150.0)), r.charges)
    }

    @Test fun addAndHideType() {
        var o = OOps.addHome(Oseli(), "А", Kind.OTHER, id)
        o = OOps.addType(o, OTemplates.catalog.first { it.name == "Сонячна енергія" }.copy(id = "s", homeId = o.homes[0].id))
        assertEquals(Sign.INCOME, o.types.single().sign)
        assertTrue(OOps.hideType(o, "s", true).types.single().hidden)
    }

    @Test fun backfillBetweenReadingsFixesNextQty() {
        // January 100; March 300 with qty 200 (February skipped); then February with 180.
        val o = Oseli(charges = listOf(Charge("j", "g", "2026-01", 0, reading = 100.0), Charge("m", "g", "2026-03", 0, qty = 200.0, reading = 300.0)))
        val r = OOps.saveCharge(o, Charge("f", "g", "2026-02", 0, qty = 80.0, reading = 180.0))
        assertEquals(120.0, r.charges.first { it.id == "m" }.qty)
    }

    @Test fun nextQtyTypedByHandStays() {
        val o = Oseli(charges = listOf(Charge("j", "g", "2026-01", 0, reading = 100.0), Charge("m", "g", "2026-03", 0, qty = 150.0, reading = 300.0)))
        val r = OOps.saveCharge(o, Charge("f", "g", "2026-02", 0, qty = 80.0, reading = 180.0))
        assertEquals(150.0, r.charges.first { it.id == "m" }.qty)
    }

    @Test fun nextNightQtyFixedToo() {
        val o = Oseli(charges = listOf(Charge("j", "e", "2026-01", 0, reading = 100.0, readingNight = 50.0),
            Charge("m", "e", "2026-03", 0, qty = 200.0, qtyNight = 100.0, reading = 300.0, readingNight = 150.0)))
        val r = OOps.saveCharge(o, Charge("f", "e", "2026-02", 0, qty = 80.0, qtyNight = 40.0, reading = 180.0, readingNight = 90.0))
        val m = r.charges.first { it.id == "m" }
        assertEquals(120.0, m.qty); assertEquals(60.0, m.qtyNight)
    }
}
