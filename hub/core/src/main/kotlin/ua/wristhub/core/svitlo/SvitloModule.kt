package ua.wristhub.core.svitlo

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import ua.wristhub.core.Envelope
import ua.wristhub.core.HttpReq
import ua.wristhub.core.HubContext
import ua.wristhub.core.HubModule
import ua.wristhub.core.errorPayload
import ua.wristhub.core.toJson
import java.net.URLEncoder

object Operators {
    const val PE = "pe" // Прикарпаттяобленерго
    const val POE = "poe" // Полтаваобленерго (beta)
    val all = listOf(PE to "Прикарпаттяобленерго", POE to "Полтаваобленерго β")
}

/**
 * mode = "queue" (queue like "6.2") or "account" (8-digit account; queue resolved on the watch).
 * [operator] = Operators.PE (default) or Operators.POE (queue only).
 */
data class SvitloSettings(val mode: String, val queue: String?, val account: String?, val operator: String = Operators.PE) {
    fun toJson(): JsonObject = buildJsonObject {
        put("mode", JsonPrimitive(mode))
        put("queue", queue?.let { JsonPrimitive(it) } ?: JsonNull)
        if (mode == "account") put("account", JsonPrimitive(account))
        if (operator != Operators.PE) put("operator", JsonPrimitive(operator))
    }

    companion object {
        fun isValidAccount(s: String) = Regex("^\\d{8}$").matches(s)
        fun isValidQueue(s: String) = Regex("^\\d{1,2}\\.\\d$").matches(s)

        /** Settings from the phone form, or null while the input is not valid for the chosen mode. */
        fun fromInput(mode: String, raw: String, operator: String = Operators.PE): SvitloSettings? {
            val v = raw.trim()
            return when (mode) {
                "account" -> if (operator == Operators.PE && isValidAccount(v)) SvitloSettings("account", null, v) else null
                "queue" -> if (isValidQueue(v)) SvitloSettings("queue", v, null, operator) else null
                else -> null
            }
        }
    }
}

interface SettingsStore {
    fun get(): SvitloSettings?
    fun set(s: SvitloSettings?)
}

/**
 * Svitlo (power-outage schedule) phone-side module. On "svitlo.refresh" it builds the request from
 * the phone settings exactly like the watch's api.js, runs it through the relay, and returns the raw
 * response plus settings; all parsing stays on the watch.
 */
class SvitloModule(private val settings: SettingsStore) : HubModule {
    override val app = "svitlo"
    override val allowedHosts = setOf(HOST)

    override fun handle(env: Envelope, ctx: HubContext, reply: (JsonObject) -> Unit) {
        if (env.type != "svitlo.refresh") {
            reply(errorPayload("unknown-type"))
            return
        }
        val s = settings.get()
        if (s == null) {
            reply(buildJsonObject { put("settings", JsonNull) })
            return
        }
        // The watch parses the operator's raw answer itself and cannot parse Poltava's HTML (no RegExp there).
        if (s.operator != Operators.PE) {
            reply(errorPayload("unsupported-operator"))
            return
        }
        val res = ctx.relay.execute(app, allowedHosts, request(s))
        reply(JsonObject(res.toJson() + ("settings" to s.toJson())))
    }

    companion object {
        const val HOST = "be-svitlo.oe.if.ua"
        const val BASE = "https://$HOST/"

        fun request(s: SvitloSettings): HttpReq =
            if (s.mode == "account") HttpReq(
                "POST", BASE + "schedule-by-search",
                mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                "accountNumber=" + enc(s.account ?: "") + "&userSearchChoice=pob&address=",
            ) else HttpReq("GET", BASE + "schedule-by-queue?queue=" + enc(s.queue ?: ""))

        private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
    }
}
