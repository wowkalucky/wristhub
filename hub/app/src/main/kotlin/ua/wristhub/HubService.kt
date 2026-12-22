package ua.wristhub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.HubContext
import ua.wristhub.core.Router
import ua.wristhub.core.svitlo.SvitloModule
import ua.wristhub.core.boxes.BoxesModule
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Foreground service: routes watch requests over Wear Engine and, independently of the watch,
 * refreshes the Svitlo schedule hourly into the phone calendar.
 */
class HubService : Service() {
    private var link: WearLink? = null
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var relay: HttpRelay? = null
    private var router: Router? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (relay == null) {
            val r = HttpRelay(UrlConnectionTransport(), PrefsResponseCache(this)) { System.currentTimeMillis() }
            relay = r
            router = Router(listOf(SvitloModule(PrefsSettingsStore(this)), BoxesModule(PrefsBoxesSource(this))), HubContext(r))
            relink()
            if (Lab.on(this, "svitlo")) SvitloJob.schedule(this)
            // The watch comes and goes (Bluetooth, distance): look every 2 minutes, relink when it is back.
            worker.scheduleWithFixedDelay({ tick() }, 2, 2, TimeUnit.MINUTES)
            worker.execute { SvitloJob.run(this) }
            if (Lab.on(this, "boxes")) BoxesLinkService.start(this)
            if (Lab.on(this, "remonty")) BuildLinkService.start(this)
            HubLog.add("hub service started")
        } else when (intent?.action) {
            ACTION_SYNC -> {
                val rebuild = intent.getBooleanExtra(EXTRA_REBUILD, false)
                worker.execute { SvitloJob.run(this, rebuild) }
            }
            ACTION_RELINK -> worker.execute { relink() }
            // Opening WristHub: after an update the service may have started in the background, when Health refused it.
            ACTION_WAKE -> worker.execute {
                if (!Lab.on(this, "svitlo")) relink() // drops the link
                else if (link?.ready != true) { HubLog.add("relink on open"); relink(); SvitloJob.run(this) }
            }
            ACTION_PROBE -> link?.probe(listOf(1024, 2048, 4096, 8192, 16384))
        }
        return START_STICKY
    }

    /** Cheap check of the watch; a full relink only when it is connected but the link is not ready. */
    private fun tick() {
        try { BoxesJob.run(this) } catch (e: Exception) { HubLog.add("бокси: ${e.message}") }
        val l = link ?: return relink()
        try { l.check { connected -> if (connected && !l.ready) worker.execute { relink() } } } catch (e: Exception) { HubLog.add("wear check: ${e.message}") }
    }

    private fun relink() {
        // «Світло» switched off: no watch link for it (the Boxes watch app has its own process).
        if (!Lab.on(this, "svitlo")) { link?.stop(); link = null; return }
        val r = router ?: return
        try {
            link?.stop()
            link = WearLink(this, WatchApps.all.filter { it.app == "svitlo" }) { peer, text, send -> r.dispatch(text, peer.app, send) }.also { it.start() }
        } catch (e: Exception) {
            HubLog.add("wear link: ${e.message}")
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        link?.stop()
        link = null
        HubLog.add("hub service stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SYNC = "ua.wristhub.SYNC"
        const val EXTRA_REBUILD = "rebuild"
        const val ACTION_RELINK = "ua.wristhub.RELINK"
        const val ACTION_WAKE = "ua.wristhub.WAKE"
        const val ACTION_PROBE = "ua.wristhub.PROBE"
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("hub", "WristHub", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "hub")
            .setContentTitle("WristHub працює")
            .setContentText("Зв'язок з годинником активний")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }
}
