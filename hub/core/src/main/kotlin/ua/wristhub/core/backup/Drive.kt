package ua.wristhub.core.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpTransport
import java.net.URLEncoder

data class DriveFile(val id: String, val name: String, val size: Long?)

/** [auth]: the access is gone or too narrow — a person has to sign in again; retrying will not help. */
class DriveError(val code: Int, val auth: Boolean) : Exception("Google Диск: HTTP $code")

/** The few Drive operations a backup needs. With the `drive.file` scope it sees only what this app created. */
interface Drive {
    fun account(): String?
    fun folder(name: String): String
    fun list(folderId: String): List<DriveFile>
    fun create(folderId: String, name: String, text: String): String
    fun update(fileId: String, text: String)
    fun download(fileId: String): String
    fun delete(fileId: String)
}

/** Drive REST v3 over the hub's plain [HttpTransport]; PATCH goes as POST + X-HTTP-Method-Override (HttpURLConnection has no PATCH). */
class DriveRest(private val http: HttpTransport, private val token: () -> String) : Drive {
    private val json = Json { ignoreUnknownKeys = true }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")
    private fun q(v: String) = v.replace("\\", "\\\\").replace("'", "\\'")

    private fun call(method: String, url: String, body: String? = null, headers: Map<String, String> = emptyMap()): String {
        val (code, text) = http.execute(HttpReq(method, url, mapOf("Authorization" to "Bearer ${token()}") + headers, body))
        if (code !in 200..299) throw DriveError(code, code == 401 || code == 403 && "insufficient" in text.lowercase())
        return text
    }

    private fun obj(text: String) = json.parseToJsonElement(text).jsonObject
    private fun id(text: String) = (obj(text)["id"] as JsonPrimitive).content

    override fun account(): String? = try {
        val u = obj(call("GET", "$API/about?fields=${enc("user(emailAddress)")}"))["user"] as? JsonObject
        (u?.get("emailAddress") as? JsonPrimitive)?.contentOrNull
    } catch (e: Exception) { null }

    private fun files(query: String): List<DriveFile> {
        val text = call("GET", "$API/files?q=${enc(query)}&fields=${enc("files(id,name,size)")}&pageSize=1000&spaces=drive")
        return ((obj(text)["files"] as? JsonArray) ?: JsonArray(emptyList())).map { it.jsonObject }.map { f ->
            DriveFile((f["id"] as JsonPrimitive).content, (f["name"] as JsonPrimitive).content, (f["size"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull())
        }
    }

    override fun folder(name: String): String =
        files("name='${q(name)}' and mimeType='$FOLDER' and trashed=false").firstOrNull()?.id
            ?: id(call("POST", "$API/files", buildJsonObject { put("name", JsonPrimitive(name)); put("mimeType", JsonPrimitive(FOLDER)) }.toString(), JSON_CT))

    override fun list(folderId: String): List<DriveFile> = files("'${q(folderId)}' in parents and trashed=false")

    override fun create(folderId: String, name: String, text: String): String {
        val b = "wristhub" + System.nanoTime()
        val meta = buildJsonObject {
            put("name", JsonPrimitive(name)); put("mimeType", JsonPrimitive("application/json"))
            put("parents", JsonArray(listOf(JsonPrimitive(folderId))))
        }
        val body = "--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
            "--$b\r\nContent-Type: application/json\r\n\r\n$text\r\n--$b--\r\n"
        return id(call("POST", "$UPLOAD/files?uploadType=multipart&fields=id", body, mapOf("Content-Type" to "multipart/related; boundary=$b")))
    }

    override fun update(fileId: String, text: String) {
        call("POST", "$UPLOAD/files/$fileId?uploadType=media", text, mapOf("X-HTTP-Method-Override" to "PATCH", "Content-Type" to "application/json"))
    }

    override fun download(fileId: String): String = call("GET", "$API/files/$fileId?alt=media")

    override fun delete(fileId: String) { call("DELETE", "$API/files/$fileId") }

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER = "application/vnd.google-apps.folder"
        private val JSON_CT = mapOf("Content-Type" to "application/json; charset=UTF-8")
    }
}
