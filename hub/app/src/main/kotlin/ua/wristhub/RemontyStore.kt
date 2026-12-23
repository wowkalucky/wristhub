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

    private val kursy = KursyStore(app)

    /**
     * Every object comes with its «Придбання» stage (added on the fly for data saved before it existed). Rates come from
     * «Курси»; the file's own (from before 0.11.0) move there the first time they are read.
     */
    fun load(): Remonty {
        val r = ua.wristhub.core.remonty.Acquisition.ensure(RemontyCodec.decode(file.read()) ?: Defaults.empty())
        var shared = kursy.read()
        val fresh = ua.wristhub.core.kursy.Kursy.fresh(r.rates, shared)
        if (fresh.isNotEmpty()) { kursy.add(fresh); shared = kursy.read() }
        return r.copy(rates = shared)
    }

    /** Rates written with the data go to «Курси»; the file keeps only the rates it already had. */
    private fun encode(r: Remonty, fileRates: List<ua.wristhub.core.money.DayRate>): String {
        kursy.add(ua.wristhub.core.kursy.Kursy.fresh(r.rates, kursy.read()))
        return RemontyCodec.encode(r.copy(rates = fileRates))
    }

    fun save(r: Remonty): Boolean = file.write(encode(r, RemontyCodec.decode(file.read())?.rates ?: emptyList()))

    /** Read-modify-write under one lock, with the shared rates in the model while [change] runs. */
    fun update(change: (Remonty) -> Remonty): Boolean = file.update { text ->
        val raw = ua.wristhub.core.remonty.Acquisition.ensure(RemontyCodec.decode(text) ?: Defaults.empty())
        val shared = ua.wristhub.core.kursy.Kursy.absorb(kursy.read(), raw.rates)
        encode(change(raw.copy(rates = shared)), raw.rates)
    }

    /** The day an automatic fetch last failed, per source ("2026-12-20"), for the small «не вдалося» line. */
    fun failedOn(s: RateSource): String? = p.getString("failed.${s.name}", null)
    fun setFailed(s: RateSource, day: String?) = p.edit().putString("failed.${s.name}", day).apply()

    companion object {
        fun today(): LocalDate = LocalDate.now(OutageCalendar.KYIV)
    }
}

/** Before 0.11.0 «Будови» fetched rates on their own; «Курси» do it now for every app. */
object RatesJob {
    fun run(ctx: Context): Boolean = KursyJob.run(ctx)
    fun needed(ctx: Context): Boolean = KursyJob.needed(ctx)
    fun schedule(ctx: Context) = KursyJob.schedule(ctx)
    fun cancel(ctx: Context) = KursyJob.schedule(ctx)
}

class RatesWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result = if (RatesJob.run(applicationContext)) Result.success() else Result.retry()
}
