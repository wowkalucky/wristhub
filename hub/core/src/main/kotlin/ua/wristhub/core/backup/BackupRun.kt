package ua.wristhub.core.backup

import java.time.LocalDate

sealed class RunResult {
    data class Uploaded(val last: LastUpload, val deleted: Int) : RunResult()
    object Unchanged : RunResult()
    object NeedsSignIn : RunResult()
    /** Nothing on this phone yet while the Drive has copies: no upload until the person restores or adds data. */
    object Held : RunResult()
    data class Failed(val message: String) : RunResult()
}

/**
 * One daily backup: find (or make) the «WristHub» folder, skip when the same content is already there, else write
 * today's file (the same day rewrites it), then thin out old copies. The folder is looked up every run — a cached id
 * of a folder deleted by hand would send the copy to the bin.
 */
class BackupRun(private val drive: Drive) {
    /**
     * [localEmpty]: this phone holds no records yet. Before its first own upload ([last] null) it never writes over
     * the Drive's copies — a new phone must not push an empty state there. Today's file is rewritten only when it is
     * this phone's own ([last]); another device's copy of today stays and a second file with the same name is made.
     */
    fun run(s: Snapshot, today: LocalDate, account: String, last: LastUpload?, localEmpty: Boolean = false): RunResult = try {
        val folder = drive.folder(FOLDER)
        val files = drive.list(folder)
        val hash = FullBackup.hash(s)
        if (Skip.unchanged(hash, last, account, folder, files.map { it.id }.toSet())) RunResult.Unchanged
        else if (localEmpty && last == null && files.any { BackupNames.date(it.name) != null }) RunResult.Held
        else {
            val name = BackupNames.file(today)
            val text = FullBackup.encode(s)
            val existing = files.firstOrNull { it.name == name && it.id == last?.fileId }
            val id = existing?.id?.also { drive.update(it, text) } ?: drive.create(folder, name, text)
            val dated = files.mapNotNull { f -> BackupNames.date(f.name)?.let { it to f } }
            val drop = Rotation.drop(dated.map { it.first } + today)
            var deleted = 0
            dated.filter { it.first in drop && it.second.id != id }.forEach { (_, f) ->
                try { drive.delete(f.id); deleted++ } catch (e: Exception) { /* stays; next run tries again */ }
            }
            RunResult.Uploaded(LastUpload(hash, account, folder, id), deleted)
        }
    } catch (e: DriveError) {
        if (e.auth) RunResult.NeedsSignIn else RunResult.Failed(e.message ?: "HTTP ${e.code}")
    } catch (e: Exception) {
        RunResult.Failed(e.message ?: e.javaClass.simpleName)
    }

    /** The copies in the folder, newest first; files with other names are not copies. */
    fun copies(folderId: String): List<Pair<LocalDate, DriveFile>> =
        drive.list(folderId).mapNotNull { f -> BackupNames.date(f.name)?.let { it to f } }.sortedByDescending { it.first }

    companion object { const val FOLDER = "WristHub" }
}
