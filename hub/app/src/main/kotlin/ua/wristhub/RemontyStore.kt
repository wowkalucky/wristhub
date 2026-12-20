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

/** «Ремонти» data: one JSON file, written atomically (temp file → rename). */
class RemontyStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val file = File(app.filesDir, "remonty.json")
    private val p = app.getSharedPreferences("remonty", Context.MODE_PRIVATE)

    @Synchronized fun load(): Remonty = RemontyCodec.decode(if (file.exists()) file.readText() else null) ?: Defaults.empty()

    @Synchronized fun save(r: Remonty) {
        val tmp = File(app.filesDir, "remonty.json.tmp")
        tmp.writeText(RemontyCodec.encode(r))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized fun update(change: (Remonty) -> Remonty) = save(change(load()))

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
        val fetch = RatesFetch(HttpRelay(UrlConnectionTransport(), InMemoryResponseCache()) { System.currentTimeMillis() })
        var r = store.load()
        val lastNbu = r.rates.filter { it.source == RateSource.NBU }.maxOfOrNull { it.date }?.let(LocalDate::parse)
        val from = listOfNotNull(lastNbu?.plusDays(1), today.minusDays(31)).maxOrNull() ?: today
        val got = mutableListOf<DayRate>()
        var nbuOk = true
        generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.forEach { d ->
            try { fetch.nbu(d)?.let { got += it } ?: run { if (d == today) nbuOk = false } } catch (e: Exception) { if (d == today) nbuOk = false }
        }
        val ifRate = try { fetch.ivanoFrankivsk(today) } catch (e: Exception) { null }
        ifRate?.let { got += it }
        r = store.load() // the owner may have typed something meanwhile
        got.forEach { r = r.copy(rates = upsert(r.rates, it)) }
        store.save(r)
        store.setFailed(RateSource.NBU, if (nbuOk) null else today.toString())
        store.setFailed(RateSource.IF, if (ifRate != null) null else today.toString())
        HubLog.add("курси: НБУ ${if (nbuOk) "ok" else "не вдалося"}, Франківськ ${ifRate?.rate ?: "не вдалося"}")
        nbuOk
    }

    fun needed(ctx: Context): Boolean {
        val t = RemontyStore.today().toString()
        return RemontyStore(ctx).load().rates.none { it.date == t && it.source == RateSource.NBU }
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<RatesWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("remonty-rates", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class RatesWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (RatesJob.run(applicationContext)) Result.success() else Result.retry()
}
