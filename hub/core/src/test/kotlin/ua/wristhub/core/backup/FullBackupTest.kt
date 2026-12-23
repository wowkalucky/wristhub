package ua.wristhub.core.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ua.wristhub.core.Backup
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FullBackupTest {
    private val body = buildJsonObject { put("x", JsonPrimitive(1)) }
    private val s = Snapshot("2026-12-23T03:12:00+02:00", "0.13.0", mapOf("hub" to Part(1, body), "kolesa" to Part(1, buildJsonObject { put("v", JsonPrimitive("a")) })))

    @Test fun roundTrip() = assertEquals(s, FullBackup.decode(FullBackup.encode(s)))

    @Test fun envelope() {
        val o = Json.parseToJsonElement(FullBackup.encode(s)).jsonObject
        assertEquals("wristhub", o["app"]!!.jsonPrimitive.content)
        assertEquals("full", o["kind"]!!.jsonPrimitive.content)
        assertEquals(1, o["version"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun otherFileIsNull() {
        assertNull(FullBackup.decode(Backup.wrap("kolesa", 1, body)))
        assertNull(FullBackup.decode("not json"))
        assertNull(FullBackup.decode(FullBackup.encode(s).replace("\"version\":1,\"createdAt\"", "\"version\":2,\"createdAt\"")))
    }

    @Test fun unknownPartKept() {
        val f = FullBackup.decode(FullBackup.encode(s.copy(parts = s.parts + ("future" to Part(5, body)))))!!
        assertEquals(Part(5, body), f.parts["future"])
    }

    @Test fun statusTooNewAndBroken() {
        assertEquals(PartStatus.TOO_NEW, FullBackup.status(Part(3, body), max = 2))
        assertEquals(PartStatus.BROKEN, FullBackup.status(Part(1, body, broken = true), 1))
        assertEquals(PartStatus.OK, FullBackup.status(Part(1, body), 1))
    }

    @Test fun rawPartIsBroken() {
        val p = FullBackup.rawPart("{oops")
        assertTrue(p.broken); assertEquals(JsonPrimitive("{oops"), p.body); assertEquals(0, p.version)
        assertEquals(p, FullBackup.decode(FullBackup.encode(s.copy(parts = mapOf("kursy" to p))))!!.parts["kursy"])
    }

    @Test fun hashIgnoresCreatedAt() {
        val h = FullBackup.hash(s)
        assertEquals(h, FullBackup.hash(s.copy(createdAt = "2026-12-24T01:00:00+02:00", appVersion = "0.14.0")))
        assertNotEquals(h, FullBackup.hash(s.copy(parts = mapOf("hub" to Part(1, body)))))
        assertTrue(Regex("[0-9a-f]{64}").matches(h))
    }

    @Test fun names() {
        assertEquals("wristhub-2026-12-23.json", BackupNames.file(LocalDate.of(2026, 12, 23)))
        assertEquals(LocalDate.of(2026, 12, 23), BackupNames.date("wristhub-2026-12-23.json"))
        assertNull(BackupNames.date("wristhub-2026-12-23 (1).json"))
        assertNull(BackupNames.date("wristhub-2026-13-01.json"))
        assertNull(BackupNames.date("kolesa-2026-12-23.json"))
    }
}
