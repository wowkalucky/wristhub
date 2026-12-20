package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import java.io.File
import java.time.LocalDate
import ua.wristhub.core.Backup

/**
 * Export / import of one micro-app's data through the system file picker — Google Drive is one of its places,
 * no Google sign-in needed. The host activity forwards [onResult]; before replacing anything the current data is
 * kept as `<stem>-before-import.json`, so an import can be undone.
 */
class BackupFlow(
    private val a: Activity,
    private val app: String,
    private val stem: String,
    private val version: Int,
    private val current: () -> String, // the current data, already wrapped with Backup.wrap
    private val describe: (Backup.Result.Ok) -> String?, // «N місяців, M оплат» or null when the body is unusable
    private val replace: (Backup.Result.Ok) -> Unit,
    private val restore: (String) -> Unit, // the kept file text, to undo
    /** Optional: ask what goes into the file, then call back with the wrapped text and a file-name suffix (or null). */
    private val exportPick: ((done: (text: String, suffix: String?) -> Unit) -> Unit)? = null,
    /** Optional: ask what to take from the file, then [commit] it; false when the body is unusable. */
    private val importPick: ((ok: Backup.Result.Ok, commit: (what: String, action: () -> Unit) -> Unit) -> Boolean)? = null,
) {
    private var pendingExport: String? = null

    /**
     * Export through «Поділитися»: Google Drive offers «Зберегти на Диску» there (some vendors replace the system file
     * picker with one that has no Drive in it); any messenger or «Файли» works too.
     */
    fun export() {
        val pick = exportPick ?: return send(current(), null)
        pick { text, suffix -> send(text, suffix) }
    }

    private fun send(text: String, suffix: String?) {
        val name = listOfNotNull(stem, suffix?.replace(Regex("[^\\p{L}\\p{N}]+"), "-")?.trim('-')?.takeIf { it.isNotEmpty() }, LocalDate.now().toString()).joinToString("-")
        val f = File(File(a.cacheDir, "share").apply { mkdirs() }, "$name.json")
        f.writeText(text)
        val uri = androidx.core.content.FileProvider.getUriForFile(a, "ua.wristhub.files", f)
        a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/json"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, f.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Зберегти копію: Google Диск, Файли…"))
    }

    /** Import: a chooser of apps that can hand over a file — Google Drive among them. */
    fun import() {
        a.startActivityForResult(Intent.createChooser(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),
            "Відкрити резервну копію"), REQ_IMPORT)
    }

    /** true when the result was ours. */
    fun onResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != REQ_EXPORT && requestCode != REQ_IMPORT) return false
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) return true
        try {
            if (requestCode == REQ_EXPORT) {
                a.contentResolver.openOutputStream(uri, "wt")!!.use { it.write((pendingExport ?: current()).toByteArray()) }
                toast("Збережено")
            } else {
                val text = a.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                when (val r = Backup.unwrap(text, app, version)) {
                    is Backup.Result.Ok -> confirm(r)
                    Backup.Result.WrongApp -> toast("Це файл іншого застосунку")
                    is Backup.Result.TooNew -> toast("Файл з новішої версії — онови WristHub")
                    Backup.Result.Broken -> toast("Файл пошкоджений або не той")
                }
            }
        } catch (e: Exception) { toast("Не вдалося: ${e.message ?: e.javaClass.simpleName}") }
        return true
    }

    private fun confirm(r: Backup.Result.Ok) {
        importPick?.let { pick -> if (!pick(r) { what, action -> commit(what, action) }) toast("Файл пошкоджений або не той"); return }
        val what = describe(r) ?: return toast("Файл пошкоджений або не той")
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Замінити дані?")
            .setMessage("У файлі: $what.\nПоточні дані збережуться — імпорт можна скасувати.")
            .setPositiveButton("Замінити") { _, _ -> commit(what) { replace(r) } }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    /** Keeps the data from before the first import (a second import must not overwrite it), applies, offers to undo. */
    private fun commit(what: String, action: () -> Unit) {
        File(a.filesDir, "$stem-before-import.json").apply { if (!exists()) writeText(current()) }
        action()
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setMessage("Імпортовано: $what.")
            .setPositiveButton("Добре", null)
            .setNegativeButton("Повернути як було") { _, _ -> undo() }
            .showStyled()
    }

    /** When the data before an import is still kept: «DD.MM», else null — show «Повернути дані до імпорту». */
    fun keptOn(): String? = File(a.filesDir, "$stem-before-import.json").takeIf { it.exists() }?.let {
        java.text.SimpleDateFormat("dd.MM", java.util.Locale.ROOT).format(java.util.Date(it.lastModified())) }

    fun undo() {
        val kept = File(a.filesDir, "$stem-before-import.json")
        if (!kept.exists()) return
        restore(kept.readText()); kept.delete(); toast("Повернуто дані до імпорту")
    }

    private fun toast(s: String) = android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show()

    companion object {
        private const val REQ_EXPORT = 51
        private const val REQ_IMPORT = 52
    }
}
