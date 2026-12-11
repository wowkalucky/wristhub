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

/** Wear Engine glue: auth, device discovery, one P2P client per registered watch app. */
class WearLink(private val ctx: Context, private val onMessage: (WatchApp, String, (String) -> Unit) -> Unit) {
    private val io = Executors.newSingleThreadExecutor()
    private val clients = HashMap<String, Pair<P2pClient, Receiver>>()
    var device: Device? = null
        private set

    /** True once receivers are registered; false before Wear Engine approval or with no watch. */
    val ready: Boolean get() = clients.isNotEmpty()

    fun requestAuth(done: (Boolean) -> Unit) {
        HiWear.getAuthClient(ctx).requestPermission(object : AuthCallback {
            override fun onOk(granted: Array<out Permission>?) {
                HubLog.add("auth ok: " + (granted?.joinToString { it.name } ?: "-"))
                done(true)
            }
            override fun onCancel() {
                HubLog.add("auth cancelled")
                done(false)
            }
        }, Permission.DEVICE_MANAGER)
            .addOnFailureListener { HubLog.add("auth error: ${it.message}"); done(false) }
    }

    fun start() {
        HiWear.getDeviceClient(ctx).bondedDevices
            .addOnSuccessListener { list ->
                HubLog.add("bonded: " + list.joinToString { "${it.name}${if (it.isConnected) "(connected)" else ""}" })
                val d = list.firstOrNull { it.isConnected } ?: list.firstOrNull()
                if (d == null) { HubLog.add("no bonded wearable"); return@addOnSuccessListener }
                device = d
                WatchApps.all.forEach { register(d, it) }
            }
            .addOnFailureListener { HubLog.add("bondedDevices error: ${it.message}") }
    }

    private fun register(d: Device, app: WatchApp) {
        val p2p = HiWear.getP2pClient(ctx).setPeerPkgName(app.pkg).setPeerFingerPrint(app.fingerprint)
        p2p.isAppInstalled(d, app.pkg)
            .addOnSuccessListener { HubLog.add("${app.pkg} installed on watch: $it") }
            .addOnFailureListener { HubLog.add("isAppInstalled error: ${it.message}") }
        val receiver = Receiver { m: Message ->
            val text = String(m.data ?: ByteArray(0))
            HubLog.add("<- ${app.app}: ${text.length} chars")
            io.execute { onMessage(app, text) { reply -> send(p2p, d, app, reply) } }
        }
        p2p.registerReceiver(d, receiver)
            .addOnSuccessListener { HubLog.add("receiver registered for ${app.pkg}") }
            .addOnFailureListener { HubLog.add("registerReceiver error: ${it.message}") }
        clients[app.app] = p2p to receiver
    }

    private fun send(p2p: P2pClient, d: Device, app: WatchApp, text: String) {
        val msg = Message.Builder().setPayload(text.toByteArray()).build()
        p2p.send(d, msg, object : SendCallback {
            override fun onSendResult(resultCode: Int) { HubLog.add("-> ${app.app}: ${text.length} chars, result $resultCode") }
            override fun onSendProgress(progress: Long) {}
        }).addOnFailureListener { HubLog.add("send error: ${it.message}") }
    }

    fun stop() {
        clients.values.forEach { (p2p, r) -> p2p.unregisterReceiver(r) }
        clients.clear()
        io.shutdown()
    }
}
