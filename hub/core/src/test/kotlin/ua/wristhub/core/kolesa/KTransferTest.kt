package ua.wristhub.core.kolesa

import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.RateSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KTransferTest {
    private fun k(vararg ids: String, tag: String = "") = Kolesa(
        vehicles = ids.map { Vehicle(it, "Т-$it$tag", Kind.ICE) },
        records = ids.map { Rec("r$it$tag", it, "2027-01-01", 100_00, catId = "fuel") },
        readings = ids.map { Reading("m$it$tag", it, "2027-01-01", 1_000) },
        ops = ids.map { Op("o$it$tag", it, "Олива$tag", "service", everyMonths = 12) },
        deals = ids.map { KDeal("d$it$tag", it, "Лізинг", catId = "credit") })

    @Test fun pickOneVehicle() {
        val p = KTransfer.pick(k("a", "b"), setOf("a"))
        assertEquals(listOf("a"), p.vehicles.map { it.id })
        assertTrue(listOf(p.records, p.readings, p.ops, p.deals).all { it.size == 1 })
    }
    @Test fun mergeReplacesWholeVehicle() {
        val m = KTransfer.merge(k("a", "b"), k("a", tag = "-new"), setOf("a"))
        assertEquals("Т-a-new", m.vehicles.first { it.id == "a" }.name)
        assertEquals(listOf("ra-new"), m.records.filter { it.vehicleId == "a" }.map { it.id })
        assertEquals(listOf("Олива-new"), m.ops.filter { it.vehicleId == "a" }.map { it.title })
    }
    @Test fun mergeKeepsOthers() {
        val m = KTransfer.merge(k("a", "b"), k("a", tag = "-new"), setOf("a"))
        assertEquals(listOf("rb"), m.records.filter { it.vehicleId == "b" }.map { it.id }); assertEquals(2, m.vehicles.size)
    }
    @Test fun mergeAddsNew() = assertEquals(listOf("a", "c"), KTransfer.merge(k("a"), k("c"), setOf("c")).vehicles.map { it.id })
    @Test fun ratesUnion() {
        val here = k("a").copy(rates = listOf(DayRate("2027-01-01", RateSource.NBU, 40.0)))
        val file = k("a").copy(rates = listOf(DayRate("2027-01-02", RateSource.NBU, 41.0)))
        assertEquals(2, KTransfer.merge(here, file, setOf("a")).rates.size)
    }
    @Test fun summaryCounts() = assertEquals("1 запис · 1 операція · 1 домовленість", KTransfer.summary(k("a"), "a"))
}

class KolesaGuideTest {
    @Test fun sectionsFilled() = KolesaGuide.help.forEach { assertTrue(it.title.isNotBlank() && it.paragraphs.all { p -> p.isNotBlank() }, it.id) }
    @Test fun guideMentionsTemplatesNotServiceBook() = assertTrue(KolesaGuide.help.flatMap { it.paragraphs }.any { "мануал" in it })
}
