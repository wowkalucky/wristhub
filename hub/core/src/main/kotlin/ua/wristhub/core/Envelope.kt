package ua.wristhub.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Wire envelope shared with watch apps: JSON {v, app, id, type, payload}. A reply has type "<type>.res". */
data class Envelope(val v: Int, val app: String, val id: String, val type: String, val payload: JsonObject) {

    fun reply(payload: JsonObject) = Envelope(v, app, id, "$type.res", payload)

    fun encode(): String = buildJsonObject {
        put("v", JsonPrimitive(v))
        put("app", JsonPrimitive(app))
        put("id", JsonPrimitive(id))
        put("type", JsonPrimitive(type))
        put("payload", payload)
    }.toString()

    companion object {
        const val PROTOCOL = 1

        fun parse(text: String?): Envelope? {
            if (text.isNullOrEmpty()) return null
            val o = try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                return null
            }
            val v = (o["v"] as? JsonPrimitive)?.intOrNull ?: return null
            if (v != PROTOCOL) return null
            val id = (o["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val type = (o["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val app = (o["app"] as? JsonPrimitive)?.contentOrNull ?: ""
            val payload = o["payload"] as? JsonObject ?: JsonObject(emptyMap())
            return Envelope(v, app, id, type, payload)
        }
    }
}

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
