package ua.wristhub.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SafeJsonFileTest {
    private fun tmp() = File.createTempFile("safe", ".json").apply { deleteOnExit() }

    @Test fun validRunsOncePerFileVersion() {
        val f = tmp().apply { writeText("""{"a":1}""") }
        var checks = 0
        val s = SafeJsonFile(f) { checks++; it.startsWith("{") }
        s.read(); s.read(); s.write("""{"a":2}"""); s.read()
        assertEquals(1, checks) // our own write is trusted; nothing re-checks an unchanged file
    }
    @Test fun outsideChangeIsCheckedAgain() {
        val f = tmp().apply { writeText("""{"a":1}""") }
        var checks = 0
        val s = SafeJsonFile(f) { checks++; it.startsWith("{") }
        s.read()
        f.writeText("""{"a":12345}"""); f.setLastModified(f.lastModified() + 2000)
        s.read()
        assertEquals(2, checks)
    }
    @Test fun corruptionStillCaught() {
        val f = tmp().apply { writeText("""{"a":1}""") }
        val s = SafeJsonFile(f) { it.startsWith("{") }
        s.read()
        f.writeText("oops, broken"); f.setLastModified(f.lastModified() + 2000)
        assertNull(s.read()); assertTrue(s.broken)
    }
    @Test fun decodedIsCachedUntilTheFileChanges() {
        val f = tmp().apply { writeText("""{"a":1}""") }
        var decodes = 0
        val s = SafeJsonFile(f)
        val a = s.decoded { decodes++; it.length }
        val b = s.decoded { decodes++; it.length }
        assertSame(a, b); assertEquals(1, decodes)
        s.write("""{"a":22}""")
        assertEquals(8, s.decoded { decodes++; it.length }); assertEquals(2, decodes)
    }
    @Test fun decodedNullForMissingFile() = assertNull(SafeJsonFile(File(tmp().parentFile, "none-${System.nanoTime()}.json")).decoded { it })
}
