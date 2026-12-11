package ua.wristhub.core

import java.net.URI

data class HttpReq(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
)

/** fetchedAt = when the body was actually fetched; fromCache = served from the last good response. */
data class HttpRes(
    val code: Int,
    val body: String,
    val fetchedAt: Long,
    val fromCache: Boolean,
    val error: String?,
)

/** Performs one request; throws on network failure. Returns (status code, body). */
interface HttpTransport {
    fun execute(req: HttpReq): Pair<Int, String>
}

interface ResponseCache {
    fun get(key: String): HttpRes?
    fun put(key: String, res: HttpRes)
}

class InMemoryResponseCache : ResponseCache {
    private val map = HashMap<String, HttpRes>()
    override fun get(key: String) = map[key]
    override fun put(key: String, res: HttpRes) { map[key] = res }
}

/**
 * "Internet through the phone" for watch apps: only allowlisted hosts; the last 2xx/4xx answer
 * per request is kept and served (marked fromCache, with its original fetchedAt) when offline.
 */
class HttpRelay(
    private val transport: HttpTransport,
    private val cache: ResponseCache,
    private val clock: () -> Long,
) {
    fun execute(app: String, allowedHosts: Set<String>, req: HttpReq): HttpRes {
        val host = try { URI(req.url).host } catch (e: Exception) { null }
        if (host == null || host.lowercase() !in allowedHosts) return HttpRes(0, "", 0, false, "denied")

        val key = listOf(app, req.method.uppercase(), req.url, req.body ?: "").joinToString("\u0000")
        return try {
            val (code, body) = transport.execute(req)
            val res = HttpRes(code, body, clock(), false, null)
            if (code in 200..499) cache.put(key, res)
            res
        } catch (e: Exception) {
            cache.get(key)?.copy(fromCache = true, error = null)
                ?: HttpRes(0, "", 0, false, "network")
        }
    }
}
