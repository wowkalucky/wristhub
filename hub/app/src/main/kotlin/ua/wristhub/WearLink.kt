package ua.wristhub

import android.content.Context
import com.huawei.wearengine.HiWear
import com.huawei.wearengine.auth.AuthCallback
import com.huawei.wearengine.auth.Permission
import com.huawei.wearengine.device.Device
import com.huawei.wearengine.p2p.Message
import com.huawei.wearengine.p2p.P2pClient
import com.huawei.wearengine.p2p.Receiver
import com.huawei.wearengine.p2p.SendCallback
import java.util.concurrent.Executors

/** Wear Engine glue: auth, device discovery, one P2P client per registered watch app; keeps [WatchStatus] current. */
/**
 * [apps]: the watch apps this link serves. HiWear's P2pClient is one object per process and hears only the peer set last,
 * so each process links exactly one watch app (Svitlo in the hub service, «Бокси» in [BoxesLinkService]).
 */
class WearLink(private val ctx: Context, private val apps: List<WatchApp>, private val onMessage: (WatchApp, String, (String) -> Unit) -> Unit) {
    private val io = Executors.newSingleThreadExecutor()
    private val clients = HashMap<String, Pair<P2pClient, Receiver>>()
    var device: Device? = null
        private set

    /** True once receivers are registered with a connected watch; false before approval, with no watch or with it away. */
    @Volatile var ready: Boolean = false
        private set

    fun requestAuth(done: (Boolean) -> Unit) {
        HiWear.getAuthClient(ctx).requestPermission(object : AuthCallback {
            override fun onOk(granted: Array<out Permission>?) {
                HubLog.add("auth ok: " + (granted?.joinToString { it.name } ?: "-"))
                WatchStatus.update(ctx) { it.copy(auth = true) }
                done(true)
            }
            override fun onCancel() {
                HubLog.add("auth cancelled")
                done(false)
            }
        }, Permission.DEVICE_MANAGER)
            .addOnFailureListener { HubLog.add("auth error: ${it.message}"); noteFailure(it); done(false) }
    }

    private fun noteFailure(e: Exception) {
        if (e.message?.contains("unauthorized", ignoreCase = true) == true) WatchStatus.update(ctx) { it.copy(auth = false, connected = false) }
    }

    /** The bonded watch and whether it is connected now; no logging, no registration. */
    fun check(done: (connected: Boolean) -> Unit) {
        HiWear.getDeviceClient(ctx).bondedDevices
            .addOnSuccessListener { list ->
                val d = list.firstOrNull { it.isConnected } ?: list.firstOrNull()
                WatchStatus.update(ctx) { it.copy(auth = true, device = d?.name, connected = d?.isConnected == true) }
                done(d?.isConnected == true)
            }
            .addOnFailureListener { noteFailure(it); done(false) }
    }

    fun start() {
        HiWear.getDeviceClient(ctx).bondedDevices
            .addOnSuccessListener { list ->
                HubLog.add("bonded: " + list.joinToString { "${it.name}${if (it.isConnected) "(connected)" else ""}" })
                val d = list.firstOrNull { it.isConnected } ?: list.firstOrNull()
                WatchStatus.update(ctx) { it.copy(auth = true, device = d?.name, connected = d?.isConnected == true) }
                if (d == null) { HubLog.add("no bonded wearable"); return@addOnSuccessListener }
                device = d
                apps.forEach { register(d, it) }
                ready = d.isConnected
            }
            .addOnFailureListener { HubLog.add("bondedDevices error: ${it.message}"); noteFailure(it) }
    }

    private fun register(d: Device, app: WatchApp) {
        val p2p = HiWear.getP2pClient(ctx).setPeerPkgName(app.pkg).setPeerFingerPrint(app.fingerprint)
        HubLog.add("p2p client for ${app.app}: #${System.identityHashCode(p2p)}")
        if (d.isConnected) p2p.isAppInstalled(d, app.pkg)
            .addOnSuccessListener {
                HubLog.add("${app.pkg} installed on watch: $it")
                // The status line speaks for Svitlo; another app missing from the watch is not a problem.
                WatchStatus.update(ctx) { s -> if (app.app == "svitlo") s.copy(appInstalled = it) else s.copy(others = s.others + (app.app to it)) }
            }
            .addOnFailureListener { HubLog.add("isAppInstalled error: ${it.message}") }
        val receiver = Receiver { m: Message ->
            val text = String(m.data ?: ByteArray(0))
            HubLog.add("<- ${app.app} ${idOf(text)}: ${text.length} chars")
            WatchStatus.update(ctx) { it.copy(connected = true, lastExchangeMs = System.currentTimeMillis()) }
            io.execute { onMessage(app, text) { reply -> send(p2p, d, app, reply) } }
        }
        p2p.registerReceiver(d, receiver)
            .addOnSuccessListener { HubLog.add("receiver registered for ${app.pkg}") }
            .addOnFailureListener { HubLog.add("registerReceiver error: ${it.message}") }
        clients[app.app] = p2p to receiver
    }

    private fun idOf(text: String) = Regex("\"id\"\\s*:\\s*\"([^\"]*)\"").find(text)?.groupValues?.get(1) ?: "?"

    private fun send(p2p: P2pClient, d: Device, app: WatchApp, text: String, done: ((Int) -> Unit)? = null) {
        if (text.length > MAX_MESSAGE && !text.contains("\"type\":\"probe\"")) HubLog.add("!! ${app.app} ${idOf(text)}: ${text.length} chars — over the ${MAX_MESSAGE} measured limit")
        val msg = Message.Builder().setPayload(text.toByteArray()).build()
        p2p.send(d, msg, object : SendCallback {
            override fun onSendResult(resultCode: Int) { HubLog.add("-> ${app.app} ${idOf(text)}: ${text.length} chars, result $resultCode"); done?.invoke(resultCode) }
            override fun onSendProgress(progress: Long) {}
        }).addOnFailureListener { HubLog.add("send error: ${it.message}"); done?.invoke(-1) }
    }

    /** Diagnostic: unsolicited «probe» messages of growing size to the first watch app; the watch logs what arrives. */
    fun probe(sizes: List<Int>) {
        val d = device ?: run { HubLog.add("probe: no watch"); return }
        val (p2p, _) = clients.values.firstOrNull() ?: run { HubLog.add("probe: not linked"); return }
        val app = apps.first()
        fun next(i: Int) {
            if (i >= sizes.size) return
            val head = "{\"v\":1,\"app\":\"${app.app}\",\"id\":\"probe-${sizes[i]}\",\"type\":\"probe\",\"payload\":{\"pad\":\""
            val tail = "\"}}"
            val text = head + "a".repeat((sizes[i] - head.length - tail.length).coerceAtLeast(0)) + tail
            send(p2p, d, app, text) { next(i + 1) }
        }
        next(0)
    }

    fun stop() {
        ready = false
        clients.values.forEach { (p2p, r) -> p2p.unregisterReceiver(r) }
        clients.clear()
        io.shutdown()
    }

    companion object {
        /** Measured 2026-12-16 (FIT 4 Pro, app open): 1/2/4 KB delivered (207); 8 KB got no callback at all. */
        const val MAX_MESSAGE = 4096
    }
}
