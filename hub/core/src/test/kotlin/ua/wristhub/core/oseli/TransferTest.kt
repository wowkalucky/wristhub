package ua.wristhub.core.oseli

import kotlin.test.Test
import kotlin.test.assertEquals

class TransferTest {
    private val a = Home("a", "А", Kind.FLAT); private val b = Home("b", "Б", Kind.HOUSE)
    private val o = Oseli(homes = listOf(a, b), types = listOf(CType("ta", "a", "Газ"), CType("tb", "b", "Газ")),
        charges = listOf(Charge("ca", "ta", "2026-11", 1), Charge("cb", "tb", "2026-11", 2)), events = listOf(Event("ea", "a", "x", "2027-01-01")))

    @Test fun pickAndMergeReplacesHome() {
        val file = OTransfer.pick(o, setOf("a"))
        assertEquals(listOf("a"), file.homes.map { it.id }); assertEquals(listOf("ca"), file.charges.map { it.id }); assertEquals(1, file.events.size)
        val local = o.copy(charges = o.charges.map { if (it.id == "ca") it.copy(kop = 999) else it } + Charge("new", "ta", "2026-12", 5))
        val merged = OTransfer.merge(local, file, setOf("a"))
        assertEquals(setOf("ca" to 1L, "cb" to 2L), merged.charges.map { it.id to it.kop }.toSet())
        assertEquals(listOf("a", "b").toSet(), merged.homes.map { it.id }.toSet())
    }

    @Test fun summary() = assertEquals("1 тип(и), 1 нарахувань", OTransfer.summary(OTransfer.pick(o, setOf("a")), "a"))
}
