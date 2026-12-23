package ua.wristhub

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import ua.wristhub.core.HubContext
import ua.wristhub.core.Router
import ua.wristhub.core.remonty.RemontyModule
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Serves «Будови» on the watch (bundle `ua.wristhub.build`) from its own process (`:build`) — one HiWear P2P client per
 * process, see [BoxesLinkService]. Reads the data fresh on every request: the UI process writes it.
 */
class BuildLinkService : Service() {
    private var link: WearLink? = null
    private val worker = Executors.newSingleThreadScheduledExecutor()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(3, Notification.Builder(this, "hub")
            .setContentTitle("WristHub · Будови").setContentText("Зв'язок «Будов» з годинником")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setOngoing(true).build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (link == null) {
            relink()
            worker.scheduleWithFixedDelay({ tick() }, 2, 2, TimeUnit.MINUTES)
            HubLog.add("remonty link service started")
        } else if (link?.ready != true) worker.execute { HubLog.add("remonty relink on open"); relink() }
        return START_STICKY
    }

    private fun tick() {
        val l = link ?: return relink()
        try { l.check { connected -> if (connected && !l.ready) worker.execute { relink() } } } catch (e: Exception) { HubLog.add("remonty wear check: ${e.message}") }
    }

    private fun relink() {
        try {
            val router = Router(listOf(RemontyModule(FreshRemontySource(this))), HubContext(ua.wristhub.core.HttpRelay(UrlConnectionTransport(), ua.wristhub.core.InMemoryResponseCache()) { System.currentTimeMillis() }))
            link?.stop()
            link = WearLink(this, WatchApps.all.filter { it.app == "remonty" }) { peer, text, send -> router.dispatch(text, peer.app, send) }.also { it.start() }
        } catch (e: Exception) {
            HubLog.add("remonty wear link: ${e.message}")
        }
    }

    override fun onDestroy() {
        worker.shutdownNow(); link?.stop(); link = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(ctx: Context) = ctx.startForegroundService(Intent(ctx, BuildLinkService::class.java))
        fun follow(ctx: Context) { if (Lab.on(ctx, "remonty")) start(ctx) else ctx.stopService(Intent(ctx, BuildLinkService::class.java)) }
    }
}

/** The data file and the chosen object, re-read each time: the UI process writes them. */
@Suppress("DEPRECATION")
class FreshRemontySource(private val ctx: Context) : ua.wristhub.core.remonty.RemontySource {
    override fun enabled(): Boolean { ctx.getSharedPreferences("lab", Context.MODE_MULTI_PROCESS); return Lab.on(ctx, "remonty") }
    override fun data() = RemontyStore(ctx, readOnly = true).load()
    override fun objId(): String? = ctx.getSharedPreferences("remonty", Context.MODE_MULTI_PROCESS).getString("obj", null)
    override fun today() = RemontyStore.today().toString()
}
