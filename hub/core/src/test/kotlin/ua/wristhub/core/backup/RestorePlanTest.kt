package ua.wristhub.core.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestorePlanTest {
    @Test fun hubWins() = assertEquals(mapOf("kolesa" to false), RestorePlan.enable(setOf("hub", "kolesa"), mapOf("kolesa" to false)))

    @Test fun restoredAppsTurnOn() = assertEquals(mapOf("kolesa" to true, "svitlo" to true), RestorePlan.enable(setOf("kolesa", "svitlo"), null))

    @Test fun hubWithoutFlagsTurnsRestoredOn() = assertEquals(mapOf("boxes" to true), RestorePlan.enable(setOf("hub", "boxes"), null))

    @Test fun empty() {
        assertTrue(RestorePlan.localEmpty(0, 0, 0, 0, 0, 0))
        assertFalse(RestorePlan.localEmpty(1, 0, 0, 0, 0, 0)); assertFalse(RestorePlan.localEmpty(0, 1, 0, 0, 0, 0))
        assertFalse(RestorePlan.localEmpty(0, 0, 1, 0, 0, 0)); assertFalse(RestorePlan.localEmpty(0, 0, 0, 1, 0, 0))
        assertFalse(RestorePlan.localEmpty(0, 0, 0, 0, 1, 0)); assertFalse(RestorePlan.localEmpty(0, 0, 0, 0, 0, 1))
    }

    @Test fun oseliIsAPart() {
        assertTrue("oseli" in FullBackup.PARTS)
        assertEquals(setOf("home"), PrefsPart.ALLOW["oseli"])
        assertTrue("koshel" in FullBackup.PARTS); assertEquals(setOf("tab"), PrefsPart.ALLOW["koshel"])
        assertEquals(listOf("kursy", "oseli", "hub"), RestorePlan.order(setOf("hub", "oseli", "kursy")))
    }

    @Test fun hubLast() = assertEquals(listOf("boxes", "kursy", "hub"), RestorePlan.order(setOf("hub", "kursy", "boxes")))

    @Test fun unknownPartsNotOrdered() = assertEquals(listOf("kolesa"), RestorePlan.order(setOf("future", "kolesa")))

    @Test fun rollbackOnlyTouched() {
        assertEquals(listOf("kolesa", "hub"), RestorePlan.order(RestorePlan.rollback(setOf("kolesa"))))
        assertEquals(setOf("hub", "boxes"), RestorePlan.rollback(setOf("boxes", "future")))
    }
}
