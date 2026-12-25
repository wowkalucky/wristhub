package ua.wristhub.core

import ua.wristhub.core.kolesa.KOps
import ua.wristhub.core.kolesa.Kind as VKind
import ua.wristhub.core.kolesa.Kolesa
import ua.wristhub.core.kolesa.Vehicle
import ua.wristhub.core.oseli.Home
import ua.wristhub.core.oseli.Kind
import ua.wristhub.core.oseli.OOps
import ua.wristhub.core.oseli.Oseli
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class ReorderTest {
    @Test fun movesDownAndUp() {
        assertEquals(listOf("b", "c", "a"), Reorder.moveTo(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("c", "a", "b"), Reorder.moveTo(listOf("a", "b", "c"), 2, 0))
    }
    @Test fun clampsAndKeepsWhenSame() {
        val l = listOf("a", "b")
        assertEquals(listOf("b", "a"), Reorder.moveTo(l, 0, 9))
        assertSame(l, Reorder.moveTo(l, 1, 1))
        assertSame(l, Reorder.moveTo(l, -1, 0))
    }
    @Test fun oseliHomesMove() {
        val o = Oseli(homes = listOf(Home("1", "Перша", Kind.FLAT), Home("2", "Друга", Kind.HOUSE)))
        assertEquals(listOf("2", "1"), OOps.moveHome(o, "2", 0).homes.map { it.id })
        assertSame(o, OOps.moveHome(o, "zz", 0))
    }
    @Test fun kolesaVehiclesMove() {
        val k = Kolesa(vehicles = listOf(Vehicle("a", "Седан", VKind.ICE), Vehicle("b", "Бус", VKind.ICE)))
        assertEquals(listOf("b", "a"), KOps.moveVehicle(k, "a", 1).vehicles.map { it.id })
    }
}
