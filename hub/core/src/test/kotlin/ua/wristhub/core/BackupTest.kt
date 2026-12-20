package ua.wristhub.core

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import ua.wristhub.core.boxes.Box
import ua.wristhub.core.boxes.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class BackupTest {
    private val body = buildJsonObject { put("x", JsonPrimitive(1)) }

    @Test fun roundTrip() {
        val r = Backup.unwrap(Backup.wrap("remonty", 1, body), "remonty", maxVersion = 1)
        assertIs<Backup.Result.Ok>(r); assertEquals(1, r.version); assertEquals(body, r.body)
    }

    @Test fun otherAppIsWrongApp() {
        assertEquals(Backup.Result.WrongApp, Backup.unwrap(Backup.wrap("boxes", 1, body), "remonty", 1))
    }

    @Test fun newerVersionIsTooNew() {
        assertEquals(Backup.Result.TooNew(3), Backup.unwrap(Backup.wrap("remonty", 3, body), "remonty", 2))
    }

    @Test fun garbageIsBroken() {
        assertEquals(Backup.Result.Broken, Backup.unwrap("not json", "remonty", 1))
        assertEquals(Backup.Result.Broken, Backup.unwrap("""{"app":"remonty"}""", "remonty", 1))
    }

    @Test fun boxesBodyHasNoCredentials() {
        val text = Backup.wrap("boxes", 1, Backup.boxesBody(Ledger(listOf(Box("b1", "Бокс 1", 0, "2026-01"))), mapOf("2026-02" to 12)))
        assertFalse(listOf("email", "password", "consumer").any { it in text }, text)
        val ok = Backup.unwrap(text, "boxes", 1) as Backup.Result.Ok
        val (l, cab) = Backup.boxesFrom(ok.body)!!
        assertEquals("Бокс 1", l.boxes.single().name); assertEquals(mapOf("2026-02" to 12), cab)
        assertEquals(setOf("ledger", "cabinet"), ok.body.jsonObject.keys)
    }
}
