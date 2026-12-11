package ua.wristhub.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URI

data class Release(val version: String, val apkUrl: String, val notes: String, val pageUrl: String?)

/** Reads a GitHub "latest release" response; only https APKs hosted on github.com are accepted. */
object UpdateCheck {
    const val LATEST = "https://api.github.com/repos/wowkalucky/wristhub/releases/latest"

    private fun str(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.contentOrNull

    fun parse(body: String): Release? = try {
        val o = Json.parseToJsonElement(body) as JsonObject
        val version = str(o, "tag_name")?.removePrefix("v")?.takeIf { v -> v.isNotEmpty() && v.split('.').all { p -> p.toIntOrNull() != null } }
        val apk = (o["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { str(it, "name")?.endsWith(".apk") == true }
            ?.let { str(it, "browser_download_url") }
            ?.takeIf { u -> URI(u).let { it.scheme == "https" && it.host == "github.com" } }
        if (version == null || apk == null) null else Release(version, apk, str(o, "body") ?: "", str(o, "html_url"))
    } catch (e: Exception) { null }

    /** Dotted numeric versions; missing parts count as 0 ("0.2" == "0.2.0"). */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = candidate.split('.').map { it.toIntOrNull() ?: 0 }
        val b = current.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
