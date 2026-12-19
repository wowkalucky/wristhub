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
    /** Why the last cabinet attempt failed: "login" (wrong email/password), "blocked" (cabinet locked the account), "error"; null = ok. */
    var cabinetFailure: String?
        get() = p.getString("cabinetFailure", null)
        set(v) = p.edit().putString("cabinetFailure", v).putLong("cabinetFailedAt", System.currentTimeMillis()).apply()
    val cabinetFailedAt: Long get() = p.getLong("cabinetFailedAt", 0L)

    /**
     * Automatic attempts never hammer the cabinet: after a wrong password — none until the login is changed in settings;
     * after a lock or an error — not for 3 hours.
     */
    fun mayTryCabinet(now: Long = System.currentTimeMillis()): Boolean = when (cabinetFailure) {
        null -> true
        "login" -> false
        else -> now - cabinetFailedAt > 3 * 3600_000L
    }

    /** When the cabinet was last asked (manual or background), ms. */
    var cabinetTriedAt: Long
        get() = p.getLong("cabinetTriedAt", 0L)
        set(v) = p.edit().putLong("cabinetTriedAt", v).apply()

    /** Monthly totals last read from the cabinet ("YYYY-MM" → kWh). */
    var cabinet: Map<String, Int>
        get() = (p.getString("cabinet", "") ?: "").split(';').mapNotNull { e -> e.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: return@mapNotNull null) } }.toMap()
        set(v) = p.edit().putString("cabinet", v.entries.joinToString(";") { "${it.key}=${it.value}" }).apply()
}

/** The watch's «Бокси» reads the same ledger and cabinet totals as the widget. */
class PrefsBoxesSource(private val ctx: Context) : ua.wristhub.core.boxes.BoxesSource {
    override fun enabled() = Lab.on(ctx, "boxes")
    override fun ledger() = BoxesStore(ctx).ledger
    override fun cabinet() = BoxesStore(ctx).cabinet
    override fun now(): java.time.YearMonth = java.time.YearMonth.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV)
}

/** Background cabinet check for the widget: only while an open month waits for its kWh, at most every 6 h, never past a lock or a wrong password. */
object BoxesJob {
    fun run(ctx: Context) {
        if (!Lab.on(ctx, "boxes") || BoxesSecrets.open(ctx)?.complete != true) return
        val store = BoxesStore(ctx)
        if (!store.mayTryCabinet()) return
        val now = java.time.ZonedDateTime.now(ua.wristhub.core.svitlo.OutageCalendar.KYIV)
        if (!ua.wristhub.core.boxes.OpenMonths.cabinetDue(store.ledger, store.cabinet, store.cabinetTriedAt, now.toInstant().toEpochMilli(), java.time.YearMonth.from(now))) return
        HubLog.add("кабінет: фонова перевірка")
        val m = CabinetClient.monthlyKwh(ctx) ?: return
        val previous = store.cabinet
        store.cabinet = m
        store.ledger = ua.wristhub.core.boxes.OpenMonths.applyCabinet(store.ledger, previous, m)
        BoxesWidget.updateAll(ctx)
    }
}

/** Logs in with a fresh cookie session and reads monthly kWh. Blocking; null on any failure (the reason goes to BoxesStore). */
object CabinetClient {
    fun monthlyKwh(ctx: Context): Map<String, Int>? {
        val store = BoxesStore(ctx)
        store.cabinetTriedAt = System.currentTimeMillis()
        val r = attempt(ctx, store)
        if (r != null) store.cabinetFailure = null
        return r
    }

    private fun attempt(ctx: Context, store: BoxesStore): Map<String, Int>? {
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

            val loginPage = get(OeCabinet.loginUrl(s.consumer))
            if (OeCabinet.blocked(loginPage)) return null.also { store.cabinetFailure = "blocked"; HubLog.add("кабінет: обліковий запис тимчасово заблоковано") }
            val token = OeCabinet.token(loginPage) ?: return null.also { store.cabinetFailure = "error"; HubLog.add("кабінет: форма входу не знайдена") }
            val post = open(OeCabinet.loginUrl(s.consumer)).apply {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            fun e(v: String) = URLEncoder.encode(v, "UTF-8")
            post.outputStream.use { it.write("__RequestVerificationToken=${e(token)}&Email=${e(s.email.trim())}&Password=${e(s.password.trim())}&RememberMe=false".toByteArray()) }
            val code = post.responseCode
            val answer = if (code == 200) post.inputStream.bufferedReader().use { it.readText() } else ""
            keep(post); post.disconnect()
            if (OeCabinet.blocked(answer)) return null.also { store.cabinetFailure = "blocked"; HubLog.add("кабінет: обліковий запис тимчасово заблоковано") }
            // Wrong password → the form comes back with 200. Stop automatic attempts so the cabinet does not lock the account.
            if (code != 302) return null.also { store.cabinetFailure = "login"; HubLog.add("кабінет: вхід не вдався (код $code) — перевір email і пароль") }
            val page = get(OeCabinet.calculationsUrl(s.consumer))
            // The page shows the current year; the period filter returns everything since the cabinet's start (2023-12).
            val all = OeCabinet.filterToken(page)?.let { t ->
                val f = open(OeCabinet.calculationsUrl(s.consumer)).apply {
                    requestMethod = "POST"; doOutput = true; setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                }
                f.outputStream.use { it.write(OeCabinet.periodBody(s.consumer, t, "2023-12", java.time.YearMonth.now().toString()).toByteArray()) }
                val body = if (f.responseCode == 200) f.inputStream.bufferedReader().use { it.readText() } else ""
                f.disconnect(); OeCabinet.monthlyKwh(body)
            } ?: emptyMap()
            (OeCabinet.monthlyKwh(page) + all).takeIf { it.isNotEmpty() }
                .also { if (it == null) store.cabinetFailure = "error"; HubLog.add(if (it == null) "кабінет: немає таблиці споживання — перевір № споживача" else "кабінет: отримано ${it.size} міс.") }
        } catch (e: Exception) { store.cabinetFailure = "error"; HubLog.add("кабінет: помилка ${e.javaClass.simpleName}"); null }
    }
}
