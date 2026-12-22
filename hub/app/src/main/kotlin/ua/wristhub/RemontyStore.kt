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
import ua.wristhub.core.remonty.DayRate
import ua.wristhub.core.remonty.Defaults
import ua.wristhub.core.remonty.RateSource
import ua.wristhub.core.remonty.RatesFetch
import ua.wristhub.core.remonty.Remonty
import ua.wristhub.core.remonty.RemontyCodec
import ua.wristhub.core.remonty.upsert
import ua.wristhub.core.svitlo.OutageCalendar

/**
 * «Будови» data: one JSON file, written atomically under a process-wide lock. A file that no longer decodes is kept
 * aside and never overwritten ([broken]) — the screens say so instead of starting from empty.
 */
class RemontyStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = ua.wristhub.core.SafeJsonFile(File(app.filesDir, "remonty.json")) { RemontyCodec.decode(it) != null }
    private val p = app.getSharedPreferences("remonty", Context.MODE_PRIVATE)

    val broken: Boolean get() { file.read(); return file.broken }

    /** The object «Будови» works on — remembered between screens and launches; the first one when none (or gone). */
    fun objOf(r: Remonty): String? = ua.wristhub.core.remonty.RemontyScope.current(r, p.getString("obj", null))
    fun setObj(id: String) = p.edit().putString("obj", id).apply()

    /** Every object comes with its «Придбання» stage (added on the fly for data saved before it existed). */
    fun load(): Remonty = ua.wristhub.core.remonty.Acquisition.ensure(RemontyCodec.decode(file.read()) ?: Defaults.empty())

    fun save(r: Remonty): Boolean = file.write(RemontyCodec.encode(r))

    /** Read-modify-write under one lock: a rate fetched meanwhile is never lost. */
    fun update(change: (Remonty) -> Remonty): Boolean =
        file.update { text -> RemontyCodec.encode(change(ua.wristhub.core.remonty.Acquisition.ensure(RemontyCodec.decode(text) ?: Defaults.empty()))) }

    /** The day an automatic fetch last failed, per source ("2026-12-20"), for the small «не вдалося» line. */
    fun failedOn(s: RateSource): String? = p.getString("failed.${s.name}", null)
    fun setFailed(s: RateSource, day: String?) = p.edit().putString("failed.${s.name}", day).apply()

    companion object {
        fun today(): LocalDate = LocalDate.now(OutageCalendar.KYIV)
    }
}

/** Daily rates: НБУ for today and any missed days (up to a month back), Франківськ for today. A miss keeps what is stored. */
object RatesJob {
    private val lock = Any()

    fun run(ctx: Context): Boolean = synchronized(lock) {
        val store = RemontyStore(ctx)
        val today = RemontyStore.today()
        val fetch = RatesFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() }, "remonty")
        var r = store.load()
        val lastNbu = r.rates.filter { it.source == RateSource.NBU }.maxOfOrNull { it.date }?.let(LocalDate::parse)
        val from = listOfNotNull(lastNbu?.plusDays(1), today.minusDays(31)).maxOrNull() ?: today
        val got = mutableListOf<DayRate>()
        var nbuOk = true
        // Recent days, plus older expense dates that have no rate of their own (at most 60 per run).
        val days = (generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.toList() +
            ua.wristhub.core.remonty.RatesNeeded.nbuDates(r).take(60).map(LocalDate::parse)).distinct()
        days.forEach { d ->
            try { fetch.nbu(d)?.let { got += it } ?: run { if (d == today) nbuOk = false } } catch (e: Exception) { if (d == today) nbuOk = false }
        }
        // Every automatic city an object goes by («Локальний»): Франківськ, Полтава…
        val cities = ua.wristhub.core.remonty.RatesNeeded.cities(r).associateWith { s -> try { fetch.city(s, today) } catch (e: Exception) { null } }
        cities.values.filterNotNull().forEach { got += it }
        store.update { cur -> got.fold(cur) { acc, x -> acc.copy(rates = upsert(acc.rates, x)) } } // the owner may have typed something meanwhile
        store.setFailed(RateSource.NBU, if (nbuOk) null else today.toString())
        cities.forEach { (s, v) -> store.setFailed(s, if (v != null) null else today.toString()) }
        HubLog.add("курси: НБУ ${if (nbuOk) "ok" else "не вдалося"}, " + cities.entries.joinToString(", ") { (s, v) -> "${RFmt.sourceName.getValue(s)} ${v?.rate ?: "не вдалося"}" })
        nbuOk
    }

    fun needed(ctx: Context): Boolean {
        val t = RemontyStore.today().toString()
        val st = RemontyStore(ctx); val r = st.load()
        // НБУ and every automatic city an object goes by (a city just chosen gets its rate the same day).
        return (setOf(RateSource.NBU) + ua.wristhub.core.remonty.RatesNeeded.cities(r)).any { s -> r.rates.none { it.date == t && it.source == s } && st.failedOn(s) != t } // a failed one waits for tomorrow
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RatesWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("remonty-rates", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) { WorkManager.getInstance(ctx).cancelUniqueWork("remonty-rates") }
}

class RatesWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (RatesJob.run(applicationContext)) Result.success() else Result.retry()
}
