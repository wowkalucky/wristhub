package ua.wristhub

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import ua.wristhub.core.HubContext
import ua.wristhub.core.Router
import ua.wristhub.core.boxes.BoxesModule
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Serves «Бокси» on the watch from a separate process (`:boxes`): HiWear keeps one P2P client per process and it hears
 * only the watch app set last, so Svitlo (in [HubService]) and «Бокси» each need their own process to be heard at once.
 * Reads the ledger fresh from disk on every request — the hub's process writes it.
 */
class BoxesLinkService : Service() {
    private var link: WearLink? = null
    private val worker = Executors.newSingleThreadScheduledExecutor()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(2, Notification.Builder(this, "hub")
            .setContentTitle("WristHub · Бокси").setContentText("Зв'язок «Боксів» з годинником")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setOngoing(true).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (link == null) {
            relink()
            worker.scheduleWithFixedDelay({ tick() }, 2, 2, TimeUnit.MINUTES)
            HubLog.add("boxes link service started")
        } else if (link?.ready != true) worker.execute { HubLog.add("boxes relink on open"); relink() } // see HubService.ACTION_WAKE
        return START_STICKY
    }

    private fun tick() {
        val l = link ?: return relink()
        try { l.check { connected -> if (connected && !l.ready) worker.execute { relink() } } } catch (e: Exception) { HubLog.add("boxes wear check: ${e.message}") }
    }

    private fun relink() {
        try {
            val router = Router(listOf(BoxesModule(FreshBoxesSource(this))), HubContext(ua.wristhub.core.HttpRelay(UrlConnectionTransport(), ua.wristhub.core.InMemoryResponseCache()) { System.currentTimeMillis() }))
            link?.stop()
            link = WearLink(this, WatchApps.all.filter { it.app == "boxes" }) { peer, text, send -> router.dispatch(text, peer.app, send) }.also { it.start() }
        } catch (e: Exception) {
            HubLog.add("boxes wear link: ${e.message}")
        }
    }

    override fun onDestroy() {
        worker.shutdownNow(); link?.stop(); link = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, BoxesLinkService::class.java))
    }
}

/** Like [PrefsBoxesSource], but re-reads the prefs files each time: another process (the hub) writes them. */
@Suppress("DEPRECATION")
class FreshBoxesSource(private val ctx: Context) : ua.wristhub.core.boxes.BoxesSource {
    private fun prefs(name: String) = ctx.getSharedPreferences(name, Context.MODE_MULTI_PROCESS)
    override fun enabled(): Boolean { prefs("lab"); return Lab.on(ctx, "boxes") }
    override fun ledger() = ua.wristhub.core.boxes.LedgerCodec.decode(prefs("boxes").getString("ledger", null)) ?: ua.wristhub.core.boxes.Ledger(emptyList())
    override fun cabinet(): Map<String, Int> = (prefs("boxes").getString("cabinet", "") ?: "").split(';')
        .mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: return@mapNotNull null) } }.toMap()
    override fun now(): java.time.YearMonth = java.time.YearMonth.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV)
}
