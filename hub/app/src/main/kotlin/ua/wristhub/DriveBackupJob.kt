package ua.wristhub

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import ua.wristhub.core.HttpReq
import ua.wristhub.core.backup.BackupRun
import ua.wristhub.core.backup.DriveRest
import ua.wristhub.core.backup.FullBackup
import ua.wristhub.core.backup.LastUpload
import ua.wristhub.core.backup.Nag
import ua.wristhub.core.backup.RunResult
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Google authorization for the one scope the backup needs: files this app creates on the user's Drive. */
object DriveAuth {
    const val SCOPE = "https://www.googleapis.com/auth/drive.file"

    fun available(ctx: Context) = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS

    fun request(): AuthorizationRequest = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    fun client(ctx: Context) = Identity.getAuthorizationClient(ctx)

    sealed class Token { data class Ok(val value: String) : Token(); object NeedsPerson : Token(); data class Transient(val why: String) : Token() }

    /** Blocking, off the main thread. Only a request for a person's consent means «sign in again»; anything else may pass. */
    fun token(ctx: Context): Token = try {
        val r: AuthorizationResult = Tasks.await(client(ctx).authorize(request()), 30, TimeUnit.SECONDS)
        if (r.hasResolution()) Token.NeedsPerson else r.accessToken?.let { Token.Ok(it) } ?: Token.Transient("немає токена")
    } catch (e: Exception) { Token.Transient(e.cause?.message ?: e.message ?: e.javaClass.simpleName) }

    fun tokenSilently(ctx: Context): String? = (token(ctx) as? Token.Ok)?.value

    /** Blocking: drops the grant at Google and the token cached on the phone, so the next sign-in asks again. */
    fun revoke(ctx: Context, token: String) {
        try { com.google.android.gms.auth.GoogleAuthUtil.clearToken(ctx, token) } catch (e: Exception) {}
        try { UrlConnectionTransport().execute(HttpReq("POST", "https://oauth2.googleapis.com/revoke?token=" + URLEncoder.encode(token, "UTF-8"),
            mapOf("Content-Type" to "application/x-www-form-urlencoded"), "")) } catch (e: Exception) {}
    }
}

/** The backup's own state: switched on, which account, the last upload, the last outcome. */
class BackupPrefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("backup", Context.MODE_PRIVATE)
    var enabled: Boolean get() = p.getBoolean("enabled", false); set(v) = p.edit().putBoolean("enabled", v).apply()
    var enabledAt: Long get() = p.getLong("enabledAt", 0); set(v) = p.edit().putLong("enabledAt", v).apply()
    var account: String? get() = p.getString("account", null); set(v) = p.edit().putString("account", v).apply()
    var lastSuccess: Long get() = p.getLong("lastSuccess", 0); set(v) = p.edit().putLong("lastSuccess", v).apply()
    var lastNag: Long get() = p.getLong("lastNag", 0); set(v) = p.edit().putLong("lastNag", v).apply()
    var lastSize: Long get() = p.getLong("lastSize", 0); set(v) = p.edit().putLong("lastSize", v).apply()
    /** "ok", "signin" (a person has to sign in again), "error"; null — no run yet. */
    var status: String? get() = p.getString("status", null); set(v) = p.edit().putString("status", v).apply()
    var error: String? get() = p.getString("error", null); set(v) = p.edit().putString("error", v).apply()
    var last: LastUpload?
        get() = p.getString("last", null)?.split('\n')?.takeIf { it.size == 4 }?.let { LastUpload(it[0], it[1], it[2], it[3]) }
        set(v) = p.edit().putString("last", v?.let { listOf(it.hash, it.account, it.folderId, it.fileId).joinToString("\n") }).apply()

    /** Signed out / another account: forget where copies went (they stay on the Drive). */
    fun forget() = p.edit().remove("account").remove("last").remove("status").remove("error").apply()
}

/** Daily backup of the whole hub to the user's Google Drive («WristHub» folder), plus «Зробити копію зараз». */
object DriveBackupJob {
    private const val CHANNEL = "backup"
    private const val NOTE_ID = 7301

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<DriveBackupWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("drive-backup", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork("drive-backup")

    fun runNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<DriveBackupWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("drive-backup-now", ExistingWorkPolicy.REPLACE, req)
    }

    /** Blocking; off the main thread. */
    fun run(ctx: Context): RunResult = synchronized(HubState.lock) { // never while a restore writes
        val bp = BackupPrefs(ctx)
        if (!bp.enabled) return RunResult.Failed("вимкнено")
        val r = when (val t = DriveAuth.token(ctx)) {
            DriveAuth.Token.NeedsPerson -> RunResult.NeedsSignIn
            is DriveAuth.Token.Transient -> RunResult.Failed("немає зв'язку з Google (${t.why})")
            is DriveAuth.Token.Ok -> {
            val drive = DriveRest(UrlConnectionTransport()) { t.value }
            val account = bp.account ?: drive.account()?.also { bp.account = it } ?: "?"
            val snap = HubState.collect(ctx)
            BackupRun(drive).run(snap, LocalDate.now(), account, bp.last, HubState.localEmpty(ctx)).also {
                if (it is RunResult.Uploaded) bp.lastSize = FullBackup.encode(snap).toByteArray().size.toLong()
            }
            }
        }
        val now = System.currentTimeMillis()
        when (r) {
            is RunResult.Uploaded -> { bp.last = r.last; bp.lastSuccess = now; bp.status = "ok"; bp.error = null }
            RunResult.Unchanged -> { bp.lastSuccess = now; bp.status = "ok"; bp.error = null }
            RunResult.NeedsSignIn -> bp.status = "signin"
            RunResult.Held -> { bp.status = "held"; bp.error = null }
            is RunResult.Failed -> { bp.status = "error"; bp.error = r.message }
        }
        HubLog.add("резервна копія: " + when (r) {
            is RunResult.Uploaded -> "збережено" + if (r.deleted > 0) ", старих прибрано: ${r.deleted}" else ""
            RunResult.Unchanged -> "без змін"; RunResult.Held -> "на паузі: телефон порожній, на Диску є копії"; RunResult.NeedsSignIn -> "потрібен вхід"; is RunResult.Failed -> "не вдалося (${r.message})"
        })
        if (Nag.due(bp.lastSuccess.takeIf { it > 0 }, bp.lastNag.takeIf { it > 0 }, now, bp.enabledAt)) { nag(ctx, bp, now); bp.lastNag = now }
        else if (r is RunResult.Uploaded || r == RunResult.Unchanged) ctx.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
        r
    }

    private fun nag(ctx: Context, bp: BackupPrefs, now: Long) {
        val days = ((now - (bp.lastSuccess.takeIf { it > 0 } ?: bp.enabledAt)) / 86_400_000L).toInt()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Резервні копії", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, BackupActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(NOTE_ID, android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Резервна копія не робилась $days дн.")
            .setContentText(if (bp.status == "held") "На телефоні ще немає даних — відкрий і віднови з копії" else if (bp.status == "signin") "Потрібно знову увійти в Google — відкрий, щоб увійти" else "Відкрий, щоб перевірити")
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

class DriveBackupWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (!BackupPrefs(applicationContext).enabled) Result.success() else when (DriveBackupJob.run(applicationContext)) {
        is RunResult.Failed -> if (runAttemptCount < 3) Result.retry() else Result.failure()
        else -> Result.success()
    }
}
