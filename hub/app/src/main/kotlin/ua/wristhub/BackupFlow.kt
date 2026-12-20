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
) {
    private var pendingExport: String? = null

    fun export() {
        pendingExport = current()
        a.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "$stem-${LocalDate.now()}.json"), REQ_EXPORT)
    }

    fun import() {
        a.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_IMPORT)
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
        val what = describe(r) ?: return toast("Файл пошкоджений або не той")
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Замінити дані?")
            .setMessage("У файлі: $what.\nПоточні дані збережуться — імпорт можна скасувати.")
            .setPositiveButton("Замінити") { _, _ ->
                // Keep the state from before the first import until it is restored: a second import must not overwrite it.
                val kept = File(a.filesDir, "$stem-before-import.json").apply { if (!exists()) writeText(current()) }
                replace(r)
                AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage("Імпортовано: $what.")
                    .setPositiveButton("Добре", null)
                    .setNegativeButton("Повернути як було") { _, _ -> undo() }
                    .show()
            }
            .setNegativeButton("Скасувати", null).show()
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
