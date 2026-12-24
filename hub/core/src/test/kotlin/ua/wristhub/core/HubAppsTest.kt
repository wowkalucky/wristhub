package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The main screen's apps: the owner's order and which are on. */
class HubAppsTest {
    @Test fun defaultOrderAndWhatIsOn() {
        assertEquals(listOf("svitlo", "tarify", "boxes", "remonty", "kolesa", "kursy", "oseli", "koshel"), HubApps.ordered(emptyList()))
        assertTrue(HubApps.on("svitlo", null)); assertTrue(HubApps.on("tarify", null))
        assertFalse(HubApps.on("boxes", null)); assertFalse(HubApps.on("remonty", null))
        assertFalse(HubApps.on("svitlo", false)); assertTrue(HubApps.on("remonty", true))
    }

    @Test fun savedOrderKeptUnknownDroppedNewAppended() {
        assertEquals(listOf("remonty", "svitlo", "tarify", "boxes", "kolesa", "kursy", "oseli", "koshel"), HubApps.ordered(listOf("remonty", "gone", "svitlo")))
    }

    @Test fun dragToAPlace() {
        val o = HubApps.ordered(emptyList())
        assertEquals(listOf("remonty", "svitlo", "tarify", "boxes", "kolesa", "kursy", "oseli", "koshel"), HubApps.moveTo(o, "remonty", 0))
        assertEquals(listOf("tarify", "boxes", "svitlo", "remonty", "kolesa", "kursy", "oseli", "koshel"), HubApps.moveTo(o, "svitlo", 2))
        assertEquals(o, HubApps.moveTo(o, "boxes", 2))
    }

    @Test fun kolesaKnownAndOffByDefault() {
        assertTrue("kolesa" in HubApps.ALL); assertFalse(HubApps.on("kolesa", null))
        assertEquals("koshel", HubApps.ALL.last()); assertFalse(HubApps.on("koshel", null)); assertFalse(HubApps.on("oseli", null))
        assertEquals("kolesa", HubApps.ordered(listOf("svitlo")).dropLast(3).last())
    }
}

class LauncherShortcutsTest {
    @Test fun onAppsInOrderUpToMax() =
        assertEquals(listOf("kolesa", "svitlo", "remonty"), HubApps.launcher(listOf("kolesa", "svitlo", "tarify", "remonty", "boxes"), { it != "tarify" }, 3))
    @Test fun noneWhenAllOff() = assertEquals(emptyList(), HubApps.launcher(HubApps.ALL, { false }, 4))
}
