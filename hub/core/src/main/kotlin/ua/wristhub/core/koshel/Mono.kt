package ua.wristhub.core.koshel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import ua.wristhub.core.HttpReq
import ua.wristhub.core.HttpTransport
import ua.wristhub.core.svitlo.OutageCalendar
import java.time.Instant

/** [rateLimited]: too often — wait and retry; [auth]: the token is wrong or revoked — a person has to act. */
class MonoError(val code: Int) : Exception("Монобанк: HTTP $code") {
    val rateLimited get() = code == 429
    val auth get() = code in 401..403
}

data class MonoClient(val name: String, val accounts: List<Account>, val jars: List<Jar> = emptyList())

/** Monobank personal API (read only): accounts and statements. At most one call a minute — see [Limiter]. */
class MonoApi(private val http: HttpTransport, private val token: () -> String) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun get(path: String): String {
        val (code, body) = http.execute(HttpReq("GET", "$BASE$path", mapOf("X-Token" to token())))
        if (code !in 200..299) throw MonoError(code)
        return body
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull

    fun clientInfo(): MonoClient {
        val o = json.parseToJsonElement(get("/personal/client-info")).jsonObject
        val now = System.currentTimeMillis() / 1000
        val accounts = ((o["accounts"] as? JsonArray) ?: JsonArray(emptyList())).map { it.jsonObject }.map { a ->
            val cur = a.int("currencyCode") ?: 980
            val mask = (a["maskedPan"] as? JsonArray)?.firstOrNull()?.let { (it as JsonPrimitive).content }
            val type = a.str("type") ?: ""
            Account(a.str("id")!!, Bank.MONO, "Моно ${TYPES[type] ?: type}" + (if (cur != 980) " ${CUR[cur] ?: cur}" else ""), cur, true, mask, sync = cur == 980,
                balance = a.long("balance"), creditLimit = a.long("creditLimit"), balanceAt = now)
        }
        val jars = ((o["jars"] as? JsonArray) ?: JsonArray(emptyList())).map { it.jsonObject }.mapNotNull { j ->
            Jar(j.str("id") ?: return@mapNotNull null, j.str("title") ?: "Банка", j.int("currencyCode") ?: 980, j.long("balance") ?: 0, now)
        }
        return MonoClient(o.str("name") ?: "", accounts, jars)
    }

    /** Operations of one account in [from, to] (epoch seconds, ≤ 31 days + 1 h); [currency] — the account's. */
    fun statement(account: String, from: Long, to: Long, currency: Int = 980): List<BankOp> =
        (json.parseToJsonElement(get("/personal/statement/$account/$from/$to")) as JsonArray).map { it.jsonObject }.map { s ->
            val time = s.long("time")!!
            val amount = s.long("amount") ?: 0
            val opAmount = s.long("operationAmount") ?: amount
            val opCur = s.int("currencyCode") ?: currency
            val kop = when { currency == 980 -> amount; opCur == 980 -> opAmount; else -> 0L }
            val orig = when { opCur != 980 -> opAmount to opCur; currency != 980 -> amount to currency; else -> null }
            BankOp(s.str("id")!!, account, time, Instant.ofEpochSecond(time).atZone(OutageCalendar.KYIV).toLocalDate().toString(), kop,
                980, orig?.first, orig?.second, s.str("description") ?: "", s.str("counterName"), s.str("counterIban"),
                s.int("mcc"), (s["hold"] as? JsonPrimitive)?.booleanOrNull ?: false, Bank.MONO)
        }

    companion object {
        const val BASE = "https://api.monobank.ua"
        private val TYPES = mapOf("black" to "чорна", "white" to "біла", "platinum" to "platinum", "iron" to "iron", "fop" to "ФОП", "yellow" to "дитяча", "eAid" to "єПідтримка")
        private val CUR = mapOf(840 to "USD", 978 to "EUR")
    }
}

object MonoPlan {
    const val SPAN = 2_682_000L // 31 days + 1 hour — the API's longest window

    fun windows(from: Long, to: Long): List<Pair<Long, Long>> =
        generateSequence(from) { it + SPAN }.takeWhile { it < to }.map { it to minOf(it + SPAN, to) }.toList()

    /** A full page (500) means more inside the window: the rest is up to just before the oldest one got. */
    fun next(got: List<BankOp>, window: Pair<Long, Long>): Pair<Long, Long>? =
        if (got.size < 500) null else window.first to (got.minOf { it.time } - 1)
}

object KMerge {
    /** Balances of known accounts and jars refreshed (names, sync and «не рахувати» the owner set stay); new jars join. */
    fun balances(k: Koshel, client: MonoClient, at: Long): Koshel {
        val acc = client.accounts.associateBy { it.id }
        val jars = client.jars.associateBy { it.id }
        val known = k.jars.map { it.id }.toSet()
        return k.copy(
            accounts = k.accounts.map { a -> acc[a.id]?.let { n -> a.copy(balance = n.balance, creditLimit = n.creditLimit, balanceAt = at) } ?: a },
            // A jar the bank no longer returns was closed: its money went to a card, so it is empty now (counting it would be twice).
            jars = k.jars.map { j -> jars[j.id]?.let { n -> j.copy(title = n.title, currency = n.currency, balance = n.balance, at = at) } ?: j.copy(balance = 0, at = at) } +
                client.jars.filter { it.id !in known }.map { it.copy(at = at) })
    }

    /** New operations join; ones already there (same id) are replaced — a hold that became final. */
    fun ops(k: Koshel, incoming: List<BankOp>): Koshel {
        val byId = incoming.associateBy { it.id }
        val have = k.ops.mapTo(HashSet()) { it.id }
        return k.copy(ops = k.ops.map { byId[it.id] ?: it } + incoming.filter { it.id !in have })
    }
}

/** [KMerge.window]: a re-fetched window — holds of that account no longer in the answer were cancelled and go away. */
fun KMerge.window(k: Koshel, account: String, from: Long, to: Long, got: List<BankOp>): Koshel {
    val ids = got.map { it.id }.toSet()
    val kept = k.copy(ops = k.ops.filter { !(it.accountId == account && it.hold && it.time in from..to && it.id !in ids) })
    return ops(kept, got)
}

object Limiter {
    const val GAP_MS = 61_000L
    /** How long to wait before the next call when the last one was at [lastCallMs] (0 — never). */
    fun waitMs(lastCallMs: Long, nowMs: Long): Long = if (lastCallMs <= 0) 0 else (GAP_MS - (nowMs - lastCallMs)).coerceAtLeast(0)
}
