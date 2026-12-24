package ua.wristhub.core.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.security.MessageDigest
import java.time.LocalDate

/** One app's share of a full backup. [broken]: the store could not be read, [body] is its raw text — kept, not restorable. */
data class Part(val version: Int, val body: JsonElement, val broken: Boolean = false)

data class Snapshot(val createdAt: String, val appVersion: String, val parts: Map<String, Part>)

enum class PartStatus { OK, TOO_NEW, BROKEN }

/**
 * The daily Google Drive backup: every app of the hub in one file
 * `{"app":"wristhub","kind":"full","version":1,"createdAt","appVersion","parts":{key:{"version","body","broken"?}}}`.
 * Parts keep each app's own format and version, so one newer or broken part never spoils the rest.
 */
object FullBackup {
    const val FORMAT = 1
    val PARTS = listOf("hub", "svitlo", "tarify", "boxes", "remonty", "kolesa", "kursy", "oseli", "koshel")
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(s: Snapshot): String = buildJsonObject {
        put("app", JsonPrimitive("wristhub"))
        put("kind", JsonPrimitive("full"))
        put("version", JsonPrimitive(FORMAT))
        put("createdAt", JsonPrimitive(s.createdAt))
        put("appVersion", JsonPrimitive(s.appVersion))
        put("parts", buildJsonObject {
            s.parts.toSortedMap().forEach { (k, p) ->
                put(k, buildJsonObject {
                    put("version", JsonPrimitive(p.version))
                    put("body", p.body)
                    if (p.broken) put("broken", JsonPrimitive(true))
                })
            }
        })
    }.toString()

    fun decode(text: String): Snapshot? = try {
        val o = json.parseToJsonElement(text).jsonObject
        if (str(o, "app") != "wristhub" || str(o, "kind") != "full") null
        else if ((o["version"] as? JsonPrimitive)?.intOrNull != FORMAT) null
        else Snapshot(str(o, "createdAt") ?: "", str(o, "appVersion") ?: "",
            (o["parts"] as JsonObject).mapNotNull { (k, v) ->
                val p = v as? JsonObject ?: return@mapNotNull null
                val ver = (p["version"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                val body = p["body"] ?: return@mapNotNull null
                k to Part(ver, body, (p["broken"] as? JsonPrimitive)?.booleanOrNull == true)
            }.toMap())
    } catch (e: Exception) { null }

    private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull

    fun status(p: Part, max: Int): PartStatus = when {
        p.broken -> PartStatus.BROKEN
        p.version > max -> PartStatus.TOO_NEW
        else -> PartStatus.OK
    }

    /** A store that cannot be read: its raw text, so the backup still holds it. */
    fun rawPart(text: String) = Part(0, JsonPrimitive(text), broken = true)

    /** SHA-256 of the content alone — the same data on another day or app version hashes the same. */
    fun hash(s: Snapshot): String = MessageDigest.getInstance("SHA-256")
        .digest(encode(s.copy(createdAt = "", appVersion = "")).toByteArray())
        .joinToString("") { "%02x".format(it) }
}

object BackupNames {
    private val re = Regex("wristhub-(\\d{4}-\\d{2}-\\d{2})\\.json")
    fun file(d: LocalDate) = "wristhub-$d.json"
    fun date(name: String): LocalDate? = re.matchEntire(name)?.let { try { LocalDate.parse(it.groupValues[1]) } catch (e: Exception) { null } }
}
