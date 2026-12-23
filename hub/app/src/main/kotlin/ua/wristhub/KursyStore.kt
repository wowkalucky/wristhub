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
import ua.wristhub.core.kolesa.KRatesNeeded
import ua.wristhub.core.kursy.Kursy
import ua.wristhub.core.kursy.KursyCodec
import ua.wristhub.core.money.DayRate
import ua.wristhub.core.money.MinfinIfRate
import ua.wristhub.core.money.RateSource
import ua.wristhub.core.money.RatesFetch
import ua.wristhub.core.remonty.RatesNeeded

/**
 * «Курси»: every source's day rates in one file, read by «Будови» and «Колеса» whether the «Курси» screens are on or not
 * (the `kursy` switch shows the app; the store is infrastructure). Adding never drops a typed-in rate.
 */
class KursyStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = ua.wristhub.core.SafeJsonFile(File(app.filesDir, "kursy.json")) { KursyCodec.decode(it) != null }
    private val p = app.getSharedPreferences("kursy", Context.MODE_PRIVATE)

    fun read(): List<DayRate> = KursyCodec.decode(file.read()) ?: emptyList()

    /** Joins [rates] in (a rate typed by hand stays); nothing to add — nothing written. */
    fun add(rates: List<DayRate>): Boolean {
        if (rates.isEmpty()) return true
        return file.update { text -> val cur = KursyCodec.decode(text) ?: emptyList(); KursyCodec.encode(Kursy.absorb(cur, rates)) }
    }

    /** The cities shown on «Курси» (all by default). */
    var shown: List<RateSource>
        get() = p.getString("shown", null)?.split(',')?.mapNotNull { n -> RateSource.values().firstOrNull { it.name == n } } ?: Kursy.ALL
        set(v) = p.edit().putString("shown", v.joinToString(",") { it.name }).apply()

    fun failedOn(s: RateSource): String? = p.getString("failed.${s.name}", null)
    fun setFailed(s: RateSource, day: String?) = p.edit().putString("failed.${s.name}", day).apply()

    companion object {
        fun today(): LocalDate = RemontyStore.today()
        /** Cities fetched every day (Коломия is typed by hand). */
        val AUTO = Kursy.ALL.filter { it == RateSource.NBU || MinfinIfRate.urlOf(it) != null }
    }
}

/** One daily job for every rate: НБУ (missed days and dates records lack) and every automatic city. A miss keeps what is stored. */
object KursyJob {
    private val lock = Any()

    /** Rates are needed while «Курси», «Будови» or «Колеса» are on. */
    fun wanted(ctx: Context) = Lab.on(ctx, "kursy") || Lab.on(ctx, "remonty") || Lab.on(ctx, "kolesa")

    fun run(ctx: Context): Boolean = synchronized(lock) {
        if (!wanted(ctx)) return false
        val store = KursyStore(ctx)
        val today = KursyStore.today()
        val have = store.read()
        val fetch = RatesFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() }, "kursy")
        val lastNbu = have.filter { it.source == RateSource.NBU }.maxOfOrNull { it.date }?.let(LocalDate::parse)
        val from = listOfNotNull(lastNbu?.plusDays(1), today.minusDays(31)).maxOrNull() ?: today
        // Dates that records of «Будови» and «Колеса» lack a НБУ rate for (at most 60 a run).
        val wantedDates = (if (Lab.on(ctx, "remonty")) RatesNeeded.nbuDates(RemontyStore(ctx).load()) else emptyList()) +
            (if (Lab.on(ctx, "kolesa")) KRatesNeeded.nbuDates(KolesaStore(ctx).load()) else emptyList())
        val days = (generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.toList() + wantedDates.distinct().take(60).map(LocalDate::parse)).distinct()
        val got = mutableListOf<DayRate>()
        var nbuOk = true
        days.forEach { d -> try { fetch.nbu(d)?.let { got += it } ?: run { if (d == today) nbuOk = false } } catch (e: Exception) { if (d == today) nbuOk = false } }
        val cities = KursyStore.AUTO.filter { it != RateSource.NBU }.associateWith { s -> try { fetch.city(s, today) } catch (e: Exception) { null } }
        cities.values.filterNotNull().forEach { got += it }
        store.add(got)
        store.setFailed(RateSource.NBU, if (nbuOk) null else today.toString())
        cities.forEach { (s, v) -> store.setFailed(s, if (v != null) null else today.toString()) }
        HubLog.add("курси: НБУ ${if (nbuOk) "ok" else "не вдалося"}, " + cities.entries.joinToString(", ") { (s, v) -> "${RFmt.sourceName.getValue(s)} ${v?.rate ?: "не вдалося"}" })
        nbuOk
    }

    /** Today's НБУ or an automatic city is missing (and did not fail today). */
    fun needed(ctx: Context): Boolean {
        if (!wanted(ctx)) return false
        val st = KursyStore(ctx); val t = KursyStore.today().toString(); val have = st.read()
        return KursyStore.AUTO.any { s -> have.none { it.date == t && it.source == s } && st.failedOn(s) != t }
    }

    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelUniqueWork("remonty-rates") // before 0.11.0 «Будови» fetched on their own
        if (!wanted(ctx)) { wm.cancelUniqueWork("kursy-daily"); return }
        val req = PeriodicWorkRequestBuilder<KursyWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork("kursy-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class KursyWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (KursyJob.run(applicationContext)) Result.success() else Result.retry()
}
