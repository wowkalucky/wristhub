package ua.wristhub

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import ua.wristhub.core.HttpReq
import ua.wristhub.core.Release
import ua.wristhub.core.UpdateCheck
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Self-update from GitHub Releases: daily check → notification → download → system install dialog. */
object Updater {
    private const val CHANNEL = "updates"
    private const val NOTE_ID = 7

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("update", Context.MODE_PRIVATE)

    /** The newer release found by the last check, if any (cleared once installed). */
    fun available(ctx: Context): Release? {
        val p = prefs(ctx)
        val v = p.getString("version", null) ?: return null
        if (!UpdateCheck.isNewer(v, BuildConfig.VERSION_NAME)) return null
        return Release(v, p.getString("apk", null) ?: return null, p.getString("notes", "") ?: "", null)
    }

    /** Blocking; call off the main thread. Returns the newer release or null. */
    fun check(ctx: Context, notify: Boolean): Release? {
        val (code, body) = UrlConnectionTransport().execute(HttpReq("GET", UpdateCheck.LATEST, mapOf("Accept" to "application/vnd.github+json"), null))
        val r = if (code == 200) UpdateCheck.parse(body) else null
        prefs(ctx).edit().putLong("checkedAt", System.currentTimeMillis()).apply()
        if (r == null || !UpdateCheck.isNewer(r.version, BuildConfig.VERSION_NAME)) return null
        val known = prefs(ctx).getString("version", null)
        prefs(ctx).edit().putString("version", r.version).putString("apk", r.apkUrl).putString("notes", r.notes).apply()
        if (notify && known != r.version) notifyAvailable(ctx, r)
        return r
    }

    private fun notifyAvailable(ctx: Context, r: Release) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Оновлення WristHub", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(NOTE_ID, android.app.Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Доступне оновлення WristHub ${r.version}")
            .setContentText(r.notes.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() } ?: "Відкрий, щоб оновити")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    /** True when the user still has to allow «install unknown apps» for WristHub (opens that screen). */
    fun needsInstallPermission(ctx: Context): Boolean {
        if (ctx.packageManager.canRequestPackageInstalls()) return false
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    /** Blocking download + checks + PackageInstaller session; the system then asks the user to confirm. */
    fun downloadAndInstall(ctx: Context, r: Release): String? {
        val app = ctx.applicationContext
        val file = File(app.cacheDir, "update.apk")
        val conn = URL(r.apkUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 60_000; conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode != 200) return "завантаження: HTTP ${conn.responseCode}"
            if (conn.url.protocol != "https") return "завантаження: не https"
            conn.inputStream.use { i -> file.outputStream().use { o -> i.copyTo(o) } }
        } finally { conn.disconnect() }

        val info = app.packageManager.getPackageArchiveInfo(file.path, 0) ?: return "файл не є APK"
        if (info.packageName != app.packageName) return "чужий пакет: ${info.packageName}"
        val current = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
        if (info.longVersionCode <= current) return "версія не новіша"

        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(app.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("wristhub.apk", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val status = PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            s.commit(status.intentSender)
        }
        return null
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("wristhub-update", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = try { Updater.check(applicationContext, notify = true); Result.success() } catch (e: Exception) { Result.retry() }
}

/** PackageInstaller status: show the system confirmation, log the outcome. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> HubLog.add("оновлення встановлено")
            else -> HubLog.add("оновлення: помилка $st ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}")
        }
    }
}
