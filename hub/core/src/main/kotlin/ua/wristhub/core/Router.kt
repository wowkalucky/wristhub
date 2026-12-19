package ua.wristhub.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class HubContext(val relay: HttpRelay)

/** One watch micro-app's phone-side logic. `app` matches the envelope's app field. */
interface HubModule {
    val app: String
    val allowedHosts: Set<String>
    fun handle(env: Envelope, ctx: HubContext, reply: (JsonObject) -> Unit)
}

fun HttpRes.toJson(): JsonObject = buildJsonObject {
    put("code", JsonPrimitive(code))
    put("body", JsonPrimitive(body))
    put("fetchedAt", JsonPrimitive(fetchedAt))
    put("fromCache", JsonPrimitive(fromCache))
    if (error != null) put("error", JsonPrimitive(error))
}

fun errorPayload(code: String): JsonObject = buildJsonObject { put("error", JsonPrimitive(code)) }

/**
 * Routes a raw message from the watch to its module. Every module gets the generic
 * type "http" (payload {method, url, headers?, body?}) limited to its own allowlist, and
 * type "ping" (payload {pad?}) answered with {received: pad length} for link checks.
 */
class Router(modules: List<HubModule>, private val ctx: HubContext) {
    private val byApp = modules.associateBy { it.app }

    /** [peerApp] = the watch app whose receiver got the message; it handles only envelopes addressed to it, others stay unanswered. */
    fun dispatch(text: String, peerApp: String? = null, send: (String) -> Unit) {
        val env = Envelope.parse(text) ?: return
        // Wear Engine delivers every message to every registered app's receiver: answer only in the addressed one.
        if (peerApp != null && peerApp != env.app) return
        val module = byApp[env.app]
        val reply: (JsonObject) -> Unit = { send(env.reply(it).encode()) }
        when {
            module == null -> reply(errorPayload("unknown-app"))
            env.type == "http" -> reply(genericHttp(module, env.payload))
            env.type == "ping" -> reply(buildJsonObject { put("received", JsonPrimitive(env.payload.str("pad")?.length ?: 0)) })
            else -> module.handle(env, ctx, reply)
        }
    }

    private fun genericHttp(module: HubModule, p: JsonObject): JsonObject {
        val url = p.str("url") ?: return errorPayload("bad-request")
        val headers = (p["headers"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content }
        }?.toMap() ?: emptyMap()
        val req = HttpReq(p.str("method") ?: "GET", url, headers, p.str("body"))
        return ctx.relay.execute(module.app, module.allowedHosts, req).toJson()
    }
}
