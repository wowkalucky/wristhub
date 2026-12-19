package ua.wristhub.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What the hub last learned about the watch over Wear Engine, and how to say it.
 * [auth]: null — not asked yet; [appInstalled]: null — unknown (the watch was away when checked).
 */
@Serializable
data class WatchState(
    val auth: Boolean? = null,
    val device: String? = null,
    val connected: Boolean = false,
    val appInstalled: Boolean? = null,
    val lastExchangeMs: Long? = null,
    val others: Map<String, Boolean> = emptyMap(), // other watch apps (not Svitlo): installed or not
) {
    /** «HUAWEI WATCH FIT 4 Pro-1A2» → «HUAWEI WATCH FIT 4 Pro»: the tail is a per-device id. */
    val shortName: String? get() = device?.replace(Regex("-[0-9A-Fa-f]{2,6}$"), "")

    val needsAuth: Boolean get() = auth == false
    val problem: Boolean get() = auth != true || device == null || !connected || appInstalled == false

    /** The same for another watch app: the watch itself, then whether that app is on it. */
    fun problemFor(app: String): Boolean =
        auth != true || device == null || !connected || (if (app == "svitlo") appInstalled == false else others[app] == false)

    fun line(): String = when {
        auth == false -> "Wear Engine не дозволено"
        auth == null -> "годинник ще не перевірено"
        device == null -> "годинника немає в Huawei Health"
        !connected -> "$shortName · не на зв'язку — Bluetooth увімкнено?"
        appInstalled == false -> "$shortName · «Світло» на годиннику не встановлено"
        else -> "$shortName · на зв'язку"
    }

    fun exchangeLine(nowMs: Long, zone: ZoneId): String {
        val at = lastExchangeMs ?: return "обміну ще не було"
        val t = Instant.ofEpochMilli(at).atZone(zone)
        val sameDay = t.toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return "останній обмін " + t.format(DateTimeFormatter.ofPattern(if (sameDay) "HH:mm" else "dd.MM HH:mm"))
    }

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun decode(s: String?): WatchState = s?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: WatchState()
    }
}
