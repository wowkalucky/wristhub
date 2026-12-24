package ua.wristhub.core.backup

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Settings (SharedPreferences) in a backup: only the keys listed here, per prefs file — never secrets or caches.
 * Values keep their type: `{"key":{"s":"…"}}` / `"b"` / `"i"` / `"l"`.
 */
object PrefsPart {
    val ALLOW: Map<String, Set<String>> = mapOf(
        "lab" to setOf("svitlo", "tarify", "boxes", "remonty", "kolesa", "kursy", "order", "log"),
        "calendar" to setOf("enabled", "reminder"),
        "svitlo" to setOf("mode", "queue", "account", "operator"),
        "tarify" to setOf("meters", "data", "history", "gas"),
        "remonty" to setOf("obj"),
        "kolesa" to setOf("vehicle"),
        "kursy" to setOf("shown"),
        "oseli" to setOf("home"),
        "koshel" to setOf("tab"),
    )

    fun encode(store: String, all: Map<String, Any?>): JsonObject {
        val allow = ALLOW[store] ?: emptySet()
        return buildJsonObject {
            all.filterKeys { it in allow }.toSortedMap().forEach { (k, v) ->
                when (v) {
                    is String -> put(k, JsonObject(mapOf("s" to JsonPrimitive(v))))
                    is Boolean -> put(k, JsonObject(mapOf("b" to JsonPrimitive(v))))
                    is Int -> put(k, JsonObject(mapOf("i" to JsonPrimitive(v))))
                    is Long -> put(k, JsonObject(mapOf("l" to JsonPrimitive(v))))
                    else -> {}
                }
            }
        }
    }

    /** null when the part is not a typed prefs object. */
    fun decode(o: JsonElement): Map<String, Any?>? {
        val obj = o as? JsonObject ?: return null
        return obj.mapValues { (_, v) ->
            val e = (v as? JsonObject)?.entries?.singleOrNull() ?: return null
            val p = e.value as? JsonPrimitive ?: return null
            when (e.key) {
                "s" -> p.content
                "b" -> p.booleanOrNull ?: return null
                "i" -> p.intOrNull ?: return null
                "l" -> p.longOrNull ?: return null
                else -> return null
            }
        }
    }
}
