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
/** [readOnly]: the watch process (`:build`) reads, never writes «Курси». */
class RemontyStore(ctx: Context, private val readOnly: Boolean = false) {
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
     * «Курси» (the file's own, from before 0.11.0, fill only days «Курси» lack, and move there); a broken «Курси» file —
     * the file's own rates, so dollars never vanish.
     */
    fun load(): Remonty {
        var r = ua.wristhub.core.remonty.Acquisition.ensure(RemontyCodec.decode(file.read()) ?: Defaults.empty())
        // «Подвійний облік у USD» decided once: on where dollars were already entered, off for new data.
        if (r.usd == null) { val on = ua.wristhub.core.remonty.Dual.has(r); r = r.copy(usd = on); if (!readOnly && file.read() != null) update { it.copy(usd = it.usd ?: on) } }
        val shared = kursy.readOrNull() ?: return r
        val missing = ua.wristhub.core.kursy.Kursy.missing(r.rates, shared)
        if (!readOnly && missing.isNotEmpty()) kursy.add(missing)
        return r.copy(rates = ua.wristhub.core.kursy.Kursy.model(shared, r.rates))
    }

    /** [after] made from [before]: rates the edit changed go to «Курси»; the file keeps its old ones (and these, if «Курси» refused). */
    private fun encode(before: List<ua.wristhub.core.money.DayRate>, after: Remonty, fileRates: List<ua.wristhub.core.money.DayRate>): String {
        val ch = ua.wristhub.core.kursy.Kursy.changed(before, after.rates)
        val ok = kursy.add(ch)
        return RemontyCodec.encode(after.copy(rates = if (ok) fileRates else ua.wristhub.core.kursy.Kursy.absorb(fileRates, ch)))
    }

    fun save(r: Remonty): Boolean {
        val fileRates = RemontyCodec.decode(file.read())?.rates ?: emptyList()
        val shared = kursy.readOrNull() ?: return file.write(RemontyCodec.encode(r))
        return file.write(encode(ua.wristhub.core.kursy.Kursy.model(shared, fileRates), r, fileRates))
    }

    /** Read-modify-write under one lock, with the rates as [load] gives them while [change] runs. */
    fun update(change: (Remonty) -> Remonty): Boolean = file.update { text ->
        val raw = ua.wristhub.core.remonty.Acquisition.ensure(RemontyCodec.decode(text) ?: Defaults.empty())
        val shared = kursy.readOrNull()
        if (shared == null) RemontyCodec.encode(change(raw))
        else {
            val before = ua.wristhub.core.kursy.Kursy.model(shared, raw.rates)
            encode(before, change(raw.copy(rates = before)), raw.rates)
        }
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
