package ua.wristhub

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import ua.wristhub.core.HttpRelay
import ua.wristhub.core.InMemoryResponseCache
import ua.wristhub.core.kursy.Kursy
import ua.wristhub.core.kursy.KursyCodec
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.MinfinIfRate
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.money.RatesFetch
import ua.wristhub.core.svitlo.OutageCalendar

/** «Курси»: every source's day rates in one file. Adding never drops a typed-in rate. */
class KursyStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = ua.wristhub.core.SafeJsonFile(File(app.filesDir, "kursy.json")) { KursyCodec.decode(it) != null }
    private val p = app.getSharedPreferences("kursy", Context.MODE_PRIVATE)

    fun read(): List<DayRate> = readOrNull() ?: emptyList()

    /** null when the file is broken: callers then keep their own rates instead of losing them. */
    fun readOrNull(): List<DayRate>? { val v = file.decoded { KursyCodec.decode(it) }; return if (file.broken) null else v ?: emptyList() }

    val broken: Boolean get() { file.decoded { KursyCodec.decode(it) }; return file.broken }

    /** Joins [rates] in (a rate typed by hand stays); nothing new — nothing written. False when it could not be stored. */
    fun add(rates: List<DayRate>): Boolean {
        if (rates.isEmpty()) return !broken
        var same = false
        val ok = file.update { text ->
            val cur = KursyCodec.decode(text) ?: emptyList()
            val next = Kursy.absorb(cur, rates)
            same = next.toSet() == cur.toSet()
            if (same) text else KursyCodec.encode(next)
        }
        return ok || same
    }

    /** Replaces every rate (restore from a backup); a broken file is set aside for good first. */
    fun replace(rates: List<DayRate>): Boolean { if (broken) reset(); return file.write(KursyCodec.encode(rates)) }

    /** A broken file set aside for good: start afresh (the apps' old rates move in again, the job refills the rest). */
    fun reset() { File(app.filesDir, "kursy.json").delete() }

    /** The cities shown on «Курси» (all by default). */
    var shown: List<RateSource>
        get() = p.getString("shown", null)?.split(',')?.mapNotNull { n -> RateSource.values().firstOrNull { it.name == n } }
            ?.let { saved -> Kursy.ALL.filter { it in OFFICIAL || it in saved } } ?: Kursy.ALL
        set(v) = p.edit().putString("shown", v.joinToString(",") { it.name }).apply()

    fun failedOn(s: RateSource): String? = p.getString("failed.${s.name}", null)
    fun setFailed(s: RateSource, day: String?) = p.edit().putString("failed.${s.name}", day).apply()

    companion object {
        fun today(): LocalDate = LocalDate.now(OutageCalendar.KYIV)
        val sourceName = mapOf(RateSource.NBU to "НБУ", RateSource.IF to "Франківськ", RateSource.KOLOMYIA to "Коломия", RateSource.POLTAVA to "Полтава", RateSource.KHARKIV to "Харків", RateSource.NBU_EUR to "НБУ €")
        /** НБУ rates: always shown, not switchable. */
        val OFFICIAL = setOf(RateSource.NBU, RateSource.NBU_EUR)
        /** Sources fetched every day: НБУ for $ and €, the cities (Коломия is typed by hand). */
        val AUTO = Kursy.ALL.filter { it in OFFICIAL || MinfinIfRate.urlOf(it) != null }
    }
}

/** One daily job for every rate: НБУ $ and € (missed days) and every automatic city. A miss keeps what is stored. */
object KursyJob {
    private val lock = Any()

    /** Rates are fetched while «Курси» is on. */
    fun wanted(ctx: Context) = Lab.on(ctx, "kursy")

    fun run(ctx: Context): Boolean = synchronized(lock) {
        if (!wanted(ctx)) return false
        val store = KursyStore(ctx)
        val today = KursyStore.today()
        val have = store.read()
        val fetch = RatesFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() }, "kursy")
        val lastNbu = have.filter { it.source == RateSource.NBU }.maxOfOrNull { it.date }?.let(LocalDate::parse)
        val from = listOfNotNull(lastNbu?.plusDays(1), today.minusDays(31)).maxOrNull() ?: today
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.toList()
        val got = mutableListOf<DayRate>()
        var nbuOk = true
        days.forEach { d -> try { fetch.nbu(d)?.let { got += it } ?: run { if (d == today) nbuOk = false } } catch (e: Exception) { if (d == today) nbuOk = false } }
        // НБУ for euro: missed days (a month at most).
        val lastEur = have.filter { it.source == RateSource.NBU_EUR }.maxOfOrNull { it.date }?.let(LocalDate::parse)
        val eurFrom = listOfNotNull(lastEur?.plusDays(1), today.minusDays(31)).maxOrNull() ?: today
        var eurOk = true
        generateSequence(eurFrom) { it.plusDays(1) }.takeWhile { it <= today }.forEach { d ->
            try { fetch.nbuEur(d)?.let { got += it } ?: run { if (d == today) eurOk = false } } catch (e: Exception) { if (d == today) eurOk = false } }
        val cities = KursyStore.AUTO.filter { it !in KursyStore.OFFICIAL }.associateWith { s -> try { fetch.city(s, today) } catch (e: Exception) { null } }
        cities.values.filterNotNull().forEach { got += it }
        val stored = store.add(got)
        if (!stored) nbuOk = false // a broken file: say «не вдалося» and wait for tomorrow rather than fetching on every opening
        store.setFailed(RateSource.NBU, if (nbuOk) null else today.toString())
        store.setFailed(RateSource.NBU_EUR, if (eurOk && stored) null else today.toString())
        cities.forEach { (s, v) -> store.setFailed(s, if (v != null && stored) null else today.toString()) }
        HubLog.add("курси: НБУ ${if (nbuOk) "ok" else "не вдалося"}, € ${if (eurOk) "ok" else "не вдалося"}, " + cities.entries.joinToString(", ") { (s, v) -> "${KursyStore.sourceName.getValue(s)} ${v?.rate ?: "не вдалося"}" })
        nbuOk
    }

    /** Today's НБУ or an automatic city is missing (and did not fail today). */
    fun needed(ctx: Context): Boolean {
        if (!wanted(ctx)) return false
        val st = KursyStore(ctx); val t = KursyStore.today().toString(); val have = st.read()
        // A city's today without buy/sell is from before 0.11.1 (the sell price alone): fetch it again for the middle.
        return KursyStore.AUTO.any { s -> have.none { it.date == t && it.source == s && (s in KursyStore.OFFICIAL || it.sell != null) } && st.failedOn(s) != t }
    }

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!wanted(ctx)) { wm.cancelUniqueWork("kursy-daily"); return }
        val req = PeriodicWorkRequestBuilder<KursyWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork("kursy-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class KursyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (KursyJob.run(applicationContext)) Result.success() else Result.retry()
}
