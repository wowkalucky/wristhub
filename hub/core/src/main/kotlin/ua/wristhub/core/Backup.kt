package ua.wristhub.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ua.wristhub.core.boxes.Ledger

/**
 * A micro-app's data as a backup file: {"app", "version", "body"}. The owner keeps it wherever the system file
 * picker lets (Google Drive among them); import refuses another app's file and a newer format.
 */
object Backup {
    private val json = Json { ignoreUnknownKeys = true }

    sealed class Result {
        data class Ok(val version: Int, val body: JsonElement) : Result()
        object WrongApp : Result()
        data class TooNew(val version: Int) : Result()
        object Broken : Result()
    }

    fun wrap(app: String, version: Int, body: JsonElement): String = buildJsonObject {
        put("app", JsonPrimitive(app))
        put("version", JsonPrimitive(version))
        put("body", body)
    }.toString()

    fun unwrap(text: String, app: String, maxVersion: Int): Result {
        val o = try { json.parseToJsonElement(text).jsonObject } catch (e: Exception) { return Result.Broken }
        val a = (o["app"] as? JsonPrimitive)?.contentOrNull ?: return Result.Broken
        val v = (o["version"] as? JsonPrimitive)?.intOrNull ?: return Result.Broken
        val body = o["body"] ?: return Result.Broken
        if (a != app) return Result.WrongApp
        if (v > maxVersion) return Result.TooNew(v)
        return Result.Ok(v, body)
    }

    /** «Бокси»: the ledger and the cabinet's monthly totals — never the cabinet login. */
    fun boxesBody(ledger: Ledger, cabinet: Map<String, Int>): JsonElement = buildJsonObject {
        put("ledger", json.parseToJsonElement(ua.wristhub.core.boxes.LedgerCodec.encode(ledger)))
        put("cabinet", JsonObject(cabinet.mapValues { JsonPrimitive(it.value) }))
    }

    fun boxesFrom(body: JsonElement): Pair<Ledger, Map<String, Int>>? = try {
        val o = body.jsonObject
        val l = ua.wristhub.core.boxes.LedgerCodec.decode(o["ledger"].toString()) ?: return null
        val cab = (o["cabinet"] as? JsonObject)?.mapNotNull { (k, v) -> v.jsonPrimitive.intOrNull?.let { k to it } }?.toMap() ?: emptyMap()
        l to cab
    } catch (e: Exception) { null }
}
