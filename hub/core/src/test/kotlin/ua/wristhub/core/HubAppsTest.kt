package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The main screen's apps: the owner's order and which are on. */
class HubAppsTest {
    @Test fun defaultOrderAndWhatIsOn() {
        assertEquals(listOf("svitlo", "tarify", "kursy"), HubApps.ordered(emptyList()))
        assertTrue(HubApps.on("svitlo", null)); assertTrue(HubApps.on("tarify", null))
        assertFalse(HubApps.on("kursy", null))
        assertFalse(HubApps.on("svitlo", false)); assertTrue(HubApps.on("kursy", true))
    }

    @Test fun savedOrderKeptUnknownDroppedNewAppended() {
        assertEquals(listOf("kursy", "svitlo", "tarify"), HubApps.ordered(listOf("kursy", "gone", "svitlo")))
        // an order saved by an older version that still knew the removed apps
        assertEquals(listOf("tarify", "kursy", "svitlo"), HubApps.ordered(listOf("boxes", "tarify", "remonty", "kolesa", "kursy", "oseli", "koshel")))
    }

    @Test fun dragToAPlace() {
        val o = HubApps.ordered(emptyList())
        assertEquals(listOf("kursy", "svitlo", "tarify"), HubApps.moveTo(o, "kursy", 0))
        assertEquals(listOf("tarify", "kursy", "svitlo"), HubApps.moveTo(o, "svitlo", 2))
        assertEquals(o, HubApps.moveTo(o, "tarify", 1))
    }

    @Test fun onlyThePublicAppsAreKnown() = assertEquals(setOf("svitlo", "tarify", "kursy"), HubApps.ALL.toSet())
}

class LauncherShortcutsTest {
    @Test fun onAppsInOrderUpToMax() =
        assertEquals(listOf("kursy", "svitlo"), HubApps.launcher(listOf("kursy", "svitlo", "tarify"), { it != "tarify" }, 3))
    @Test fun noneWhenAllOff() = assertEquals(emptyList(), HubApps.launcher(HubApps.ALL, { false }, 4))
}
