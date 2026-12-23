package ua.wristhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import ua.wristhub.core.backup.BackupRun
import ua.wristhub.core.backup.DriveFile
import ua.wristhub.core.backup.DriveRest
import ua.wristhub.core.backup.FullBackup
import ua.wristhub.core.backup.PartStatus
import ua.wristhub.core.backup.Snapshot
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * «Резервні копії»: the daily copy of the whole hub in the «WristHub» folder on the user's Google Drive — switch,
 * account, status, «Зробити копію зараз», restore from a date (with «Повернути як було»).
 */
class BackupActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var bp: BackupPrefs
    private lateinit var body: LinearLayout
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = Ui(this); window.statusBarColor = ui.bg
        bp = BackupPrefs(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        root.addView(ui.settingsHeader(this, "Резервні копії"))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        setContentView(ui.page(root))
        show()
    }

    override fun onResume() { super.onResume(); if (::body.isInitialized) show() }

    private fun lp(top: Int = 8) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(top) }

    private fun show() {
        body.removeAllViews()
        val gms = DriveAuth.available(this)
        body.addView(ui.settingsCard("Google Диск").apply {
            addView(LinearLayout(this@BackupActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(ui.label("Щоденна копія всіх застосунків", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.switch(bp.enabled) { on -> if (on) signIn() else { bp.enabled = false; DriveBackupJob.cancel(this@BackupActivity); show() } }.apply { isEnabled = gms && !busy })
            })
            if (!gms) { addView(ui.label("Потрібні сервіси Google Play — на цьому телефоні їх немає.", 13f, ui.muted)); return@apply }
            if (!bp.enabled) {
                addView(ui.label("Раз на добу WristHub кладе один файл з даними всіх застосунків у папку «WristHub» на твоєму Google Диску. " +
                    "Застосунок бачить лише цю папку. Паролі в копію не потрапляють. Вимкнення не видаляє копій з Диска.", 12.5f, ui.muted).apply { setPadding(0, ui.dp(6), 0, 0) })
                return@apply
            }
            addView(LinearLayout(this@BackupActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, ui.dp(6), 0, 0)
                addView(ui.label("Акаунт: ${bp.account ?: "Google"}", 14f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.pill("Змінити", false, 13f) { change() })
            })
            addView(ui.label(statusLine(), 14f, if (bp.status == "ok" || bp.status == null) ui.text else ui.accent).apply { setPadding(0, ui.dp(6), 0, 0) })
            if (bp.status == "signin") addView(ui.pill("Увійти", true, 14f) { signIn() }, lp())
            addView(ui.pill(if (busy) "Копіюю…" else "Зробити копію зараз", true, 14f) { backupNow() }.apply { isEnabled = !busy }, lp(10))
            addView(ui.pill("Відновити з копії…", false, 14f) { pickCopy() }.apply { isEnabled = !busy }, lp())
            addView(ui.label("Зберігаються: 7 щоденних, 4 щотижневі, 6 щомісячних. Папка «WristHub» на Диску — застосунок бачить лише її.", 12.5f, ui.muted).apply { setPadding(0, ui.dp(8), 0, 0) })
        }, lp(12))
        HubState.undoKeptOn(this)?.let { d ->
            body.addView(ui.pill("Повернути дані до відновлення ($d)", false, 14f) {
                busy = true; show()
                bg({ HubState.undo(this) }) { ok -> busy = false; toast(if (ok) "Повернуто дані до відновлення" else "Не вдалося повернути — спробуй ще раз"); show() }
            }.apply { isEnabled = !busy }, lp(12))
        }
    }

    private fun statusLine(): String {
        val t = bp.lastSuccess
        val last = if (t == 0L) "Копії ще не було" else {
            val dt = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault())
            val day = when (dt.toLocalDate()) { LocalDate.now() -> "сьогодні"; LocalDate.now().minusDays(1) -> "вчора"; else -> dt.format(DateTimeFormatter.ofPattern("dd.MM")) }
            "Остання копія: $day ${dt.format(DateTimeFormatter.ofPattern("HH:mm"))}" + if (bp.lastSize > 0) " · ${(bp.lastSize + 1023) / 1024} КБ" else ""
        }
        return when (bp.status) {
            "signin" -> "Потрібен вхід у Google — копії на паузі. $last"
            "held" -> "На паузі: на телефоні ще немає даних, а на Диску є копії — віднови з копії або додай дані. $last"
            "error" -> "$last\nОстанній раз не вдалося: ${bp.error ?: "помилка"}"
            else -> last
        }
    }

    // --- sign-in ---

    private fun signIn() {
        DriveAuth.client(this).authorize(DriveAuth.request())
            .addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) startIntentSenderForResult(pi.intentSender, REQ_AUTH, null, 0, 0, 0, null)
                else r.accessToken?.let { granted(it) } ?: show()
            }
            .addOnFailureListener { e -> toast("Не вдалося увійти: ${e.message ?: e.javaClass.simpleName}"); show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_AUTH) return
        if (resultCode != RESULT_OK || data == null) { show(); return }
        try { DriveAuth.client(this).getAuthorizationResultFromIntent(data).accessToken?.let { granted(it) } ?: show() }
        catch (e: Exception) { toast("Не вдалося увійти: ${e.message ?: e.javaClass.simpleName}"); show() }
    }

    /** Signed in: remember the account; on a phone with nothing yet and copies on the Drive — offer the newest. */
    private fun granted(token: String) {
        bg({
            val drive = DriveRest(UrlConnectionTransport()) { token }
            val account = drive.account()
            val copies = BackupRun(drive).copies(drive.folder(BackupRun.FOLDER))
            account to copies
        }) { (account, copies) ->
            bp.account = account; bp.enabled = true
            if (bp.enabledAt == 0L) bp.enabledAt = System.currentTimeMillis()
            if (bp.status == "signin") bp.status = null
            val newest = copies.firstOrNull()
            // The daily job starts only after the offer: a new phone must not upload its empty state first.
            if (newest != null && HubState.localEmpty(this)) {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Знайдено копію від ${newest.first.format(DMY)}")
                    .setMessage("На цьому телефоні ще немає даних. Відновити з копії?")
                    .setPositiveButton("Відновити…") { _, _ -> DriveBackupJob.schedule(this); open(newest.second, newest.first) }
                    .setNegativeButton("Ні") { _, _ -> DriveBackupJob.schedule(this); show() }
                    .setCancelable(false).showStyled()
                show()
            } else { DriveBackupJob.schedule(this); backupNow() }
        }
    }

    private fun change() {
        busy = true; show()
        bg({ DriveAuth.tokenSilently(this)?.let { DriveAuth.revoke(this, it) } }) {
            busy = false; bp.forget(); bp.enabled = false; DriveBackupJob.cancel(this); show(); signIn()
        }
    }

    // --- backup ---

    private fun backupNow() {
        busy = true; show()
        bg({ DriveBackupJob.run(this) }) { r ->
            busy = false; show()
            toast(when (r) {
                is ua.wristhub.core.backup.RunResult.Uploaded -> "Копію збережено"
                ua.wristhub.core.backup.RunResult.Unchanged -> "Змін немає — остання копія актуальна"
                ua.wristhub.core.backup.RunResult.NeedsSignIn -> "Потрібен вхід у Google"
                ua.wristhub.core.backup.RunResult.Held -> "Не копіюю: телефон порожній, а на Диску є копії"
                is ua.wristhub.core.backup.RunResult.Failed -> "Не вдалося: ${r.message}"
            })
        }
    }

    // --- restore ---

    /** A Drive client, or throws with a message a person understands. */
    private fun drive(): DriveRest = when (val t = DriveAuth.token(this)) {
        is DriveAuth.Token.Ok -> DriveRest(UrlConnectionTransport()) { t.value }
        DriveAuth.Token.NeedsPerson -> throw NeedsSignIn()
        is DriveAuth.Token.Transient -> throw IllegalStateException("немає зв'язку з Google")
    }

    private class NeedsSignIn : Exception("потрібен вхід у Google")

    private fun pickCopy() {
        bg({ drive().let { d -> BackupRun(d).copies(d.folder(BackupRun.FOLDER)) } }) { copies ->
            when {
                copies.isEmpty() -> toast("На Диску ще немає копій")
                else -> AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Відновити з копії")
                    .setItems(copies.map { (d, f) -> d.format(DMY) + (f.size?.let { " · ${(it + 1023) / 1024} КБ" } ?: "") }.toTypedArray()) { _, i ->
                        open(copies[i].second, copies[i].first)
                    }.setNegativeButton("Скасувати", null).showStyled()
            }
        }
    }

    private fun open(f: DriveFile, date: LocalDate) {
        bg({ FullBackup.decode(drive().download(f.id)) }) { s ->
            if (s == null) toast("Копія не читається — можливо, з новішої версії WristHub") else choose(s, date)
        }
    }

    private fun title(key: String) = if (key == "hub") "Налаштування хаба" else Lab.apps[key]?.title ?: key

    private fun choose(s: Snapshot, date: LocalDate) {
        val keys = FullBackup.PARTS.filter { it in s.parts }
        val usable = keys.associateWith { k -> val p = s.parts.getValue(k); FullBackup.status(p, HubState.MAX.getValue(k)) to HubState.describe(k, p) }
        val checked = keys.filter { usable.getValue(it).first == PartStatus.OK && usable.getValue(it).second != null }.toMutableSet()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(16), ui.dp(4), ui.dp(20), 0) }
        keys.forEach { k ->
            val (st, what) = usable.getValue(k)
            val ok = st == PartStatus.OK && what != null
            list.addView(CheckBox(this).apply {
                text = title(k) + "\n" + when { st == PartStatus.TOO_NEW -> "з новішої версії — онови WristHub"; !ok -> "пошкоджено — не відновлюється"; else -> what }
                textSize = 15f; isChecked = ok; isEnabled = ok; setPadding(ui.dp(8), ui.dp(8), 0, ui.dp(8))
                setOnCheckedChangeListener { _, on -> if (on) checked += k else checked -= k }
            })
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Копія від ${date.format(DMY)}")
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton("Відновити") { _, _ -> if (checked.isNotEmpty()) restore(s, checked.toSet()) }
            .setNegativeButton("Скасувати", null).showStyled()
    }

    private fun restore(s: Snapshot, selected: Set<String>) {
        busy = true; show()
        bg({ HubState.restore(this, s, selected) }) { out ->
            busy = false; show()
            val msg = when (out) {
                HubState.Outcome.Done -> null
                is HubState.Outcome.RolledBack -> "Не вдалося відновити «${title(out.part)}» — дані повернуто як було."
                is HubState.Outcome.Partial -> "Не вдалося відновити «${title(out.part)}», і повернути все теж не вдалося (${out.failed.joinToString { title(it) }}). " +
                    "Натисни «Повернути дані до відновлення», щоб спробувати ще раз."
            }
            if (msg != null) {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setMessage(msg).setPositiveButton("Добре", null).showStyled()
                return@bg
            }
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setMessage("Відновлено: ${FullBackup.PARTS.filter { it in selected }.joinToString(", ") { title(it) }}.")
                .setPositiveButton("Добре", null)
                .setNegativeButton("Повернути як було") { _, _ ->
                    busy = true; show()
                    bg({ HubState.undo(this) }) { ok -> busy = false; toast(if (ok) "Повернуто як було" else "Не вдалося повернути — спробуй ще раз"); show() }
                }.showStyled()
        }
    }

    // --- helpers ---

    private fun <T> bg(work: () -> T, done: (T) -> Unit) {
        Thread {
            val r = try { Result.success(work()) } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                r.fold(done) { e ->
                    busy = false
                    if (e is NeedsSignIn) bp.status = "signin"
                    show(); toast("Не вдалося: ${e.message ?: e.javaClass.simpleName}")
                }
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQ_AUTH = 61
        private val DMY = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    }
}
