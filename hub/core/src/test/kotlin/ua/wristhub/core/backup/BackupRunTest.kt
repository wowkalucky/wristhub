package ua.wristhub.core.backup

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BackupRunTest {
    private class FakeDrive : Drive {
        val folders = mutableMapOf<String, String>() // name -> id
        val files = mutableMapOf<String, Triple<String, String, String>>() // id -> (folder, name, text)
        var writes = 0; var n = 0
        var failDelete = false
        var error: DriveError? = null
        override fun account() = "a@x"
        override fun folder(name: String): String { error?.let { throw it }; return folders.getOrPut(name) { "F${++n}" } }
        override fun list(folderId: String) = files.filter { it.value.first == folderId }.map { DriveFile(it.key, it.value.second, it.value.third.length.toLong()) }
        override fun create(folderId: String, name: String, text: String): String { writes++; val id = "f${++n}"; files[id] = Triple(folderId, name, text); return id }
        override fun update(fileId: String, text: String) { writes++; files[fileId] = files[fileId]!!.copy(third = text) }
        override fun download(fileId: String) = files[fileId]!!.third
        override fun delete(fileId: String) { if (failDelete) throw DriveError(500, false); files.remove(fileId) }
        fun names() = files.values.map { it.second }.toSet()
    }

    private val today = LocalDate.of(2026, 12, 23)
    private fun snap(v: String = "a") = Snapshot("2026-12-23T03:00:00+02:00", "0.13.0", mapOf("hub" to Part(1, buildJsonObject { put("v", JsonPrimitive(v)) })))

    @Test fun firstRunCreatesFolderAndFile() {
        val d = FakeDrive()
        val r = BackupRun(d).run(snap(), today, "a@x", null)
        assertIs<RunResult.Uploaded>(r)
        assertEquals(mapOf("WristHub" to r.last.folderId), d.folders)
        val f = d.files[r.last.fileId]!!
        assertEquals("wristhub-2026-12-23.json", f.second)
        assertEquals(snap(), FullBackup.decode(f.third))
        assertEquals(FullBackup.hash(snap()), r.last.hash); assertEquals("a@x", r.last.account)
    }

    @Test fun sameDayUpdates() {
        val d = FakeDrive()
        val first = BackupRun(d).run(snap("a"), today, "a@x", null) as RunResult.Uploaded
        val second = BackupRun(d).run(snap("b"), today, "a@x", first.last) as RunResult.Uploaded
        assertEquals(first.last.fileId, second.last.fileId)
        assertEquals(1, d.files.size)
        assertEquals(snap("b"), FullBackup.decode(d.files.values.single().third))
    }

    @Test fun unchangedSkips() {
        val d = FakeDrive()
        val first = BackupRun(d).run(snap(), today, "a@x", null) as RunResult.Uploaded
        val w = d.writes
        assertEquals(RunResult.Unchanged, BackupRun(d).run(snap(), today.plusDays(1), "a@x", first.last))
        assertEquals(w, d.writes)
    }

    @Test fun deletedFileUploadsAgain() {
        val d = FakeDrive()
        val first = BackupRun(d).run(snap(), today, "a@x", null) as RunResult.Uploaded
        d.files.clear()
        assertIs<RunResult.Uploaded>(BackupRun(d).run(snap(), today, "a@x", first.last))
        assertEquals(1, d.files.size)
    }

    @Test fun otherAccountUploads() {
        val d = FakeDrive()
        val first = BackupRun(d).run(snap(), today, "a@x", null) as RunResult.Uploaded
        assertIs<RunResult.Uploaded>(BackupRun(d).run(snap(), today.plusDays(1), "b@x", first.last))
    }

    @Test fun rotatesAfterUpload() {
        val d = FakeDrive()
        val folder = d.folder("WristHub")
        val old = (0 until 30).map { LocalDate.of(2026, 11, 23).plusDays(it.toLong()) } // 11-23 .. 12-22
        old.forEach { d.create(folder, BackupNames.file(it), "{}") }
        d.create(folder, "notes.txt", "x"); d.create(folder, "wristhub-2026-12-01 (1).json", "x")
        val r = BackupRun(d).run(snap(), today, "a@x", null)
        assertIs<RunResult.Uploaded>(r)
        val expected = Rotation.keep(old + today).map(BackupNames::file).toSet() + "notes.txt" + "wristhub-2026-12-01 (1).json"
        assertEquals(expected, d.names())
        assertEquals(old.size + 1 - Rotation.keep(old + today).size, r.deleted)
    }

    @Test fun deleteFailureIgnored() {
        val d = FakeDrive()
        val folder = d.folder("WristHub")
        (0 until 20).forEach { d.create(folder, BackupNames.file(LocalDate.of(2026, 12, 1).plusDays(it.toLong())), "{}") }
        d.failDelete = true
        val r = BackupRun(d).run(snap(), today, "a@x", null)
        assertIs<RunResult.Uploaded>(r); assertEquals(0, r.deleted)
    }

    @Test fun folderLookedUpEveryRun() {
        val d = FakeDrive()
        val first = BackupRun(d).run(snap("a"), today, "a@x", null) as RunResult.Uploaded
        d.folders.clear(); d.files.clear() // the folder was deleted by hand
        val r = BackupRun(d).run(snap("a"), today.plusDays(1), "a@x", first.last) as RunResult.Uploaded
        assertEquals(d.folders["WristHub"], r.last.folderId)
        assertTrue(d.files.values.all { it.first == r.last.folderId })
    }

    @Test fun authErrorNeedsSignIn() {
        val d = FakeDrive().apply { error = DriveError(401, true) }
        assertEquals(RunResult.NeedsSignIn, BackupRun(d).run(snap(), today, "a@x", null))
        val e = FakeDrive().apply { error = DriveError(500, false) }
        assertIs<RunResult.Failed>(BackupRun(e).run(snap(), today, "a@x", null))
    }

    @Test fun foreignSameDayFileNotOverwritten() {
        val d = FakeDrive()
        val folder = d.folder("WristHub")
        val good = d.create(folder, "wristhub-2026-12-23.json", "GOOD") // today's copy from the old phone
        val r = BackupRun(d).run(snap(), today, "a@x", null) as RunResult.Uploaded
        assertEquals("GOOD", d.files[good]!!.third)
        assertTrue(r.last.fileId != good); assertEquals(2, d.files.size)
    }

    @Test fun emptyPhoneHeldWhenCopiesExist() {
        val d = FakeDrive()
        val folder = d.folder("WristHub")
        d.create(folder, "wristhub-2026-12-22.json", "GOOD")
        val w = d.writes
        assertEquals(RunResult.Held, BackupRun(d).run(snap(), today, "a@x", null, localEmpty = true))
        assertEquals(w, d.writes)
    }

    @Test fun emptyPhoneUploadsWhenNoCopies() =
        assertIs<RunResult.Uploaded>(BackupRun(FakeDrive()).run(snap(), today, "a@x", null, localEmpty = true))

    @Test fun emptyAfterOwnUploadsIsNotHeld() {
        val d = FakeDrive()
        val first = BackupRun(d).run(snap("a"), today, "a@x", null) as RunResult.Uploaded
        assertIs<RunResult.Uploaded>(BackupRun(d).run(snap("b"), today, "a@x", first.last, localEmpty = true))
    }

    @Test fun copiesNewestFirst() {
        val d = FakeDrive()
        val folder = d.folder("WristHub")
        d.create(folder, "wristhub-2026-12-20.json", "{}"); d.create(folder, "wristhub-2026-12-22.json", "{}"); d.create(folder, "x.json", "{}")
        assertEquals(listOf(LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 20)), BackupRun(d).copies(folder).map { it.first })
    }
}
