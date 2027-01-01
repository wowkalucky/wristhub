package ua.wristhub.core.backup

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestorePlanTest {
    @Test fun hubWins() = assertEquals(mapOf("kursy" to false), RestorePlan.enable(setOf("hub", "kursy"), mapOf("kursy" to false)))

    @Test fun restoredAppsTurnOn() = assertEquals(mapOf("kursy" to true, "svitlo" to true), RestorePlan.enable(setOf("kursy", "svitlo"), null))

    @Test fun hubWithoutFlagsTurnsRestoredOn() = assertEquals(mapOf("tarify" to true), RestorePlan.enable(setOf("hub", "tarify"), null))

    @Test fun empty() {
        assertTrue(RestorePlan.localEmpty(0))
        assertFalse(RestorePlan.localEmpty(1))
    }

    @Test fun publicPartsOnly() {
        assertEquals(listOf("hub", "svitlo", "tarify", "kursy"), FullBackup.PARTS)
        assertEquals(setOf("shown"), PrefsPart.ALLOW["kursy"])
        assertEquals(listOf("svitlo", "kursy", "hub"), RestorePlan.order(setOf("hub", "kursy", "svitlo")))
    }

    @Test fun hubLast() = assertEquals(listOf("tarify", "kursy", "hub"), RestorePlan.order(setOf("hub", "kursy", "tarify")))

    @Test fun unknownPartsNotOrdered() = assertEquals(listOf("kursy"), RestorePlan.order(setOf("future", "kursy")))

    @Test fun rollbackOnlyTouched() {
        assertEquals(listOf("kursy", "hub"), RestorePlan.order(RestorePlan.rollback(setOf("kursy"))))
        assertEquals(setOf("hub", "tarify"), RestorePlan.rollback(setOf("tarify", "future")))
    }

    /** A file written by an older version holds parts of apps that are no longer here: they are read, kept, and never restored. */
    @Test fun oldFileWithRemovedAppsRestoresTheRest() {
        val body = buildJsonObject { put("x", JsonPrimitive(1)) }
        val removed = listOf("boxes", "remonty", "kolesa", "oseli", "koshel")
        val old = Snapshot("2026-12-30T03:00:00+02:00", "0.31.1",
            (listOf("hub", "svitlo", "tarify", "kursy") + removed).associateWith { Part(1, body) })
        val read = FullBackup.decode(FullBackup.encode(old))!!
        assertEquals(old.parts.keys, read.parts.keys)
        val chosen = read.parts.keys
        assertEquals(listOf("svitlo", "tarify", "kursy", "hub"), RestorePlan.order(chosen))
        assertEquals(setOf("hub", "svitlo", "tarify", "kursy"), RestorePlan.rollback(chosen))
        assertEquals(mapOf("svitlo" to true, "tarify" to true, "kursy" to true), RestorePlan.enable(chosen - "hub", null))
        // the hub part of an old file may switch removed apps on: they stay unknown to the hub
        assertEquals(listOf("svitlo", "tarify", "kursy"), ua.wristhub.core.HubApps.ordered(listOf("boxes", "remonty", "svitlo", "tarify", "kursy")))
    }
}
