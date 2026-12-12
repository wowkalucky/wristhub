package ua.wristhub

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import ua.wristhub.core.boxes.Ledger
import ua.wristhub.core.boxes.LedgerCodec
import ua.wristhub.core.boxes.OeCabinet
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Cabinet login lives only on this phone, encrypted with an Android Keystore key. */
class BoxesSecrets private constructor(private val p: android.content.SharedPreferences) {
    companion object {
        /** null when the Keystore / encrypted prefs are unusable — then the cabinet just counts as «не налаштовано». */
        fun open(ctx: Context): BoxesSecrets? = try {
            BoxesSecrets(EncryptedSharedPreferences.create(
                ctx.applicationContext, "boxes-secret",
                MasterKey.Builder(ctx.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            ))
        } catch (e: Exception) { null }
    }
    var email: String get() = p.getString("email", "") ?: ""; set(v) = p.edit().putString("email", v).apply()
    var password: String get() = p.getString("password", "") ?: ""; set(v) = p.edit().putString("password", v).apply()
    var consumer: String get() = p.getString("consumer", "") ?: ""; set(v) = p.edit().putString("consumer", v).apply()
    val complete get() = email.isNotBlank() && password.isNotBlank() && consumer.isNotBlank()
}

class BoxesStore(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("boxes", Context.MODE_PRIVATE)
    var ledger: Ledger
        get() = LedgerCodec.decode(p.getString("ledger", null)) ?: Ledger(emptyList())
        set(v) = p.edit().putString("ledger", LedgerCodec.encode(v)).apply()
    /** Monthly totals last read from the cabinet ("YYYY-MM" → kWh). */
    var cabinet: Map<String, Int>
        get() = (p.getString("cabinet", "") ?: "").split(';').mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: return@mapNotNull null) } }.toMap()
        set(v) = p.edit().putString("cabinet", v.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
}

/** Logs in with a fresh cookie session and reads monthly kWh. Blocking; null on any failure. */
object CabinetClient {
    fun monthlyKwh(ctx: Context): Map<String, Int>? {
        val s = BoxesSecrets.open(ctx) ?: return null.also { HubLog.add("кабінет: захищене сховище недоступне") }
        if (!s.complete) return null.also { HubLog.add("кабінет: не всі дані входу заповнені") }
        return try {
            val cookies = CookieManager()
            fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 15_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) WristHub")
                cookies.cookieStore.get(java.net.URI(url)).takeIf { it.isNotEmpty() }?.let { c -> setRequestProperty("Cookie", c.joinToString("; ") { "${it.name}=${it.value}" }) }
            }
            fun keep(c: HttpURLConnection) = c.headerFields["Set-Cookie"]?.forEach { h ->
                java.net.HttpCookie.parse(h).forEach { cookies.cookieStore.add(java.net.URI("https://${OeCabinet.HOST}/"), it) }
            }
            fun get(url: String): String { val c = open(url); val b = c.inputStream.bufferedReader().use { it.readText() }; keep(c); c.disconnect(); return b }

            val token = OeCabinet.token(get(OeCabinet.loginUrl(s.consumer))) ?: return null.also { HubLog.add("кабінет: форма входу не знайдена") }
            val post = open(OeCabinet.loginUrl(s.consumer)).apply {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            fun e(v: String) = URLEncoder.encode(v, "UTF-8")
            post.outputStream.use { it.write("__RequestVerificationToken=${e(token)}&Email=${e(s.email.trim())}&Password=${e(s.password.trim())}&RememberMe=false".toByteArray()) }
            val code = post.responseCode; keep(post); post.disconnect()
            if (code != 302) return null.also { HubLog.add("кабінет: вхід не вдався (код $code) — перевір email і пароль") } // wrong password → the form comes back with 200
            OeCabinet.monthlyKwh(get(OeCabinet.calculationsUrl(s.consumer))).takeIf { it.isNotEmpty() }
                .also { HubLog.add(if (it == null) "кабінет: немає таблиці споживання — перевір № споживача" else "кабінет: отримано ${it.size} міс.") }
        } catch (e: Exception) { HubLog.add("кабінет: помилка ${e.javaClass.simpleName}"); null }
    }
}
