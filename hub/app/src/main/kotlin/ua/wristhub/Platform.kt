package ua.wristhub

import android.content.Context
import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpRes
import ua.wristhub.core.HttpTransport
import ua.wristhub.core.ResponseCache
import ua.wristhub.core.svitlo.SettingsStore
import ua.wristhub.core.svitlo.Operators
import ua.wristhub.core.svitlo.SvitloSettings
import java.net.HttpURLConnection
import java.net.URL

class UrlConnectionTransport : HttpTransport {
    override fun execute(req: HttpReq): Pair<Int, String> {
        val c = URL(req.url).openConnection() as HttpURLConnection
        c.requestMethod = req.method
        c.connectTimeout = 8_000 // connect + read stay under the watch reply timeout (30 s)
        c.readTimeout = 12_000
        req.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (req.body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(req.body!!.toByteArray()) }
        }
        val code = c.responseCode
        val stream = if (code >= 400) c.errorStream else c.inputStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to body
    }
}

class PrefsResponseCache(ctx: Context) : ResponseCache {
    private val p = ctx.getSharedPreferences("relay-cache", Context.MODE_PRIVATE)
    override fun get(key: String): HttpRes? {
        val k = key.hashCode().toString()
        if (!p.contains("$k.code")) return null
        return HttpRes(p.getInt("$k.code", 0), p.getString("$k.body", "") ?: "", p.getLong("$k.at", 0), false, null)
    }
    override fun put(key: String, res: HttpRes) {
        val k = key.hashCode().toString()
        p.edit().putInt("$k.code", res.code).putString("$k.body", res.body).putLong("$k.at", res.fetchedAt).apply()
    }
}

class PrefsSettingsStore(ctx: Context) : SettingsStore {
    private val p = ctx.getSharedPreferences("svitlo", Context.MODE_PRIVATE)
    override fun get(): SvitloSettings? {
        val mode = p.getString("mode", null) ?: return null
        return SvitloSettings(mode, p.getString("queue", null), p.getString("account", null), p.getString("operator", null) ?: Operators.PE)
    }
    override fun set(s: SvitloSettings?) {
        val e = p.edit().clear()
        if (s != null) e.putString("mode", s.mode).putString("queue", s.queue).putString("account", s.account).putString("operator", s.operator)
        e.apply()
    }
}
