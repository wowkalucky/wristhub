package ua.wristhub

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.svitlo.SvitloFetch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One Svitlo refresh → calendar pass. Serialized: the service and WorkManager may both call it. */
object SvitloJob {
    private val lock = Any()

    fun run(ctx: Context, rebuild: Boolean = false): String = synchronized(lock) {
        if (!Lab.on(ctx, "svitlo")) return "«Світло» вимкнено в налаштуваннях"
        val app = ctx.applicationContext
        val prefs = CalendarPrefs(app)
        val rebuildNow = rebuild || prefs.pendingRebuild
        // Settings changed: drop the old configuration's upcoming events first — even if the fetch below
        // fails or the new operator has not published tomorrow yet, they must not keep reminding.
        if (prefs.pendingReset) CalendarSync(app).reset()?.let { n -> prefs.pendingReset = false; HubLog.add("календар: нова конфігурація, прибрано $n") }
        val status = try {
            val relay = HttpRelay(UrlConnectionTransport(), PrefsResponseCache(app)) { System.currentTimeMillis() }
            val settingsStore = PrefsSettingsStore(app)
            val asked = settingsStore.get()
            val r = SvitloFetch(relay, settingsStore).fetch()
            // Settings changed while this fetch ran: its result belongs to the old queue/account.
            if (settingsStore.get() == asked) {
                app.getSharedPreferences("svitlo", Context.MODE_PRIVATE).edit()
                    .putString("resolved", r.queue).putString("error", r.error).apply()
                SvitloStore(app).save(r)
            }
            // A reminder change waits for a fetch that actually rebuilds the events.
            prefs.pendingRebuild = rebuildNow && (r.days == null)
            CalendarSync(app).sync(r, rebuildNow)
        } catch (e: Throwable) {
            prefs.pendingRebuild = rebuildNow
            "помилка: ${e.javaClass.simpleName} ${e.message ?: ""}"
        }
        val line = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date()) + " · " + status
        prefs.lastStatus = line
        SvitloStore(app).markRun()
        SvitloWidget.updateAll(app)
        HubLog.add(line)
        line
    }

    /** Hourly refresh that survives deep sleep and process death (WorkManager uses JobScheduler). */
    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("svitlo-calendar", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork("svitlo-calendar") }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        SvitloJob.run(applicationContext)
        return Result.success()
    }
}
