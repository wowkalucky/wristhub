package ua.wristhub.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The main screen's apps: the owner's order and which are on. */
class HubAppsTest {
    @Test fun defaultOrderAndWhatIsOn() {
        assertEquals(listOf("svitlo", "tarify", "boxes", "remonty"), HubApps.ordered(emptyList()))
        assertTrue(HubApps.on("svitlo", null)); assertTrue(HubApps.on("tarify", null))
        assertFalse(HubApps.on("boxes", null)); assertFalse(HubApps.on("remonty", null))
        assertFalse(HubApps.on("svitlo", false)); assertTrue(HubApps.on("remonty", true))
    }

    @Test fun savedOrderKeptUnknownDroppedNewAppended() {
        assertEquals(listOf("remonty", "svitlo", "tarify", "boxes"), HubApps.ordered(listOf("remonty", "gone", "svitlo")))
    }

    @Test fun dragToAPlace() {
        val o = HubApps.ordered(emptyList())
        assertEquals(listOf("remonty", "svitlo", "tarify", "boxes"), HubApps.moveTo(o, "remonty", 0))
        assertEquals(listOf("tarify", "boxes", "svitlo", "remonty"), HubApps.moveTo(o, "svitlo", 2))
        assertEquals(o, HubApps.moveTo(o, "boxes", 2))
    }
}
