package ua.wristhub.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class BackupTest {
    private val body = buildJsonObject { put("x", JsonPrimitive(1)) }

    @Test fun roundTrip() {
        val r = Backup.unwrap(Backup.wrap("tarify", 1, body), "tarify", maxVersion = 1)
        assertIs<Backup.Result.Ok>(r); assertEquals(1, r.version); assertEquals(body, r.body)
    }

    @Test fun otherAppIsWrongApp() {
        assertEquals(Backup.Result.WrongApp, Backup.unwrap(Backup.wrap("svitlo", 1, body), "tarify", 1))
    }

    @Test fun newerVersionIsTooNew() {
        assertEquals(Backup.Result.TooNew(3), Backup.unwrap(Backup.wrap("tarify", 3, body), "tarify", 2))
    }

    @Test fun garbageIsBroken() {
        assertEquals(Backup.Result.Broken, Backup.unwrap("not json", "tarify", 1))
        assertEquals(Backup.Result.Broken, Backup.unwrap("""{"app":"tarify"}""", "tarify", 1))
    }
}
