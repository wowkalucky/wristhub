package ua.wristhub.core.backup

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RotationTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun days(from: String, n: Int) = (0 until n).map { d(from).plusDays(it.toLong()) }

    @Test fun fewKeptAll() = assertEquals(emptySet(), Rotation.drop(days("2026-12-21", 3)))

    @Test fun thirtyDailies() {
        val all = days("2026-11-24", 30)
        val keep = Rotation.keep(all)
        assertEquals((listOf("2026-11-30", "2026-12-06", "2026-12-13") + days("2026-12-17", 7).map { it.toString() }).map(::d).toSet(), keep)
        assertEquals(20, Rotation.drop(all).size)
    }

    @Test fun newestAlwaysKept() = assertEquals(setOf(d("2026-12-23")), Rotation.keep(listOf(d("2026-12-23"))))

    @Test fun sparseKept() {
        val all = listOf("2026-01-15", "2026-03-10", "2026-12-01").map(::d)
        assertEquals(all.toSet(), Rotation.keep(all))
    }

    @Test fun nineMonthlies() {
        val all = (4..12).map { LocalDate.of(2026, it, 1) }
        assertEquals((6..12).map { LocalDate.of(2026, it, 1) }.toSet(), Rotation.keep(all))
        assertEquals(setOf(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 5, 1)), Rotation.drop(all))
    }

    private val last = LastUpload("h", "a@x", "F", "file1")

    @Test fun skipOnlyWhenAllMatch() {
        assertTrue(Skip.unchanged("h", last, "a@x", "F", setOf("file1", "file2")))
        assertFalse(Skip.unchanged("h", null, "a@x", "F", setOf("file1")))
        assertFalse(Skip.unchanged("h2", last, "a@x", "F", setOf("file1")))
        assertFalse(Skip.unchanged("h", last, "b@x", "F", setOf("file1")))
        assertFalse(Skip.unchanged("h", last, "a@x", "G", setOf("file1")))
        assertFalse(Skip.unchanged("h", last, "a@x", "F", setOf("file2")))
    }

    private val day = 86_400_000L

    @Test fun nag() {
        val since = 1_000_000_000_000L
        assertTrue(Nag.due(null, null, since + 3 * day, since))
        assertFalse(Nag.due(null, null, since + 2 * day, since))
        val now = since + 30 * day
        assertFalse(Nag.due(now - 2 * day, null, now, since))
        assertFalse(Nag.due(now - 4 * day, now - day, now, since))
        assertTrue(Nag.due(now - 10 * day, now - 8 * day, now, since))
        assertTrue(Nag.due(now - 4 * day, null, now, since))
    }
}
